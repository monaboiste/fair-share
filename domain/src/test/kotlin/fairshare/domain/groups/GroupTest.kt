package fairshare.domain.groups

import fairshare.domain.events.ReplayException
import fairshare.domain.events.StreamRevision
import fairshare.domain.money.Currency
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf

class GroupTest :
    BehaviorSpec({
        val id = GroupId.random()
        val name = DisplayName("  Weekend trip  ")
        val eur = Currency.of("EUR")
        val pln = Currency.of("PLN")
        val chf = Currency.of("CHF")
        val established = GroupEstablished(name, eur)

        given("a newly established Group") {
            `when`("pending events are drained") {
                then("only the establishment event is returned, without changing the initialized Group") {
                    val group = Group.establish(id, name, eur)

                    group.id shouldBe id
                    group.displayName shouldBe name
                    group.settlementCurrency shouldBe eur
                    group.revision shouldBe StreamRevision.INITIAL

                    group.drainPendingEvents() shouldBe listOf(established)
                    group.drainPendingEvents().shouldBeEmpty()

                    group.displayName shouldBe name
                    group.settlementCurrency shouldBe eur
                    group.revision shouldBe StreamRevision.INITIAL
                }
            }
        }

        given("three Group events committed in two batches") {
            val history = listOf(established, SettlementCurrencyChanged(pln), SettlementCurrencyChanged(chf))
            val revision = StreamRevision(2)

            `when`("the Group is rehydrated") {
                then("it restores the latest state and the batch revision without raising events") {
                    val group = Group.rehydrate(id, revision, history)

                    group.id shouldBe id
                    group.displayName shouldBe name
                    group.settlementCurrency shouldBe chf
                    group.revision shouldBe revision
                    group.drainPendingEvents().shouldBeEmpty()
                }
            }

            `when`("the currency changes twice with a no-op between the changes") {
                then("the new state and ordered facts retain the loaded revision") {
                    val group = Group.rehydrate(id, revision, history)

                    group.changeSettlementCurrency(eur)
                    group.settlementCurrency shouldBe eur
                    group.changeSettlementCurrency(eur)
                    group.changeSettlementCurrency(pln)
                    group.settlementCurrency shouldBe pln
                    group.revision shouldBe revision

                    group.drainPendingEvents() shouldBe
                        listOf(SettlementCurrencyChanged(eur), SettlementCurrencyChanged(pln))
                    group.drainPendingEvents().shouldBeEmpty()
                    group.settlementCurrency shouldBe pln
                    group.revision shouldBe revision
                }
            }

            `when`("the current currency is requested") {
                then("there is nothing to append") {
                    val group = Group.rehydrate(id, revision, history)

                    group.changeSettlementCurrency(chf)

                    group.settlementCurrency shouldBe chf
                    group.drainPendingEvents().shouldBeEmpty()
                }
            }
        }

        given("invalid recorded Group history") {
            val revision = StreamRevision(1)

            `when`("no committed revision or no facts are supplied") {
                then("rehydration rejects either invalid input") {
                    shouldThrow<IllegalArgumentException> {
                        Group.rehydrate(id, StreamRevision.INITIAL, listOf(established))
                    }
                    shouldThrow<IllegalArgumentException> {
                        Group.rehydrate(id, revision, emptyList())
                    }
                }
            }

            `when`("the first event changes the currency before establishment") {
                then("rehydration fails at sequence one") {
                    val failure = shouldThrow<GroupReplayException> {
                        Group.rehydrate(id, revision, listOf(SettlementCurrencyChanged(pln), established))
                    }
                    failure.sequence shouldBe 1L
                    failure.cause.shouldBeInstanceOf<IllegalArgumentException>()
                }
            }

            `when`("the Group is established twice") {
                then("rehydration reports the Group, stream revision and offending sequence") {
                    val failure = shouldThrow<ReplayException> {
                        Group.rehydrate(id, revision, listOf(established, established))
                    }
                    failure.shouldBeInstanceOf<GroupReplayException>().groupId shouldBe id
                    failure.revision shouldBe revision
                    failure.sequence shouldBe 2L
                    failure.message shouldContain "groupId=${id.value}"
                    failure.message shouldContain "revision=${revision.value}"
                    failure.message shouldContain "sequence=2"
                    failure.cause.shouldBeInstanceOf<IllegalArgumentException>()
                }
            }

            `when`("a recorded change repeats the current currency") {
                then("rehydration fails at the redundant change") {
                    val changed = SettlementCurrencyChanged(pln)
                    val failure = shouldThrow<GroupReplayException> {
                        Group.rehydrate(id, revision, listOf(established, changed, changed))
                    }
                    failure.sequence shouldBe 3L
                    failure.cause.shouldBeInstanceOf<IllegalArgumentException>()
                }
            }
        }
    })
