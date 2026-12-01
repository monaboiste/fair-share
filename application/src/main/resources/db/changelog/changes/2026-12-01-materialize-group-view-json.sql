--liquibase formatted sql

--changeset monaboiste:2026-12-01-materialize-group-view-json dbms:sqlite runInTransaction:true
--preconditions onFail:HALT onError:HALT onFailMessage:"Group views must match their event streams before migration to SQLite schema version 4."
--precondition-sql-check expectedResult:3 PRAGMA user_version
--precondition-sql-check expectedResult:0 SELECT EXISTS (SELECT 1 FROM event_stream s LEFT JOIN group_view v ON v.group_id = s.stream_id WHERE v.revision IS NULL OR v.revision <> s.revision)
--precondition-sql-check expectedResult:0 SELECT EXISTS (SELECT 1 FROM group_view v LEFT JOIN event_stream s ON s.stream_id = v.group_id WHERE s.stream_id IS NULL)

CREATE TABLE group_view_v4 (
    group_id TEXT NOT NULL PRIMARY KEY REFERENCES event_stream (stream_id),
    revision INTEGER NOT NULL CHECK (revision > 0),
    data TEXT NOT NULL CHECK (json_valid(data))
) STRICT;

INSERT INTO group_view_v4 (group_id, revision, data)
SELECT group_id,
       revision,
       json_object(
           'groupId', group_id,
           'displayName', display_name,
           'settlementCurrency', settlement_currency,
           'participants', json_array()
       )
FROM group_view;

DROP TABLE group_view;
ALTER TABLE group_view_v4 RENAME TO group_view;

PRAGMA user_version = 4;
