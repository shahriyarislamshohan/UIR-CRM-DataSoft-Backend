-- V7__long_history_texts.sql : a question, an answer or a solution note can have 5000 characters, and the history shows it.
ALTER TABLE ticket_event MODIFY COLUMN public_message TEXT NULL;
