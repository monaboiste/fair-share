package fairshare.infrastructure.rest.groups

import fairshare.application.queries.groups.GetGroup
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.api.GetGroupApi
import fairshare.infrastructure.rest.groups.model.GroupResponse
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController

@RestController
internal class GetGroupController(private val getGroup: GetGroup) : GetGroupApi {
    override fun get(groupId: String): ResponseEntity<GroupResponse> {
        val id = try {
            GroupId(groupId)
        } catch (_: IllegalArgumentException) {
            throw InvalidGroupPathException()
        }
        val result = getGroup(id)
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noCache().cachePrivate())
            .eTag(GroupTagCodec.encode(result.groupId, result.revision))
            .body(result.toResponse())
    }
}
