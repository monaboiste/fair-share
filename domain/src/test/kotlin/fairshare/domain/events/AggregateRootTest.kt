package fairshare.domain.events

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

class AggregateRootTest :
    BehaviorSpec({
        given("an aggregate with a pending fact") {
            `when`("applying a new event fails") {
                then("only the successfully applied event is pending") {
                    val aggregate = object : AggregateRoot<String, TestFact>("test", StreamRevision.INITIAL) {
                        fun record(event: TestFact) = raiseEvent(event)

                        override fun applyEvent(event: TestFact) {
                            require(event != TestFact.INVALID)
                        }
                    }
                    aggregate.record(TestFact.VALID)

                    shouldThrow<IllegalArgumentException> { aggregate.record(TestFact.INVALID) }

                    aggregate.drainPendingEvents() shouldBe listOf(TestFact.VALID)
                }
            }
        }
    })

private enum class TestFact : DomainEvent {
    VALID,
    INVALID,
}
