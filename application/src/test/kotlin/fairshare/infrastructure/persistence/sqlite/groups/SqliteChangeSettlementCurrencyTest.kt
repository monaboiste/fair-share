package fairshare.infrastructure.persistence.sqlite.groups

import fairshare.application.events.commands.AppendEvents
import fairshare.application.events.commands.AppendResult
import fairshare.application.events.commands.LoadEvents
import fairshare.application.groups.commands.ChangeSettlementCurrency
import fairshare.application.groups.commands.EstablishGroup
import fairshare.application.groups.commands.EstablishGroupCommand
import fairshare.application.groups.queries.GetGroup
import fairshare.domain.events.EventId
import fairshare.domain.events.PendingEvent
import fairshare.domain.events.StreamId
import fairshare.domain.events.StreamRevision
import fairshare.domain.groups.DisplayName
import fairshare.domain.groups.GroupEstablished
import fairshare.domain.groups.GroupId
import fairshare.domain.groups.SettlementCurrencyChanged
import fairshare.domain.money.Currency
import fairshare.infrastructure.persistence.groups.protobuf.groupEventCodec
import fairshare.infrastructure.persistence.sqlite.JdbcTransactionProbe
import fairshare.infrastructure.persistence.sqlite.TestSqliteDatabase
import fairshare.infrastructure.persistence.sqlite.config.SqliteTransactionManager
import fairshare.infrastructure.persistence.sqlite.events.SqliteEventStore
import fairshare.infrastructure.rest.error.RestExceptionHandler
import fairshare.infrastructure.rest.groups.ChangeSettlementCurrencyController
import fairshare.infrastructure.rest.groups.GetGroupController
import fairshare.infrastructure.rest.groups.GroupIdConverter
import fairshare.infrastructure.rest.groups.expectGroupSnapshot
import fairshare.infrastructure.rest.groups.initialGroupTag
import io.kotest.core.spec.style.ExpectSpec
import io.kotest.datatest.withData
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withTimeout
import liquibase.Contexts
import liquibase.LabelExpression
import liquibase.Liquibase
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.springframework.context.support.StaticMessageSource
import org.springframework.format.support.DefaultFormattingConversionService
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.converter.StringHttpMessageConverter
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.support.TransactionTemplate
import org.sqlite.SQLiteDataSource
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.io.File
import java.net.URI
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlin.time.Duration.Companion.seconds

class SqliteChangeSettlementCurrencyTest :
    ExpectSpec({
        expect("one HTTP change wins from a shared snapshot and a reopened reader sees the winner") {
            val file = tempdir().resolve("groups.db")
            val database = TestSqliteDatabase(file)
            val groupId = GroupApiFixture(database).establish()
            val existingReader = GroupApiFixture(database, database.newDataSource())
            val before = existingReader.mvc().read(groupId)
            val tag = before.etag()
            val snapshots = CyclicBarrier(2)
            val contenders = listOf(GroupApiFixture(database), GroupApiFixture(database, database.newDataSource()))
                .map { fixture ->
                    fixture.mvc(
                        load = LoadEvents { id ->
                            fixture.events.load(id).also { snapshots.await(5, TimeUnit.SECONDS) }
                        },
                    )
                }

            val (first, second) = withTimeout(10.seconds) {
                awaitAll(
                    async(Dispatchers.IO) { contenders[0].change(groupId, tag, "EUR") },
                    async(Dispatchers.IO) { contenders[1].change(groupId, tag, "CHF") },
                )
            }

            setOf(first.status, second.status) shouldBe setOf(204, 412)
            val (winner, loser, currency) =
                if (first.status == 204) Triple(first, second, "EUR") else Triple(second, first, "CHF")
            winner.expectNoContent()
            loser.expectProblemType("group-version-mismatch")
            val reopened = TestSqliteDatabase(file)
            val reopenedApi = GroupApiFixture(reopened)
            val latest = reopenedApi.mvc().get("/groups/${groupId.value}")
                .andExpect { status { isOk() } }
                .expectGroupSnapshot(groupId.value, groupName.value, currency)
                .andReturn().response
            latest.etag() shouldNotBe tag
            val refreshed = existingReader.mvc().read(groupId)
            refreshed.etag() shouldBe latest.etag()
            refreshed.contentAsByteArray shouldBe latest.contentAsByteArray
            val history = reopenedApi.events.load(StreamId(groupId.value)).shouldNotBeNull()
            history.revision shouldBe StreamRevision(2)
            val change = SettlementCurrencyChanged(Currency(currency))
            history.events.map { it.payload } shouldBe listOf(established, change)
        }

        withData("missing view", "unexpected view revision") { damage ->
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupApiFixture(database)
            val groupId = writer.establish()
            val corruption = if (damage == "missing view") {
                "DELETE FROM group_view WHERE group_id = :groupId"
            } else {
                "UPDATE group_view SET revision = 2 WHERE group_id = :groupId"
            }
            writer.jdbc.update(corruption, mapOf("groupId" to groupId.value)) shouldBe 1
            var appended: AppendResult? = null
            val api = writer.mvc(
                append = AppendEvents { id, revision, facts ->
                    writer.events.append(id, revision, facts).also { appended = it }
                },
            )

            val response = api.change(groupId, initialGroupTag(groupId.value), "EUR")

            response.status shouldBe 500
            response.expectProblemType("internal-error")
            appended shouldBe AppendResult.Appended(StreamRevision(2))
            val reader = GroupApiFixture(database, database.newDataSource())
            val history = reader.events.load(StreamId(groupId.value)).shouldNotBeNull()
            history.revision shouldBe StreamRevision(1)
            history.events.single().payload shouldBe established
            reader.mvc().get("/groups/${groupId.value}").andExpect { status { isInternalServerError() } }
        }

        expect("invalid recorded history is a safe HTTP 500 even if the request supplies a stale revision") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val writer = GroupApiFixture(database)
            val groupId = writer.establish()
            database.transactions().executeWithoutResult {
                writer.events.append(
                    StreamId(groupId.value),
                    StreamRevision(1),
                    listOf(PendingEvent(EventId.random(), clock.instant(), SettlementCurrencyChanged(Currency("PLN")))),
                ) shouldBe AppendResult.Appended(StreamRevision(2))
            }

            val response = writer.mvc().change(groupId, initialGroupTag(groupId.value), "EUR")

            response.status shouldBe 500
            response.expectProblemType("internal-error")
            val detail = groupViewJson.readTree(response.contentAsString).path("detail").asString()
            detail shouldBe "An unexpected error occurred."
        }

        expect("loss of commit acknowledgement returns a safe 500 and the committed currency remains visible") {
            val database = TestSqliteDatabase(tempdir().resolve("groups.db"))
            val groupId = GroupApiFixture(database).establish()
            val lostAcknowledgement = SQLException("lost acknowledgement")
            val probe = JdbcTransactionProbe(database.dataSource, afterCommitFailure = lostAcknowledgement)
            val writer = GroupApiFixture(database, probe)

            val response = writer.mvc().change(groupId, initialGroupTag(groupId.value), "CHF")

            response.status shouldBe 500
            response.expectProblemType("internal-error")
            probe.calls.count { it == "commit" } shouldBe 1
            val independent = GroupApiFixture(database, database.newDataSource())
            independent.mvc().get("/groups/${groupId.value}")
                .andExpect { status { isOk() } }
                .expectGroupSnapshot(groupId.value, groupName.value, "CHF")
        }

        expect("a migrated view stays intact on a no-op and persists a real change across reopen") {
            val file = tempdir().resolve("groups.db")
            val groupId = GroupId.random()
            establishBeforeJsonMigration(file, groupId)
            val database = TestSqliteDatabase(file)
            val api = GroupApiFixture(database).mvc()
            val before = api.read(groupId)

            api.change(groupId, before.etag(), "PLN").expectNoContent()
            val afterNoOp = api.read(groupId)
            afterNoOp.etag() shouldBe before.etag()
            afterNoOp.contentAsByteArray shouldBe before.contentAsByteArray

            api.change(groupId, before.etag(), "CHF").expectNoContent()
            val reopened = GroupApiFixture(TestSqliteDatabase(file)).mvc().get("/groups/${groupId.value}")
                .andExpect { status { isOk() } }
                .expectGroupSnapshot(groupId.value, groupName.value, "CHF")
                .andReturn().response
            reopened.etag() shouldNotBe before.etag()
        }
    })

private val clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)
private val groupName = DisplayName("\"Łódź\" \\ / 🚀\u0000\u001a\n\t")
private val established = GroupEstablished(groupName, Currency("PLN"))

private class GroupApiFixture(database: TestSqliteDatabase, source: DataSource = database.dataSource) {
    val jdbc = database.jdbc(source)
    val events = SqliteEventStore(jdbc, groupEventCodec)
    private val views = SqliteGroupViews(jdbc)
    private val tx = database.transactions(source)

    fun establish(): GroupId = EstablishGroup(events, views, tx, clock)(
        EstablishGroupCommand(groupName, established.settlementCurrency),
    )

    fun mvc(load: LoadEvents = events, append: AppendEvents = events): MockMvc {
        val change = ChangeSettlementCurrency(load, append, views, tx, clock)
        val mvcMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build())
        val conversion = DefaultFormattingConversionService().apply { addConverter(GroupIdConverter()) }
        val get = GetGroupController(GetGroup(views))
        return MockMvcBuilders.standaloneSetup(get, ChangeSettlementCurrencyController(change))
            .setControllerAdvice(RestExceptionHandler(StaticMessageSource(), URI.create("https://docs.example.org")))
            .setConversionService(conversion)
            .setMessageConverters(StringHttpMessageConverter(), JacksonJsonHttpMessageConverter(mvcMapper))
            .build()
    }
}

private fun MockMvc.read(groupId: GroupId): MockHttpServletResponse = get("/groups/${groupId.value}")
    .andExpect { status { isOk() } }.andReturn().response

private fun MockMvc.change(groupId: GroupId, tag: String, currency: String): MockHttpServletResponse =
    patch("/groups/${groupId.value}/currency") {
        contentType = MediaType.APPLICATION_JSON
        content = """{"settlementCurrency":"$currency"}"""
        header(HttpHeaders.IF_MATCH, tag)
    }.andReturn().response

private fun MockHttpServletResponse.etag(): String = getHeader(HttpHeaders.ETAG).shouldNotBeNull()

private fun MockHttpServletResponse.expectNoContent() {
    status shouldBe 204
    contentAsByteArray.size shouldBe 0
    getHeader(HttpHeaders.ETAG).shouldBeNull()
}

private fun MockHttpServletResponse.expectProblemType(slug: String) {
    val mediaType = MediaType.parseMediaType(contentType.shouldNotBeNull())
    mediaType.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON) shouldBe true
    val problem = groupViewJson.readTree(contentAsString)
    problem.path("type").asString() shouldBe "https://docs.example.org/problems/$slug"
    problem.has("errors") shouldBe false
    problem.has("code") shouldBe false
}

private fun establishBeforeJsonMigration(file: File, id: GroupId) {
    val source = SQLiteDataSource().apply { url = "jdbc:sqlite:${file.absolutePath}" }
    source.connection.use { connection ->
        ClassLoaderResourceAccessor().use { resources ->
            Liquibase("db/changelog/db.changelog-master.yaml", resources, JdbcConnection(connection)).use {
                it.update(3, Contexts(), LabelExpression())
            }
        }
    }
    val jdbc = NamedParameterJdbcTemplate(source)
    val store = SqliteEventStore(jdbc, groupEventCodec)
    TransactionTemplate(SqliteTransactionManager(source)).executeWithoutResult {
        store.append(
            StreamId(id.value),
            StreamRevision.INITIAL,
            listOf(PendingEvent(EventId.random(), clock.instant(), established)),
        ) shouldBe AppendResult.Appended(StreamRevision(1))
        jdbc.jdbcTemplate.update(
            "INSERT INTO group_view (group_id, revision, display_name, settlement_currency) VALUES (?, 1, ?, ?)",
            id.value,
            groupName.value,
            established.settlementCurrency.code,
        ) shouldBe 1
    }
}
