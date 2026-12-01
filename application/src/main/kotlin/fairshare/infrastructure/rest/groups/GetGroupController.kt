package fairshare.infrastructure.rest.groups

import fairshare.application.groups.queries.GetGroup
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.api.GetGroupApi
import org.springframework.http.CacheControl
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController

@RestController
internal class GetGroupController(private val getGroup: GetGroup) : GetGroupApi {
    override fun get(groupId: GroupId): ResponseEntity<String> {
        val view = getGroup(groupId)
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .cacheControl(CacheControl.noCache().cachePrivate())
            .eTag(GroupTagCodec.encode(view.groupId, view.revision))
            .body(view.data)
    }
}
