--liquibase formatted sql

--changeset monaboiste:2026-11-27-create-group-view dbms:sqlite runInTransaction:true
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:2 PRAGMA user_version

CREATE TABLE group_view (
    group_id TEXT NOT NULL PRIMARY KEY REFERENCES event_stream (stream_id),
    revision INTEGER NOT NULL CHECK (revision > 0),
    display_name TEXT NOT NULL,
    settlement_currency TEXT NOT NULL
) STRICT;

PRAGMA user_version = 3;
