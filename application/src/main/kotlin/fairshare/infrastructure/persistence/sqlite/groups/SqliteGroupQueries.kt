package fairshare.infrastructure.persistence.sqlite.groups

internal object SqliteGroupQueries {
    // language=sqlite
    const val INSERT = """
        INSERT INTO group_view (group_id, revision, data)
        VALUES (
            :groupId,
            :revision,
            json_object(
                'groupId', :groupId,
                'displayName', :displayName,
                'settlementCurrency', :settlementCurrency,
                'participants', json_array()
            )
        )
    """

    // language=sqlite
    const val CHANGE_CURRENCY = """
        UPDATE group_view
        SET revision = :revision,
            data = json_replace(data, '$.settlementCurrency', :settlementCurrency)
        WHERE group_id = :groupId AND revision = :revision - 1
    """

    // language=sqlite
    const val LOAD = """
        SELECT s.revision AS stream_revision, v.revision AS view_revision, v.data
        FROM (SELECT :groupId AS id) AS requested
        LEFT JOIN event_stream s ON s.stream_id = requested.id
        LEFT JOIN group_view v ON v.group_id = requested.id
    """
}
