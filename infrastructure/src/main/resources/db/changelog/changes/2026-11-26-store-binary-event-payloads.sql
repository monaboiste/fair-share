--liquibase formatted sql

--changeset monaboiste:2026-11-26-store-binary-event-payloads dbms:sqlite runInTransaction:true
--preconditions onFail:HALT onError:HALT onFailMessage:"Binary event payload migration requires schema version 1 with both event tables empty."
--precondition-sql-check expectedResult:1 PRAGMA user_version
--precondition-sql-check expectedResult:0 SELECT EXISTS (SELECT 1 FROM event_stream)
--precondition-sql-check expectedResult:0 SELECT EXISTS (SELECT 1 FROM event)

DROP TABLE event;

CREATE TABLE event (
    event_id TEXT NOT NULL UNIQUE,
    stream_id TEXT NOT NULL REFERENCES event_stream (stream_id),
    sequence INTEGER NOT NULL CHECK (sequence > 0),
    revision INTEGER NOT NULL CHECK (revision > 0 AND revision <= sequence),
    recorded_at TEXT NOT NULL,
    event_type TEXT NOT NULL CHECK (length(event_type) > 0),
    event_version INTEGER NOT NULL CHECK (event_version BETWEEN 1 AND 2147483647),
    payload BLOB NOT NULL,
    PRIMARY KEY (stream_id, sequence)
) STRICT;

PRAGMA user_version = 2;
