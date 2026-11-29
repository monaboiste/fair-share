package fairshare.infrastructure.rest.groups.api

import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.model.GroupResponse
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable

internal interface GetGroupApi {
    @GetMapping("/groups/{groupId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun get(@PathVariable("groupId") groupId: GroupId): ResponseEntity<GroupResponse>
}
