package fairshare.infrastructure.rest.groups

import fairshare.application.groups.commands.EstablishGroup
import fairshare.infrastructure.rest.groups.api.CreateGroupApi
import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.CreateGroupResponse
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
internal class CreateGroupController(private val establishGroup: EstablishGroup) : CreateGroupApi {
    override fun create(request: CreateGroupRequest): ResponseEntity<CreateGroupResponse> {
        val groupId = establishGroup(request.toCommand())
        return ResponseEntity.created(URI.create("/groups/${groupId.value}"))
            .body(CreateGroupResponse(groupId.value))
    }
}
