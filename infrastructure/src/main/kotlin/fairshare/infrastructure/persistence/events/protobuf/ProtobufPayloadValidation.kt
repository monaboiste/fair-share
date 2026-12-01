package fairshare.infrastructure.persistence.events.protobuf

import com.google.protobuf.Message

internal fun Message.requireNoUnknownFields() {
    require(unknownFields.asMap().isEmpty()) { "Unknown fields in ${descriptorForType.fullName}" }
}

/** Rejects strings that the Protobuf Java writer cannot represent losslessly as UTF-8. */
internal fun String.requireValidUtf8(): String {
    require(Charsets.UTF_8.newEncoder().canEncode(this)) { "Value cannot be encoded as UTF-8" }
    return this
}
