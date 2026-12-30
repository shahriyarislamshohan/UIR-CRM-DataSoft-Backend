-- V6__team_version.sql : two people who change the same team at the same time must not undo each other's work.
ALTER TABLE project_team ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
