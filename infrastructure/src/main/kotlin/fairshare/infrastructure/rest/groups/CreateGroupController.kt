package fairshare.infrastructure.rest.groups

import fairshare.application.groups.commands.EstablishGroup
import fairshare.infrastructure.rest.groups.api.CreateGroupApi
import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.GroupResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
internal class CreateGroupController(private val establishGroup: EstablishGroup) : CreateGroupApi {
    override fun create(request: CreateGroupRequest): ResponseEntity<GroupResponse> {
        val result = establishGroup(request.toCommand())
        return ResponseEntity.created(URI.create("/groups/${result.groupId.value}"))
            .eTag(GroupTagCodec.encode(result.groupId, result.revision))
            .body(result.toResponse())
    }
}
