package fairshare.infrastructure.rest.groups.api

import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.GroupResponse
import jakarta.validation.Valid
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody

internal interface GroupApi {
    @PostMapping(
        "/groups",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun create(@Valid @RequestBody request: CreateGroupRequest): ResponseEntity<GroupResponse>

    @GetMapping("/groups/{groupId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun get(@PathVariable("groupId") groupId: String): ResponseEntity<GroupResponse>
}
