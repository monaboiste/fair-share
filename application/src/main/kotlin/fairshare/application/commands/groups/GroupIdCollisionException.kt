package fairshare.application.commands.groups

import fairshare.domain.groups.GroupId

internal class GroupIdCollisionException(val groupId: GroupId) :
    IllegalStateException("Generated Group ID ${groupId.value} already exists; establishment did not commit")
