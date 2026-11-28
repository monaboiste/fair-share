package fairshare.acceptance

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class DurableGroupTest :
    BehaviorSpec({
        given("Fair Share is available") {
            `when`("I create a Group for a weekend trip and follow its Location") {
                then("I can retrieve the same Group and revalidate its committed representation") {
                    val origin = URI.create(System.getenv("FAIR_SHARE_BASE_URL") ?: "http://localhost:8080")
                    val create = HttpRequest.newBuilder(origin.resolve("/groups"))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(
                            HttpRequest.BodyPublishers.ofString(
                                """{"displayName":"Weekend trip","settlementCurrency":"PLN"}""",
                            ),
                        )
                        .build()

                    HttpClient.newHttpClient().use { client ->
                        val created = client.send(create, HttpResponse.BodyHandlers.ofString())
                        created.statusCode() shouldBe 201
                        val body = JsonMapper().readTree(created.body())
                        body.path("displayName").asString() shouldBe "Weekend trip"
                        body.path("settlementCurrency").asString() shouldBe "PLN"
                        body.path("participants").isEmpty shouldBe true
                        body.has("settlementCurrencyLocked") shouldBe false
                        val tag = created.headers().firstValue("ETag").orElseThrow()
                        val location = created.headers().firstValue("Location").orElseThrow()
                        location shouldBe "/groups/${body.path("groupId").asString()}"
                        val read = HttpRequest.newBuilder(origin.resolve(location)).timeout(Duration.ofSeconds(10))
                        val fetched = client.send(read.GET().build(), HttpResponse.BodyHandlers.ofString())
                        fetched.statusCode() shouldBe 200
                        JsonMapper().readTree(fetched.body()) shouldBe body
                        fetched.headers().firstValue("ETag").orElseThrow() shouldBe tag

                        val cached = client.send(
                            read.header("If-None-Match", tag).build(),
                            HttpResponse.BodyHandlers.ofString(),
                        )
                        cached.statusCode() shouldBe 304
                        cached.body() shouldBe ""
                    }
                }
            }
        }
    })
