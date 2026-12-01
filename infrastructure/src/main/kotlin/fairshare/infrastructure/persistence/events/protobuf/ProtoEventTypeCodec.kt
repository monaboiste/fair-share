package fairshare.infrastructure.persistence.events.protobuf

import com.google.protobuf.InvalidProtocolBufferException
import fairshare.domain.events.DomainEvent
import fairshare.domain.validation.InvalidInputException
import fairshare.infrastructure.persistence.events.EncodedEvent
import fairshare.infrastructure.persistence.events.EventTypeCodec

/** Applies a common rejection and redaction policy to Protobuf event readers. */
internal abstract class ProtoEventTypeCodec<E : DomainEvent> : EventTypeCodec<E> {
    final override fun decode(event: EncodedEvent): E {
        require(event.type == eventType) { "Unsupported event type ${event.type}" }
        return try {
            decodePayload(event.version, event.payload)
        } catch (failure: InvalidProtocolBufferException) {
            throw malformedPayload(failure)
        } catch (failure: InvalidInputException) {
            throw invalidRecordedValue(failure)
        }
    }

    protected abstract fun decodePayload(version: Int, payload: ByteArray): E

    protected fun unsupportedVersion(version: Int): Nothing =
        throw IllegalArgumentException("Unsupported event format $eventType v$version")

    /** Removes the partially decoded message that the parser can attach to a failure. */
    private fun malformedPayload(failure: InvalidProtocolBufferException): IllegalArgumentException {
        failure.setUnfinishedMessage(null)
        return IllegalArgumentException("Malformed Protobuf event payload", failure)
    }

    /** Retains the validation code without exposing rejected recorded values. */
    private fun invalidRecordedValue(failure: InvalidInputException): IllegalArgumentException =
        IllegalArgumentException(
            "Invalid recorded event value: ${failure.code.id}",
            InvalidInputException(failure.code, failure.code.id),
        )
}
