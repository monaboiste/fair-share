package fairshare.infrastructure.rest.groups.api

import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.CreateGroupResponse
import org.springframework.http.ResponseEntity

internal interface CreateGroupApi {

    fun create(request: CreateGroupRequest): ResponseEntity<CreateGroupResponse>
}
