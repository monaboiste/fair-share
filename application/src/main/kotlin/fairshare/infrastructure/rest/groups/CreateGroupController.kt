package fairshare.infrastructure.rest.groups

import fairshare.application.groups.commands.EstablishGroup
import fairshare.infrastructure.rest.groups.api.CreateGroupApi
import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.CreateGroupResponse
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
internal class CreateGroupController(private val establishGroup: EstablishGroup) : CreateGroupApi {

    @PostMapping(
        "/groups",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    override fun create(@Valid @RequestBody request: CreateGroupRequest): ResponseEntity<CreateGroupResponse> {
        val groupId = establishGroup(request.toCommand())
        return ResponseEntity.created(URI.create("/groups/${groupId.value}"))
            .body(CreateGroupResponse(groupId.value))
    }
}
