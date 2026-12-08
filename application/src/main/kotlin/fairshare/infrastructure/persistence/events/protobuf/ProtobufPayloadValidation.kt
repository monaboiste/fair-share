package fairshare.infrastructure.persistence.events.protobuf

import com.google.protobuf.Message

internal fun Message.requireNoUnknownFields() {
    require(unknownFields.asMap().isEmpty()) { "Unknown fields in ${descriptorForType.fullName}" }
}
