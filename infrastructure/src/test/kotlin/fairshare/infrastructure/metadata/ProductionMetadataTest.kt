package fairshare.infrastructure.metadata

import io.kotest.core.spec.style.ExpectSpec
import io.kotest.matchers.shouldBe
import java.time.ZoneOffset

class ProductionMetadataTest :
    ExpectSpec({
        expect("production event times use UTC and the identifiers are random UUIDs") {
            utcClock.zone shouldBe ZoneOffset.UTC
            randomGroupId().value.version() shouldBe 4
            randomEventId().value.version() shouldBe 4
        }
    })
