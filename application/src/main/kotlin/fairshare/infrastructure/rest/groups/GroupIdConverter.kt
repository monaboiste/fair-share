package fairshare.infrastructure.rest.groups

import fairshare.domain.groups.GroupId
import org.springframework.core.convert.converter.Converter

internal class GroupIdConverter : Converter<String, GroupId> {
    override fun convert(source: String): GroupId = GroupId(source)
}
