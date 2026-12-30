-- V8__note_author_role.sql : the role of the writer at that moment, as in the history. A developer who gets another role later must stay unnamed in old notes.
ALTER TABLE ticket_note ADD COLUMN author_role VARCHAR(30) NULL;
UPDATE ticket_note n JOIN app_user u ON u.id = n.author_id SET n.author_role = u.role;
ALTER TABLE ticket_note MODIFY COLUMN author_role VARCHAR(30) NOT NULL;
