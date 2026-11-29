package fairshare.infrastructure.persistence.sqlite.groups

internal object SqliteGroupQueries {
    // language=sqlite
    const val SAVE = """
        INSERT INTO group_view (group_id, revision, display_name, settlement_currency)
        VALUES (:groupId, :revision, :displayName, :settlementCurrency)
        ON CONFLICT (group_id) DO UPDATE SET
            revision = excluded.revision,
            display_name = excluded.display_name,
            settlement_currency = excluded.settlement_currency
    """

    // language=sqlite
    const val LOAD = """
        SELECT s.revision AS stream_revision, v.revision AS view_revision,
               v.display_name, v.settlement_currency AS currency
        FROM (SELECT :groupId AS id) AS requested
        LEFT JOIN event_stream s ON s.stream_id = requested.id
        LEFT JOIN group_view v ON v.group_id = requested.id
    """
}
