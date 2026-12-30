-- V5__match_the_screens.sql : fields and rights needed by the screen design.

-- Add Client page: kind of company
ALTER TABLE client
  ADD COLUMN business_type VARCHAR(60) NULL AFTER name;

-- Priority and Deadlines page: the number and unit that the administrator typed.
-- target_minutes stays the value used by the clock.
ALTER TABLE sla_policy
  ADD COLUMN entered_value INT NULL,
  ADD COLUMN entered_unit  VARCHAR(20) NULL,
  ADD CONSTRAINT ck_sla_unit CHECK (entered_unit IS NULL OR entered_unit IN ('HOURS_CALENDAR','HOURS_WORKING','DAYS_WORKING')),
  ADD CONSTRAINT ck_sla_entered CHECK ((entered_value IS NULL) = (entered_unit IS NULL) AND (entered_value IS NULL OR entered_value > 0));
UPDATE sla_policy SET entered_value = 2, entered_unit = 'HOURS_CALENDAR' WHERE priority = 'CRITICAL';
UPDATE sla_policy SET entered_value = 1, entered_unit = 'DAYS_WORKING'   WHERE priority = 'HIGH';
UPDATE sla_policy SET entered_value = 3, entered_unit = 'DAYS_WORKING'   WHERE priority = 'NORMAL';

-- On hold inside the client's office: free text for the client side only
ALTER TABLE ticket
  ADD COLUMN hold_reason_text VARCHAR(500) NULL AFTER hold_reason_code,
  ADD CONSTRAINT ck_ticket_hold_code CHECK (hold_reason_code IS NULL OR hold_reason_code IN
    ('WAITING_THIRD_PARTY','WAITING_ACCESS','NEEDS_MORE_TESTING','WAITING_RELEASE','OTHER'));

-- Developer sets Pending: the reason everyone sees. pending_note stays private for the PM.
ALTER TABLE ticket_assignment
  ADD COLUMN pending_reason_code VARCHAR(40) NULL AFTER work_status,
  ADD COLUMN done_note VARCHAR(1000) NULL AFTER pending_note,
  ADD CONSTRAINT ck_asg_pending CHECK (work_status <> 'PENDING' OR (pending_reason_code IS NOT NULL AND pending_note IS NOT NULL));

-- Dispute: what the PM answered. The person who proposes a decision can never confirm it.
ALTER TABLE ticket_dispute
  ADD COLUMN pm_asked_at      DATETIME(6) NULL AFTER recheck_pm_id,
  ADD COLUMN pm_opinion_owner VARCHAR(20) NULL AFTER pm_asked_at,
  ADD CONSTRAINT ck_dis_pm_owner CHECK (pm_opinion_owner IS NULL OR pm_opinion_owner IN ('CLIENT','DATASOFT')),
  ADD CONSTRAINT ck_dis_two_people CHECK (proposed_by IS NULL OR resolved_by IS NULL OR proposed_by <> resolved_by);

-- A supervisor can also solve a ticket inside
INSERT INTO role_permission (role, permission_code) VALUES ('CLIENT_SUPERVISOR', 'TICKET_SOLVE_INSIDE');
