package fairshare.infrastructure.rest.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.groups.GroupResult
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.api.GroupApi
import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.GroupResponse
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
internal class GroupController(private val createGroup: CreateGroup, private val getGroup: GetGroup) : GroupApi {
    override fun create(request: CreateGroupRequest): ResponseEntity<GroupResponse> {
        val result = createGroup(request.toCommand())
        val headers = HttpHeaders().apply {
            location = URI.create("/groups/${result.groupId.value}")
            eTag = GroupTagCodec.encode(result.groupId, result.revision)
        }
        return ResponseEntity(result.toResponse(), headers, HttpStatus.CREATED)
    }

    override fun get(groupId: String): ResponseEntity<GroupResponse> {
        val id = try {
            GroupId(groupId)
        } catch (_: IllegalArgumentException) {
            throw InvalidGroupPathException()
        }
        val result = getGroup(id)
        val headers = HttpHeaders().apply {
            setCacheControl(CacheControl.noCache().cachePrivate())
            eTag = GroupTagCodec.encode(result.groupId, result.revision)
        }
        return ResponseEntity(result.toResponse(), headers, HttpStatus.OK)
    }
}

private fun GroupResult.toResponse(): GroupResponse = GroupResponse(
    groupId = groupId.value,
    displayName = displayName.value,
    settlementCurrency = settlementCurrency.code,
)
