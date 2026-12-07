package fairshare.infrastructure.rest.error.model

import fairshare.application.groups.GroupNotFoundException
import fairshare.application.groups.GroupVersionMismatchException
import org.springframework.http.HttpStatus

internal enum class ProblemType(
    val path: String,
    val status: HttpStatus,
    val title: String,
    val messageKey: String,
    val defaultDetail: String,
) {
    INVALID_REQUEST(
        "/problems/invalid-request",
        HttpStatus.BAD_REQUEST,
        "Invalid request",
        "error.validation.invalid-request",
        "The request is invalid.",
    ),
    GROUP_NOT_FOUND(
        "/problems/group-not-found",
        HttpStatus.NOT_FOUND,
        "Group not found",
        GroupNotFoundException.ERROR_CODE,
        "The Group was not found.",
    ),
    GROUP_VERSION_MISMATCH(
        "/problems/group-version-mismatch",
        HttpStatus.PRECONDITION_FAILED,
        "Group version mismatch",
        GroupVersionMismatchException.ERROR_CODE,
        "The Group revision does not match. Refresh the Group before resubmitting.",
    ),
    PRECONDITION_REQUIRED(
        "/problems/precondition-required",
        HttpStatus.PRECONDITION_REQUIRED,
        "Precondition required",
        "error.validation.precondition-required",
        "Supply the Group ETag in the If-Match header.",
    ),
    INVALID_GROUP(
        "/problems/invalid-group",
        HttpStatus.UNPROCESSABLE_CONTENT,
        "Invalid Group",
        "error.validation.invalid-group",
        "The Group input is invalid.",
    ),
    INTERNAL_ERROR(
        "/problems/internal-error",
        HttpStatus.INTERNAL_SERVER_ERROR,
        "Internal server error",
        "error.internal.unknown",
        "An unexpected error occurred.",
    ),
}
