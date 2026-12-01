package fairshare.application.events.commands

import fairshare.domain.events.StreamRevision
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class AppendResultTest : ExpectSpec() {
    init {
        expect("revision zero cannot describe a written batch") {
            shouldThrow<IllegalArgumentException> { AppendResult.Appended(StreamRevision.INITIAL) }
        }

        expect("only a written batch has an assigned revision") {
            val outcomes = listOf(AppendResult.RevisionMismatch, AppendResult.Appended(StreamRevision(7)))

            val revisions = outcomes.mapNotNull { outcome ->
                when (outcome) {
                    is AppendResult.Appended -> outcome.revision
                    AppendResult.RevisionMismatch -> null
                }
            }

            revisions shouldBe listOf(StreamRevision(7))
        }
    }
}
