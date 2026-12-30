-- V9__bell_index.sql : the bell shows the newest lines of one person first, on every page.
CREATE INDEX ix_notif_newest ON notification (user_id, updated_at, id);
