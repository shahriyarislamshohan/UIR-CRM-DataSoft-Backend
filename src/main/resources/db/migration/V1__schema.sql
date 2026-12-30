-- V1__schema.sql : all UIR tables. Times are stored in UTC.

-- ---------- 1. Clients, users, access ----------
CREATE TABLE client (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  code          VARCHAR(20)  NOT NULL,
  name          VARCHAR(150) NOT NULL,
  logo_key      VARCHAR(255) NULL,
  contact_name  VARCHAR(120) NULL,
  contact_email VARCHAR(190) NULL,
  contact_phone VARCHAR(30)  NULL,
  active        BOOLEAN NOT NULL DEFAULT TRUE,
  created_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_client_code (code),
  UNIQUE KEY uk_client_name (name)
);

CREATE TABLE app_user (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_id       BIGINT NULL,
  email           VARCHAR(190) NOT NULL,
  full_name       VARCHAR(120) NOT NULL,
  phone           VARCHAR(30)  NULL,
  department      VARCHAR(120) NULL,
  role            VARCHAR(30)  NOT NULL,
  status          VARCHAR(20)  NOT NULL DEFAULT 'INVITED',
  password_hash   VARCHAR(255) NULL,
  failed_logins   INT NOT NULL DEFAULT 0,
  locked_until    DATETIME(6) NULL,
  last_login_at   DATETIME(6) NULL,
  backup_user_id  BIGINT NULL,
  supervisor_id   BIGINT NULL,
  version         BIGINT NOT NULL DEFAULT 0,
  created_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_user_email (email),
  KEY ix_user_client_role (client_id, role, status),
  KEY ix_user_role (role, status),
  CONSTRAINT fk_user_client FOREIGN KEY (client_id) REFERENCES client (id),
  CONSTRAINT fk_user_backup FOREIGN KEY (backup_user_id) REFERENCES app_user (id),
  CONSTRAINT fk_user_supervisor FOREIGN KEY (supervisor_id) REFERENCES app_user (id),
  CONSTRAINT ck_user_supervisor CHECK (supervisor_id IS NULL OR role = 'ROOT_USER'),
  CONSTRAINT ck_user_role CHECK (role IN ('ROOT_USER','CLIENT_SUPERVISOR','INTERNAL_SOLVER','CLIENT_ADMIN',
    'ISSUE_ANALYZER','PROJECT_MANAGER','DEVELOPER','DATASOFT_ADMIN','OVERALL_ADMIN')),
  CONSTRAINT ck_user_status CHECK (status IN ('INVITED','ACTIVE','DEACTIVATED')),
  CONSTRAINT ck_user_side CHECK (
    (role IN ('ROOT_USER','CLIENT_SUPERVISOR','INTERNAL_SOLVER','CLIENT_ADMIN') AND client_id IS NOT NULL)
    OR (role IN ('ISSUE_ANALYZER','PROJECT_MANAGER','DEVELOPER','DATASOFT_ADMIN','OVERALL_ADMIN') AND client_id IS NULL))
);

CREATE TABLE user_leave (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id    BIGINT NOT NULL,
  start_date DATE NOT NULL,
  end_date   DATE NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  KEY ix_leave_user (user_id, start_date, end_date),
  CONSTRAINT fk_leave_user FOREIGN KEY (user_id) REFERENCES app_user (id),
  CONSTRAINT ck_leave_dates CHECK (end_date >= start_date)
);

CREATE TABLE user_token (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id    BIGINT NOT NULL,
  purpose    VARCHAR(20) NOT NULL,
  token_hash CHAR(64) NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at    DATETIME(6) NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  UNIQUE KEY uk_token_hash (token_hash),
  KEY ix_token_user (user_id, purpose),
  CONSTRAINT fk_token_user FOREIGN KEY (user_id) REFERENCES app_user (id),
  CONSTRAINT ck_token_purpose CHECK (purpose IN ('INVITE','PASSWORD_RESET'))
);

CREATE TABLE login_challenge (
  id           CHAR(36) PRIMARY KEY,
  user_id      BIGINT NOT NULL,
  code_hash    CHAR(64) NOT NULL,
  attempts     INT NOT NULL DEFAULT 0,
  resend_count INT NOT NULL DEFAULT 0,
  last_sent_at DATETIME(6) NOT NULL,
  expires_at   DATETIME(6) NOT NULL,
  used_at      DATETIME(6) NULL,
  created_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  KEY ix_challenge_user (user_id, created_at),
  CONSTRAINT fk_challenge_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);

CREATE TABLE permission (
  code        VARCHAR(60) PRIMARY KEY,
  description VARCHAR(200) NOT NULL
);

CREATE TABLE role_permission (
  role            VARCHAR(30) NOT NULL,
  permission_code VARCHAR(60) NOT NULL,
  PRIMARY KEY (role, permission_code),
  CONSTRAINT fk_rp_permission FOREIGN KEY (permission_code) REFERENCES permission (code)
);

-- ---------- 2. Products and project teams ----------
CREATE TABLE product (
  id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  name   VARCHAR(150) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_product_name (name)
);

-- A system used by one client. product_id is NULL when Datasoft does not support it.
CREATE TABLE client_product (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_id  BIGINT NOT NULL,
  name       VARCHAR(150) NOT NULL,
  product_id BIGINT NULL,
  active     BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_cp_name (client_id, name),
  UNIQUE KEY uk_cp_id_client (id, client_id),
  CONSTRAINT fk_cp_client  FOREIGN KEY (client_id)  REFERENCES client (id),
  CONSTRAINT fk_cp_product FOREIGN KEY (product_id) REFERENCES product (id)
);

CREATE TABLE client_analyzer (
  client_id   BIGINT NOT NULL,
  analyzer_id BIGINT NOT NULL,
  is_primary  BOOLEAN NOT NULL DEFAULT FALSE,
  primary_key_guard BIGINT GENERATED ALWAYS AS (IF(is_primary, client_id, NULL)) STORED,
  PRIMARY KEY (client_id, analyzer_id),
  UNIQUE KEY uk_ca_one_primary (primary_key_guard),
  KEY ix_ca_analyzer (analyzer_id),
  CONSTRAINT fk_ca_client   FOREIGN KEY (client_id)   REFERENCES client (id),
  CONSTRAINT fk_ca_analyzer FOREIGN KEY (analyzer_id) REFERENCES app_user (id)
);

CREATE TABLE project_team (
  id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  client_id BIGINT NOT NULL,
  name      VARCHAR(120) NOT NULL,
  pm_id     BIGINT NULL,
  active    BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE KEY uk_team_name (client_id, name),
  UNIQUE KEY uk_team_id_client (id, client_id),
  KEY ix_team_pm (pm_id),
  CONSTRAINT fk_team_client FOREIGN KEY (client_id) REFERENCES client (id),
  CONSTRAINT fk_team_pm     FOREIGN KEY (pm_id)     REFERENCES app_user (id)
);

-- One client product is covered by exactly one team. client_id keeps team and product on the same client.
CREATE TABLE team_product (
  client_product_id BIGINT PRIMARY KEY,
  team_id           BIGINT NOT NULL,
  client_id         BIGINT NOT NULL,
  CONSTRAINT fk_tp_product FOREIGN KEY (client_product_id, client_id) REFERENCES client_product (id, client_id),
  CONSTRAINT fk_tp_team    FOREIGN KEY (team_id, client_id)           REFERENCES project_team (id, client_id)
);

CREATE TABLE team_member (
  team_id      BIGINT NOT NULL,
  developer_id BIGINT NOT NULL,
  PRIMARY KEY (team_id, developer_id),
  KEY ix_tm_dev (developer_id),
  CONSTRAINT fk_tm_team FOREIGN KEY (team_id)      REFERENCES project_team (id),
  CONSTRAINT fk_tm_dev  FOREIGN KEY (developer_id) REFERENCES app_user (id)
);

-- ---------- 3. Rules set by the Overall Administrator ----------
CREATE TABLE sla_policy (
  priority       VARCHAR(20) PRIMARY KEY,
  target_minutes INT NULL,
  clock_type     VARCHAR(20) NOT NULL,
  updated_at     DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT ck_sla_priority CHECK (priority IN ('CRITICAL','HIGH','NORMAL','LOW')),
  CONSTRAINT ck_sla_clock    CHECK (clock_type IN ('CALENDAR','WORKING')),
  CONSTRAINT ck_sla_target   CHECK (target_minutes IS NULL OR target_minutes > 0)
);

-- day_of_week uses Java DayOfWeek numbers: 1 = Monday ... 7 = Sunday
CREATE TABLE working_hours (
  day_of_week TINYINT PRIMARY KEY,
  is_working  BOOLEAN NOT NULL,
  start_time  TIME NULL,
  end_time    TIME NULL,
  CONSTRAINT ck_wh_day  CHECK (day_of_week BETWEEN 1 AND 7),
  CONSTRAINT ck_wh_time CHECK (is_working = FALSE OR (start_time IS NOT NULL AND end_time IS NOT NULL AND end_time > start_time))
);

CREATE TABLE holiday (
  holiday_date DATE PRIMARY KEY,
  name         VARCHAR(120) NOT NULL
);

CREATE TABLE app_setting (
  setting_key   VARCHAR(80) PRIMARY KEY,
  setting_value VARCHAR(255) NOT NULL,
  description   VARCHAR(255) NOT NULL,
  updated_at    DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6)
);

-- ---------- 4. Tickets ----------
CREATE TABLE ticket_draft (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  owner_id     BIGINT NOT NULL,
  form_data    JSON NOT NULL,
  updated_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  KEY ix_draft_owner (owner_id, updated_at),
  CONSTRAINT fk_draft_owner FOREIGN KEY (owner_id) REFERENCES app_user (id)
);

CREATE TABLE ticket_sequence (
  seq_year   SMALLINT PRIMARY KEY,
  last_number INT NOT NULL
);

CREATE TABLE ticket (
  id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_no            VARCHAR(20)  NOT NULL,
  client_id            BIGINT NOT NULL,
  client_product_id    BIGINT NOT NULL,
  title                VARCHAR(200) NOT NULL,
  description          TEXT NOT NULL,
  reported_urgency     VARCHAR(20)  NOT NULL,
  issue_started_at     DATETIME(6)  NULL,
  status               VARCHAR(30)  NOT NULL,
  status_before_wait   VARCHAR(30)  NULL,
  route                VARCHAR(20)  NOT NULL DEFAULT 'INTERNAL',
  reporter_id          BIGINT NOT NULL,
  supervisor_id        BIGINT NOT NULL,
  internal_solver_id   BIGINT NULL,
  internal_started_at  DATETIME(6) NULL,
  analyzer_id          BIGINT NULL,
  team_id              BIGINT NULL,
  pm_id                BIGINT NULL,
  general_admin_id     BIGINT NULL,
  priority             VARCHAR(20) NULL,
  due_at               DATETIME(6) NULL,
  datasoft_summary     TEXT NULL,
  hold_reason_code     VARCHAR(40) NULL,
  pm_check_pending     BOOLEAN NOT NULL DEFAULT FALSE,
  solution_note        TEXT NULL,
  reporter_feedback    VARCHAR(20) NULL,
  close_reason         VARCHAR(20) NULL,
  reopen_count         INT NOT NULL DEFAULT 0,
  linked_ticket_id     BIGINT NULL,
  submitted_at         DATETIME(6) NOT NULL,
  reviewed_at          DATETIME(6) NULL,
  sent_to_datasoft_at  DATETIME(6) NULL,
  solved_at            DATETIME(6) NULL,
  close_remind_at      DATETIME(6) NULL,
  auto_close_at        DATETIME(6) NULL,
  closed_at            DATETIME(6) NULL,
  waiting_since        DATETIME(6) NOT NULL,
  idle_reminded_at     DATETIME(6) NULL,
  updated_at           DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  version              BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_ticket_no (ticket_no),
  KEY ix_ticket_reporter   (reporter_id, status),
  KEY ix_ticket_supervisor (supervisor_id, status),
  KEY ix_ticket_solver     (internal_solver_id, status),
  KEY ix_ticket_client     (client_id, status, submitted_at),
  KEY ix_ticket_analyzer   (analyzer_id, status),
  KEY ix_ticket_pm         (pm_id, status),
  KEY ix_ticket_general    (general_admin_id, status),
  KEY ix_ticket_due        (status, due_at),
  KEY ix_ticket_autoclose  (status, auto_close_at),
  FULLTEXT KEY ft_ticket_text (title, description),
  CONSTRAINT fk_ticket_product    FOREIGN KEY (client_product_id, client_id) REFERENCES client_product (id, client_id),
  CONSTRAINT fk_ticket_reporter   FOREIGN KEY (reporter_id)        REFERENCES app_user (id),
  CONSTRAINT fk_ticket_supervisor FOREIGN KEY (supervisor_id)      REFERENCES app_user (id),
  CONSTRAINT fk_ticket_solver     FOREIGN KEY (internal_solver_id) REFERENCES app_user (id),
  CONSTRAINT fk_ticket_analyzer   FOREIGN KEY (analyzer_id)        REFERENCES app_user (id),
  CONSTRAINT fk_ticket_team       FOREIGN KEY (team_id, client_id) REFERENCES project_team (id, client_id),
  CONSTRAINT fk_ticket_pm         FOREIGN KEY (pm_id)              REFERENCES app_user (id),
  CONSTRAINT fk_ticket_general    FOREIGN KEY (general_admin_id)   REFERENCES app_user (id),
  CONSTRAINT fk_ticket_linked     FOREIGN KEY (linked_ticket_id)   REFERENCES ticket (id),
  CONSTRAINT ck_ticket_status CHECK (status IN ('NEW','IN_REVIEW','WITH_INTERNAL_SOLVER','WITH_DATASOFT','RETURNED',
    'PLANNED','IN_PROGRESS','ON_HOLD','WAITING_FOR_CLIENT','SOLVED','CLOSED')),
  CONSTRAINT ck_ticket_route    CHECK (route IN ('INTERNAL','DATASOFT_DEV','DATASOFT_GENERAL')),
  CONSTRAINT ck_ticket_urgency  CHECK (reported_urgency IN ('CRITICAL','HIGH','NORMAL','LOW')),
  CONSTRAINT ck_ticket_priority CHECK (priority IS NULL OR priority IN ('CRITICAL','HIGH','NORMAL','LOW')),
  CONSTRAINT ck_ticket_feedback CHECK (reporter_feedback IS NULL OR reporter_feedback IN ('WORKS','NOT_WORKING')),
  CONSTRAINT ck_ticket_closed   CHECK (status <> 'CLOSED' OR (closed_at IS NOT NULL AND close_reason IS NOT NULL)),
  CONSTRAINT ck_ticket_close_reason CHECK (close_reason IS NULL OR close_reason IN ('CONFIRMED','AUTO','REJECTED'))
);

CREATE TABLE ticket_assignment (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id     BIGINT NOT NULL,
  developer_id  BIGINT NOT NULL,
  work_status   VARCHAR(20) NOT NULL DEFAULT 'TODO',
  pending_note  VARCHAR(1000) NULL,
  assigned_by   BIGINT NOT NULL,
  assigned_at   DATETIME(6) NOT NULL,
  ended_at      DATETIME(6) NULL,
  active_guard  TINYINT GENERATED ALWAYS AS (IF(ended_at IS NULL, 1, NULL)) STORED,
  version       BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_assignment_active (ticket_id, developer_id, active_guard),
  KEY ix_assignment_dev (developer_id, active_guard, work_status),
  CONSTRAINT fk_asg_ticket FOREIGN KEY (ticket_id)    REFERENCES ticket (id),
  CONSTRAINT fk_asg_dev    FOREIGN KEY (developer_id) REFERENCES app_user (id),
  CONSTRAINT fk_asg_by     FOREIGN KEY (assigned_by)  REFERENCES app_user (id),
  CONSTRAINT ck_asg_status CHECK (work_status IN ('TODO','WORKING','PENDING','DONE'))
);

CREATE TABLE ticket_info_request (
  id           BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id    BIGINT NOT NULL,
  kind         VARCHAR(20) NOT NULL,
  question     TEXT NOT NULL,
  asked_by     BIGINT NOT NULL,
  asked_at     DATETIME(6) NOT NULL,
  answer       TEXT NULL,
  answered_by  BIGINT NULL,
  answered_at  DATETIME(6) NULL,
  open_guard   TINYINT GENERATED ALWAYS AS (IF(answered_at IS NULL, 1, NULL)) STORED,
  UNIQUE KEY uk_info_open (ticket_id, kind, open_guard),
  CONSTRAINT fk_info_ticket FOREIGN KEY (ticket_id)   REFERENCES ticket (id),
  CONSTRAINT fk_info_asked  FOREIGN KEY (asked_by)    REFERENCES app_user (id),
  CONSTRAINT fk_info_answer FOREIGN KEY (answered_by) REFERENCES app_user (id),
  CONSTRAINT ck_info_kind CHECK (kind IN ('REPORTER','CLIENT'))
);

CREATE TABLE ticket_return (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id   BIGINT NOT NULL,
  reason      TEXT NOT NULL,
  returned_by BIGINT NOT NULL,
  returned_at DATETIME(6) NOT NULL,
  KEY ix_return_ticket (ticket_id, returned_at),
  CONSTRAINT fk_return_ticket FOREIGN KEY (ticket_id)   REFERENCES ticket (id),
  CONSTRAINT fk_return_user   FOREIGN KEY (returned_by) REFERENCES app_user (id)
);

-- UNIQUE(ticket_id): a ticket can be disputed only once.
CREATE TABLE ticket_dispute (
  id                     BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id              BIGINT NOT NULL,
  return_id              BIGINT NOT NULL,
  stage                  VARCHAR(20) NOT NULL,
  continue_work          BOOLEAN NOT NULL DEFAULT FALSE,
  client_reason          TEXT NOT NULL,
  opened_by              BIGINT NOT NULL,
  opened_at              DATETIME(6) NOT NULL,
  recheck_pm_id          BIGINT NULL,
  pm_opinion             TEXT NULL,
  pm_opinion_at          DATETIME(6) NULL,
  recheck_note           TEXT NULL,
  rechecked_at           DATETIME(6) NULL,
  proposed_owner         VARCHAR(20) NULL,
  proposed_note          TEXT NULL,
  proposed_by            BIGINT NULL,
  proposed_at            DATETIME(6) NULL,
  final_owner            VARCHAR(20) NULL,
  final_note             TEXT NULL,
  resolved_by            BIGINT NULL,
  resolved_at            DATETIME(6) NULL,
  version                BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_dispute_ticket (ticket_id),
  KEY ix_dispute_stage (stage),
  CONSTRAINT fk_dis_ticket   FOREIGN KEY (ticket_id)     REFERENCES ticket (id),
  CONSTRAINT fk_dis_return   FOREIGN KEY (return_id)     REFERENCES ticket_return (id),
  CONSTRAINT fk_dis_opened   FOREIGN KEY (opened_by)     REFERENCES app_user (id),
  CONSTRAINT fk_dis_pm       FOREIGN KEY (recheck_pm_id) REFERENCES app_user (id),
  CONSTRAINT fk_dis_proposed FOREIGN KEY (proposed_by)   REFERENCES app_user (id),
  CONSTRAINT fk_dis_resolved FOREIGN KEY (resolved_by)   REFERENCES app_user (id),
  CONSTRAINT ck_dis_stage CHECK (stage IN ('RECHECK','ADMIN_DECISION','RESOLVED')),
  CONSTRAINT ck_dis_owner CHECK ((proposed_owner IS NULL OR proposed_owner IN ('CLIENT','DATASOFT'))
                             AND (final_owner    IS NULL OR final_owner    IN ('CLIENT','DATASOFT')))
);

CREATE TABLE ticket_note (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id  BIGINT NOT NULL,
  visibility VARCHAR(20) NOT NULL,
  body       TEXT NOT NULL,
  author_id  BIGINT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  KEY ix_note_ticket (ticket_id, created_at),
  CONSTRAINT fk_note_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT fk_note_author FOREIGN KEY (author_id) REFERENCES app_user (id),
  CONSTRAINT ck_note_vis CHECK (visibility IN ('CLIENT','DATASOFT','PM_TEAM','BOTH'))
);

-- One row for each deadline the ticket has had. A new date makes a new row.
CREATE TABLE ticket_deadline (
  id                BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id         BIGINT NOT NULL,
  cycle_no          INT NOT NULL,
  priority          VARCHAR(20) NOT NULL,
  clock_type        VARCHAR(20) NOT NULL,
  started_at        DATETIME(6) NOT NULL,
  remind_50_at      DATETIME(6) NOT NULL,
  remind_75_at      DATETIME(6) NOT NULL,
  due_at            DATETIME(6) NOT NULL,
  sent_50_at        DATETIME(6) NULL,
  sent_75_at        DATETIME(6) NULL,
  breached_at       DATETIME(6) NULL,
  escalate_at       DATETIME(6) NULL,
  escalated_at      DATETIME(6) NULL,
  paused_at         DATETIME(6) NULL,
  state             VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  change_reason     VARCHAR(1000) NULL,
  created_by        BIGINT NOT NULL,
  ended_at          DATETIME(6) NULL,
  active_guard      TINYINT GENERATED ALWAYS AS (IF(state = 'ACTIVE', 1, NULL)) STORED,
  version           BIGINT NOT NULL DEFAULT 0,
  UNIQUE KEY uk_deadline_cycle  (ticket_id, cycle_no),
  UNIQUE KEY uk_deadline_active (ticket_id, active_guard),
  KEY ix_deadline_50  (state, paused_at, sent_50_at, remind_50_at),
  KEY ix_deadline_75  (state, paused_at, sent_75_at, remind_75_at),
  KEY ix_deadline_due (state, paused_at, breached_at, due_at),
  KEY ix_deadline_esc (state, paused_at, escalated_at, escalate_at),
  CONSTRAINT fk_dl_ticket FOREIGN KEY (ticket_id)  REFERENCES ticket (id),
  CONSTRAINT fk_dl_user   FOREIGN KEY (created_by) REFERENCES app_user (id),
  CONSTRAINT ck_dl_state CHECK (state IN ('ACTIVE','MET','MISSED','REPLACED','CANCELLED')),
  CONSTRAINT ck_dl_clock CHECK (clock_type IN ('CALENDAR','WORKING')),
  CONSTRAINT ck_dl_order CHECK (started_at <= remind_50_at AND remind_50_at <= remind_75_at AND remind_75_at <= due_at)
);

CREATE TABLE ticket_rating (
  ticket_id  BIGINT PRIMARY KEY,
  stars      TINYINT NOT NULL,
  comment    VARCHAR(1000) NULL,
  rated_by   BIGINT NOT NULL,
  rated_at   DATETIME(6) NOT NULL,
  CONSTRAINT fk_rating_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT fk_rating_user   FOREIGN KEY (rated_by)  REFERENCES app_user (id),
  CONSTRAINT ck_rating_stars CHECK (stars BETWEEN 1 AND 5)
);

-- Ticket history. Rows are added and never changed (see V2).
CREATE TABLE ticket_event (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id      BIGINT NOT NULL,
  action         VARCHAR(40) NOT NULL,
  from_status    VARCHAR(30) NULL,
  to_status      VARCHAR(30) NOT NULL,
  actor_id       BIGINT NULL,
  actor_role     VARCHAR(30) NOT NULL,
  visibility     VARCHAR(20) NOT NULL,
  public_message VARCHAR(1000) NULL,
  private_detail JSON NULL,
  admin_override BOOLEAN NOT NULL DEFAULT FALSE,
  created_at     DATETIME(6) NOT NULL,
  KEY ix_event_ticket (ticket_id, id),
  CONSTRAINT fk_event_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT fk_event_actor  FOREIGN KEY (actor_id)  REFERENCES app_user (id),
  CONSTRAINT ck_event_vis CHECK (visibility IN ('CLIENT','DATASOFT','PM_TEAM','BOTH'))
);

-- ---------- 5. Chat ----------
CREATE TABLE chat_message (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  ticket_id  BIGINT NOT NULL,
  channel    VARCHAR(30) NOT NULL,
  sender_id  BIGINT NOT NULL,
  client_msg_id CHAR(36) NOT NULL,
  body       TEXT NOT NULL,
  created_at DATETIME(6) NOT NULL,
  edited_at  DATETIME(6) NULL,
  UNIQUE KEY uk_msg_dedupe (sender_id, client_msg_id),
  KEY ix_msg_channel (ticket_id, channel, id),
  CONSTRAINT fk_msg_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT fk_msg_sender FOREIGN KEY (sender_id) REFERENCES app_user (id),
  CONSTRAINT ck_msg_channel CHECK (channel IN ('REPORTER_SUPERVISOR','SUPERVISOR_SOLVER','CLIENT_DATASOFT','ANALYZER_PM','PM_DEVELOPER'))
);

CREATE TABLE chat_message_revision (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  message_id BIGINT NOT NULL,
  old_body   TEXT NOT NULL,
  changed_at DATETIME(6) NOT NULL,
  KEY ix_rev_message (message_id),
  CONSTRAINT fk_rev_message FOREIGN KEY (message_id) REFERENCES chat_message (id)
);

CREATE TABLE chat_mention (
  message_id BIGINT NOT NULL,
  user_id    BIGINT NOT NULL,
  PRIMARY KEY (message_id, user_id),
  CONSTRAINT fk_men_message FOREIGN KEY (message_id) REFERENCES chat_message (id),
  CONSTRAINT fk_men_user    FOREIGN KEY (user_id)    REFERENCES app_user (id)
);

CREATE TABLE chat_read_state (
  ticket_id            BIGINT NOT NULL,
  channel              VARCHAR(30) NOT NULL,
  user_id              BIGINT NOT NULL,
  last_read_message_id BIGINT NOT NULL,
  updated_at           DATETIME(6) NOT NULL,
  PRIMARY KEY (ticket_id, channel, user_id),
  KEY ix_read_user (user_id),
  CONSTRAINT fk_read_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT fk_read_user   FOREIGN KEY (user_id)   REFERENCES app_user (id)
);

-- ---------- 6. Files ----------
CREATE TABLE attachment (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  storage_key     VARCHAR(255) NOT NULL,
  original_name   VARCHAR(255) NOT NULL,
  content_type    VARCHAR(100) NOT NULL,
  size_bytes      BIGINT NOT NULL,
  sha256          CHAR(64) NOT NULL,
  uploaded_by     BIGINT NOT NULL,
  uploaded_at     DATETIME(6) NOT NULL,
  owner_type      VARCHAR(20) NULL,
  ticket_id       BIGINT NULL,
  return_id       BIGINT NULL,
  dispute_id      BIGINT NULL,
  info_request_id BIGINT NULL,
  message_id      BIGINT NULL,
  UNIQUE KEY uk_att_key (storage_key),
  KEY ix_att_ticket (ticket_id, owner_type),
  KEY ix_att_orphan (owner_type, uploaded_at),
  CONSTRAINT fk_att_user    FOREIGN KEY (uploaded_by)     REFERENCES app_user (id),
  CONSTRAINT fk_att_ticket  FOREIGN KEY (ticket_id)       REFERENCES ticket (id),
  CONSTRAINT fk_att_return  FOREIGN KEY (return_id)       REFERENCES ticket_return (id),
  CONSTRAINT fk_att_dispute FOREIGN KEY (dispute_id)      REFERENCES ticket_dispute (id),
  CONSTRAINT fk_att_info    FOREIGN KEY (info_request_id) REFERENCES ticket_info_request (id),
  CONSTRAINT fk_att_message FOREIGN KEY (message_id)      REFERENCES chat_message (id),
  CONSTRAINT ck_att_owner CHECK (
       (owner_type IS NULL AND ticket_id IS NULL)
    OR (owner_type = 'TICKET'  AND ticket_id IS NOT NULL)
    OR (owner_type = 'RETURN'  AND ticket_id IS NOT NULL AND return_id IS NOT NULL)
    OR (owner_type = 'DISPUTE' AND ticket_id IS NOT NULL AND dispute_id IS NOT NULL)
    OR (owner_type = 'INFO'    AND ticket_id IS NOT NULL AND info_request_id IS NOT NULL)
    OR (owner_type = 'CHAT'    AND ticket_id IS NOT NULL AND message_id IS NOT NULL))
);

-- ---------- 7. Notifications ----------
CREATE TABLE notification (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id        BIGINT NOT NULL,
  type           VARCHAR(40) NOT NULL,
  level          VARCHAR(20) NOT NULL,
  ticket_id      BIGINT NULL,
  title          VARCHAR(200) NOT NULL,
  body           VARCHAR(500) NULL,
  group_key      VARCHAR(120) NULL,
  group_count    INT NOT NULL DEFAULT 1,
  created_at     DATETIME(6) NOT NULL,
  updated_at     DATETIME(6) NOT NULL,
  read_at        DATETIME(6) NULL,
  next_action_at DATETIME(6) NULL,
  resent_at      DATETIME(6) NULL,
  escalated_at   DATETIME(6) NULL,
  open_group     VARCHAR(120) GENERATED ALWAYS AS (IF(read_at IS NULL, group_key, NULL)) STORED,
  UNIQUE KEY uk_notif_open_group (user_id, open_group),
  KEY ix_notif_user   (user_id, read_at, id),
  KEY ix_notif_action (next_action_at),
  CONSTRAINT fk_notif_user   FOREIGN KEY (user_id)   REFERENCES app_user (id),
  CONSTRAINT fk_notif_ticket FOREIGN KEY (ticket_id) REFERENCES ticket (id),
  CONSTRAINT ck_notif_level CHECK (level IN ('SMALL','IMPORTANT','CRITICAL'))
);

-- Outbox for email and SMS. A worker sends the rows after the transaction is saved.
CREATE TABLE outbound_message (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  channel         VARCHAR(10) NOT NULL,
  recipient       VARCHAR(190) NOT NULL,
  template        VARCHAR(60) NOT NULL,
  payload         JSON NOT NULL,
  notification_id BIGINT NULL,
  state           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  attempts        INT NOT NULL DEFAULT 0,
  next_attempt_at DATETIME(6) NOT NULL,
  last_error      VARCHAR(500) NULL,
  created_at      DATETIME(6) NOT NULL,
  sent_at         DATETIME(6) NULL,
  KEY ix_out_due (state, next_attempt_at),
  CONSTRAINT fk_out_notif FOREIGN KEY (notification_id) REFERENCES notification (id),
  CONSTRAINT ck_out_channel CHECK (channel IN ('EMAIL','SMS')),
  CONSTRAINT ck_out_state CHECK (state IN ('PENDING','SENDING','SENT','FAILED'))
);

CREATE TABLE notification_preference (
  user_id    BIGINT NOT NULL,
  type       VARCHAR(40) NOT NULL,
  in_app     BOOLEAN NOT NULL DEFAULT TRUE,
  email      BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (user_id, type),
  CONSTRAINT fk_pref_user FOREIGN KEY (user_id) REFERENCES app_user (id)
);

-- ---------- 8. Admin audit (not about one ticket) ----------
CREATE TABLE audit_log (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  actor_id    BIGINT NULL,
  actor_role  VARCHAR(30) NULL,
  client_id   BIGINT NULL,
  action      VARCHAR(60) NOT NULL,
  entity_type VARCHAR(40) NOT NULL,
  entity_id   VARCHAR(60) NULL,
  detail      JSON NULL,
  ip_address  VARCHAR(45) NULL,
  created_at  DATETIME(6) NOT NULL,
  KEY ix_audit_entity (entity_type, entity_id, id),
  KEY ix_audit_actor  (actor_id, id),
  KEY ix_audit_client (client_id, id)
);
