package fairshare.domain.groups

import fairshare.domain.events.Decision
import fairshare.domain.money.Currency
import fairshare.domain.validation.InvalidInputException
import fairshare.domain.validation.ValidationErrorCode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class GroupValuesTest :
    ExpectSpec({
        expect("Group IDs have exactly one canonical spelling") {
            val canonical = "abcdef00-0000-0000-0000-000000000001"
            GroupId(canonical).value shouldBe canonical
            listOf(canonical.uppercase(), "1-0-0-0-1", "not-an-id", " $canonical").forEach {
                shouldThrow<IllegalArgumentException> { GroupId(it) }
            }
        }

        expect("blank names are rejected with the intrinsic field code") {
            shouldThrow<InvalidInputException> { DisplayName(" \t\n") }.code shouldBe
                ValidationErrorCode.BLANK_DISPLAY_NAME
        }

        expect("an accepted decision keeps an immutable snapshot of the facts to record") {
            val created = GroupCreated(DisplayName("Trip"), Currency.of("EUR"))
            val source = mutableListOf(created)
            val accepted = Decision.Accepted(source)
            source.clear()
            accepted.events shouldBe listOf(created)
            shouldThrow<UnsupportedOperationException> { (accepted.events as MutableList).clear() }
        }

        expect("recorded Group facts preserve the name and evolve without changing the prior state") {
            val name = DisplayName("  Weekend trip  ")
            val usd = Currency.of("USD")
            val pln = Currency.of("PLN")
            val event = GroupCreated(name, usd)
            val id = GroupId.random()
            val group = Group.from(id, event)
            val changed = group.evolve(SettlementCurrencyChanged(pln))

            group.displayName.value shouldBe "  Weekend trip  "
            group.settlementCurrency shouldBe usd
            changed.id shouldBe id
            changed.displayName shouldBe name
            changed.settlementCurrency shouldBe pln
            shouldThrow<IllegalArgumentException> { group.evolve(event) }
            shouldThrow<IllegalArgumentException> { group.evolve(SettlementCurrencyChanged(usd)) }
        }
    })
