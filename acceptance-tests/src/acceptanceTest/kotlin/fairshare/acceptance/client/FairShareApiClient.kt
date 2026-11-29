package fairshare.acceptance.client

import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpHeaders
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

internal class FairShareApiClient(
    private val httpClient: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
    baseUrl: URI = URI.create(System.getenv("FAIR_SHARE_BASE_URL") ?: "http://localhost:8080"),
    private val jsonMapper: JsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build(),
) : AutoCloseable {
    private val groupsUrl = baseUrl.resolve("/groups")
    private val requestTimeout = Duration.ofSeconds(10)

    fun createGroup(group: CreateGroupRequest): ApiResponse<GroupResponse> {
        val request = requestTo(groupsUrl)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(jsonMapper.writeValueAsString(group)))
            .build()
        return sendGroupRequest(request, expectedStatus = 201)
    }

    fun getGroup(location: URI): ApiResponse<GroupResponse> =
        sendGroupRequest(requestTo(location).GET().build(), expectedStatus = 200)

    private fun requestTo(uri: URI): HttpRequest.Builder = HttpRequest.newBuilder(uri).timeout(requestTimeout)

    private fun sendGroupRequest(request: HttpRequest, expectedStatus: Int): ApiResponse<GroupResponse> {
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        val status = response.statusCode()
        val uri = response.uri()
        val rawBody = response.body()
        val body = if (status == expectedStatus) decodeGroup(status, uri, rawBody) else null
        return ApiResponse(status, uri, response.headers(), body, rawBody)
    }

    private fun decodeGroup(status: Int, uri: URI, rawBody: String): GroupResponse {
        val message = "Expected a group in HTTP $status from $uri: $rawBody"
        val body: GroupResponse? = try {
            jsonMapper.readValue(rawBody, GroupResponse::class.java)
        } catch (cause: JacksonException) {
            throw IllegalStateException(message, cause)
        }
        return checkNotNull(body) { message }
    }

    override fun close() {
        httpClient.close()
    }
}

internal data class ApiResponse<out T>(
    val statusCode: Int,
    val uri: URI,
    val headers: HttpHeaders,
    val body: T?,
    val rawBody: String,
) {
    val location: URI?
        get() = headers.firstValue("Location").orElse(null)?.let(uri::resolve)
}
