-- V4__default_rules.sql : starting values. The Overall Administrator can change them in the app.
INSERT INTO sla_policy (priority, target_minutes, clock_type) VALUES
  ('CRITICAL', 120,  'CALENDAR'),
  ('HIGH',     540,  'WORKING'),
  ('NORMAL',   1620, 'WORKING'),
  ('LOW',      NULL, 'WORKING');

INSERT INTO working_hours (day_of_week, is_working, start_time, end_time) VALUES
  (1, TRUE,  '09:00:00', '18:00:00'),
  (2, TRUE,  '09:00:00', '18:00:00'),
  (3, TRUE,  '09:00:00', '18:00:00'),
  (4, TRUE,  '09:00:00', '18:00:00'),
  (5, FALSE, NULL, NULL),
  (6, FALSE, NULL, NULL),
  (7, TRUE,  '09:00:00', '18:00:00');

INSERT INTO app_setting (setting_key, setting_value, description) VALUES
  ('business.timezone',             'Asia/Dhaka', 'Time zone for working hours and the ticket number year'),
  ('session.idle_minutes',          '30',  'Log out after this many idle minutes'),
  ('login.max_failures',            '5',   'Wrong tries before the account is locked'),
  ('login.lock_minutes',            '15',  'How long the account stays locked'),
  ('login.code_minutes',            '5',   'How long a one-time code works'),
  ('token.invite_hours',            '72',  'How long an invitation link works'),
  ('token.reset_minutes',           '30',  'How long a password reset link works'),
  ('review.remind_minutes',         '120', 'Working minutes before an unchecked ticket gets a reminder'),
  ('close.auto_working_days',       '3',   'Working days before a solved ticket closes by itself'),
  ('close.remind_working_days',     '2',   'Working days before the closing reminder is sent'),
  ('reopen.window_days',            '7',   'Calendar days in which a closed ticket can be reopened'),
  ('reopen.alert_after',            '2',   'Alert the PM and administrators when reopened more than this'),
  ('deadline.no_new_date_minutes',  '240', 'Working minutes after a missed deadline before the final escalation'),
  ('chat.edit_minutes',             '5',   'How long a sent message can be edited'),
  ('notify.resend_minutes',         '10',  'Minutes before an unread critical notification is sent again'),
  ('notify.backup_minutes',         '10',  'More minutes before the backup person is told'),
  ('notify.sms_enabled',            'false', 'Send SMS for critical items'),
  ('upload.max_mb',                 '20',  'Largest file size');

INSERT INTO permission (code, description) VALUES
  ('TICKET_CREATE',      'Report a problem'),
  ('TICKET_REVIEW',      'Check, solve, assign, reject or send a client ticket'),
  ('TICKET_SOLVE_INSIDE','Work on tickets inside the client office'),
  ('TICKET_CLOSE',       'Confirm and close a ticket'),
  ('TICKET_ANALYZE',     'Check, route or return a ticket at Datasoft'),
  ('TICKET_PLAN',        'Set priority and deadline, assign developers, approve a fix'),
  ('TICKET_DEVELOP',     'Update development work'),
  ('TICKET_GENERAL',     'Handle requests that need no coding'),
  ('DISPUTE_DECIDE',     'Decide a dispute'),
  ('CLIENT_MEMBER_MANAGE','Manage people of own company'),
  ('DATASOFT_MEMBER_MANAGE','Manage Datasoft people and teams'),
  ('CLIENT_MANAGE',      'Add and change client companies'),
  ('SYSTEM_SETTINGS',    'Change roles, deadlines, holidays and settings'),
  ('REPORT_VIEW',        'See reports'),
  ('REPORT_DEVELOPER',   'See reports by developer'),
  ('HISTORY_VIEW',       'See ticket history'),
  ('AUDIT_VIEW',         'See the admin audit log');

INSERT INTO role_permission (role, permission_code) VALUES
  ('ROOT_USER','TICKET_CREATE'),
  ('CLIENT_SUPERVISOR','TICKET_REVIEW'), ('CLIENT_SUPERVISOR','TICKET_CLOSE'),
  ('CLIENT_SUPERVISOR','REPORT_VIEW'),   ('CLIENT_SUPERVISOR','HISTORY_VIEW'),
  ('INTERNAL_SOLVER','TICKET_SOLVE_INSIDE'),
  ('CLIENT_ADMIN','CLIENT_MEMBER_MANAGE'), ('CLIENT_ADMIN','DISPUTE_DECIDE'),
  ('CLIENT_ADMIN','REPORT_VIEW'),          ('CLIENT_ADMIN','HISTORY_VIEW'),
  ('ISSUE_ANALYZER','TICKET_ANALYZE'), ('ISSUE_ANALYZER','HISTORY_VIEW'),
  ('PROJECT_MANAGER','TICKET_PLAN'), ('PROJECT_MANAGER','REPORT_VIEW'),
  ('PROJECT_MANAGER','REPORT_DEVELOPER'), ('PROJECT_MANAGER','HISTORY_VIEW'),
  ('DEVELOPER','TICKET_DEVELOP'),
  ('DATASOFT_ADMIN','DATASOFT_MEMBER_MANAGE'), ('DATASOFT_ADMIN','TICKET_GENERAL'),
  ('DATASOFT_ADMIN','DISPUTE_DECIDE'), ('DATASOFT_ADMIN','REPORT_VIEW'), ('DATASOFT_ADMIN','HISTORY_VIEW');

INSERT INTO role_permission (role, permission_code) SELECT 'OVERALL_ADMIN', code FROM permission;
