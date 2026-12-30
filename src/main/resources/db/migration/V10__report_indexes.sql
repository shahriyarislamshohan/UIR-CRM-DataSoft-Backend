-- V10__report_indexes.sql : reports and the history of the whole system look for a period.
CREATE INDEX ix_ticket_submitted ON ticket (submitted_at);
CREATE INDEX ix_ticket_solved    ON ticket (solved_at);
CREATE INDEX ix_deadline_ended   ON ticket_deadline (ended_at, state);
CREATE INDEX ix_event_created    ON ticket_event (created_at);
CREATE INDEX ix_audit_created    ON audit_log (created_at);
