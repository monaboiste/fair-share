package fairshare.infrastructure.persistence.sqlite.events

import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe

class EncodedEventTest :
    ExpectSpec({
        expect("an encoded event owns its payload bytes and exposes only copies") {
            val input = byteArrayOf(1, 2)
            val event = EncodedEvent("test", 1, input)
            input[0] = 0
            event.payload[1] = 0

            event.payload.toList() shouldBe listOf<Byte>(1, 2)
        }
    })
