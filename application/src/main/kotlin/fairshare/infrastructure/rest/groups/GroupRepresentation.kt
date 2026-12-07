package fairshare.infrastructure.rest.groups

import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.GroupId
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity

internal fun groupRepresentation(groupId: GroupId, revision: StreamRevision, data: String): ResponseEntity<String> =
    ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noCache().cachePrivate())
        .eTag(GroupTagCodec.encode(groupId, revision))
        .body(data)
