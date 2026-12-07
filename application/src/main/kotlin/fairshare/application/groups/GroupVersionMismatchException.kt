package fairshare.application.groups

import fairshare.domain.groups.GroupId

/** The supplied Group revision precondition does not match. This request did not commit. */
internal class GroupVersionMismatchException(val groupId: GroupId) :
    RuntimeException("Revision precondition did not match Group ${groupId.value}") {
    companion object {
        const val ERROR_CODE = "error.business.revision-mismatch"
    }
}
