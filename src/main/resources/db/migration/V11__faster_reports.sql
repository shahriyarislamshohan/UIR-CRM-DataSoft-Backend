-- V11__faster_reports.sql : a report of a year over 100,000 tickets read every whole ticket. With these, MySQL answers from the index alone.
-- The first three replace smaller ones of V10.
CREATE INDEX ix_ticket_came_in       ON ticket (submitted_at, client_id, sent_to_datasoft_at, pm_id, team_id);
CREATE INDEX ix_ticket_was_solved    ON ticket (solved_at, client_id, status, route, sent_to_datasoft_at, pm_id, team_id, submitted_at);
CREATE INDEX ix_deadline_result      ON ticket_deadline (state, ended_at, ticket_id, priority, started_at);
CREATE INDEX ix_event_action         ON ticket_event (action, created_at, ticket_id, visibility);
CREATE INDEX ix_rating_time          ON ticket_rating (rated_at, stars);
DROP INDEX ix_ticket_submitted ON ticket;
DROP INDEX ix_ticket_solved    ON ticket;
DROP INDEX ix_deadline_ended   ON ticket_deadline;

-- The numbers of a dashboard: the same as ix_ticket_client of V1, with two more columns, so MySQL does not read the tickets.
CREATE INDEX ix_ticket_of_client ON ticket (client_id, status, submitted_at, sent_to_datasoft_at, pm_id);
DROP INDEX ix_ticket_client ON ticket;
