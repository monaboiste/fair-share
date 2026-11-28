package fairshare.infrastructure.rest.groups

import fairshare.application.commands.groups.CreateGroup
import fairshare.application.groups.GroupResult
import fairshare.application.queries.groups.GetGroup
import fairshare.domain.groups.GroupId
import fairshare.infrastructure.rest.groups.model.CreateGroupRequest
import fairshare.infrastructure.rest.groups.model.GroupResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import java.net.URI

@RestController
internal class GroupController(private val createGroup: CreateGroup, private val getGroup: GetGroup) {
    @PostMapping(
        "/groups",
        consumes = [MediaType.APPLICATION_JSON_VALUE],
        produces = [MediaType.APPLICATION_JSON_VALUE],
    )
    fun create(
        @Valid @RequestBody request: CreateGroupRequest,
        servletRequest: HttpServletRequest,
    ): ResponseEntity<GroupResponse> {
        val result = createGroup(request.toCommand())
        val headers = HttpHeaders().apply {
            location = URI.create("${servletRequest.contextPath}/groups/${result.view.groupId.value}")
        }
        return result.toResponse(HttpStatus.CREATED, headers)
    }

    @GetMapping("/groups/{groupId}", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun get(@PathVariable("groupId") groupId: String): ResponseEntity<GroupResponse> {
        val id = GroupId.parse(groupId) ?: throw InvalidGroupPathException()
        val result = getGroup(id)
        val headers = HttpHeaders().apply { setCacheControl(CacheControl.noCache().cachePrivate()) }
        return result.toResponse(HttpStatus.OK, headers)
    }
}

private fun GroupResult.toResponse(status: HttpStatus, headers: HttpHeaders): ResponseEntity<GroupResponse> {
    headers.eTag = GroupTagCodec.encode(view.groupId, revision)
    val body = GroupResponse("${view.groupId.value}", view.displayName.value, view.settlementCurrency.code)
    return ResponseEntity(body, headers, status)
}
