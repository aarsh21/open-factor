package org.openfactor.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.math.BigDecimal
import java.math.BigInteger
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SyncLogin(val token: String, val sessionId: String, val accountId: String)
/** What a server says about itself. One that is older than partial reps refuses any workout that holds them. */
internal data class SyncServer(val id: String, val acceptsPartialReps: Boolean)
internal data class SyncSummary(val count: Int, val generation: String)

internal class SyncHttpException(val status: Int, val code: String? = null) : IOException("HTTP $status")

internal fun normalizeSyncServer(input: String): String {
    val value = input.trim()
    if (value.isEmpty() || value.length > 2048) throw IllegalArgumentException("Invalid server address")
    if (value.any { it.isWhitespace() || it.isISOControl() || it.code < 0x20 || it.code == 0x7f }) {
        throw IllegalArgumentException("Invalid server address")
    }
    val uri = try {
        URI(value)
    } catch (_: URISyntaxException) {
        throw IllegalArgumentException("Invalid server address")
    }
    if (!"https".equals(uri.scheme, ignoreCase = true) || uri.isOpaque) {
        throw IllegalArgumentException("Server address must use HTTPS")
    }
    val authority = uri.rawAuthority ?: throw IllegalArgumentException("Invalid server address")
    if (uri.rawUserInfo != null || authority.contains('@')) {
        throw IllegalArgumentException("Server address must not include credentials")
    }
    if (uri.rawQuery != null || uri.rawFragment != null) {
        throw IllegalArgumentException("Server address must not include a query or fragment")
    }
    val path = uri.rawPath
    if (path != null && path.isNotEmpty() && path != "/") {
        throw IllegalArgumentException("Server address must not include a path")
    }
    val host = uri.host
    if (host.isNullOrBlank() || host.contains('%')) throw IllegalArgumentException("Invalid server address")
    if (authority.endsWith(":")) throw IllegalArgumentException("Invalid server address")
    val port = uri.port
    if (port != -1 && port !in 1..65535) throw IllegalArgumentException("Invalid server port")
    val normalizedHost = host.lowercase(Locale.ROOT)
    val portPart = if (port == -1 || port == 443) "" else ":$port"
    return "https://$normalizedHost$portPart"
}

internal class SyncApi(server: String, val token: String = "") {
    val server: String = normalizeSyncServer(server)

    init {
        if (token.any { it.isISOControl() || it.code < 0x20 || it.code == 0x7f }) {
            throw IllegalArgumentException("Invalid token")
        }
    }

    fun info(): SyncServer {
        val json = requestObject("GET", "/v1/info", authenticated = false)
        if (strictInt(json, "version") != 1) throw IOException("Unsupported server version")
        val accepts = json.optJSONArray("accepts")
        return SyncServer(strictString(json, "serverId"), accepts != null && (0 until accepts.length()).any { accepts.opt(it) == "partialReps" })
    }

    fun login(username: String, password: String, device: String): SyncLogin {
        if (username.isBlank() || password.isEmpty() || device.isBlank()) {
            throw IllegalArgumentException("Invalid credentials")
        }
        val body = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("device", device)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val json = requestObject("POST", "/v1/sessions", body = body, authenticated = false)
        return SyncLogin(
            token = strictString(json, "token"),
            sessionId = strictString(json, "sessionId"),
            accountId = strictString(json, "accountId"),
        )
    }

    fun summary(): SyncSummary {
        val json = requestObject("GET", "/v1/sync/summary", authenticated = true)
        val count = strictInt(json, "count")
        if (count < 0) throw malformed()
        return SyncSummary(count = count, generation = strictString(json, "generation"))
    }

    fun devices(): List<SyncDevice> {
        val json = requestObject("GET", "/v1/sessions", authenticated = true)
        val sessions = strictArray(json, "sessions")
        val result = ArrayList<SyncDevice>(sessions.length())
        for (index in 0 until sessions.length()) {
            val item = sessions.opt(index) as? JSONObject ?: throw malformed()
            val createdAt = strictLong(item, "createdAt")
            if (createdAt < 0) throw malformed()
            result.add(
                SyncDevice(
                    id = strictString(item, "id"),
                    device = strictString(item, "device"),
                    createdAt = createdAt,
                )
            )
        }
        return result
    }

    fun revoke(id: String) {
        if (id.isEmpty() || id.isBlank() || id == "." || id == "..") {
            throw IllegalArgumentException("Invalid session id")
        }
        request("DELETE", "/v1/sessions/${encodePathSegment(id)}", authenticated = true, expectBody = false)
    }

    fun push(generation: String, operations: JSONArray): JSONArray {
        if (generation.isEmpty()) throw IllegalArgumentException("Invalid generation")
        if (operations.length() > MAX_BATCH_OPERATIONS) throw IllegalArgumentException("Too many operations")
        val payload = JSONObject()
            .put("generation", generation)
            .put("operations", operations)
            .toString()
            .toByteArray(Charsets.UTF_8)
        val json = requestObject("POST", "/v1/sync/push", body = payload, authenticated = true)
        val results = strictArray(json, "results")
        for (index in 0 until results.length()) {
            val item = results.opt(index) as? JSONObject ?: throw malformed()
            strictString(item, "opId")
            strictString(item, "status")
        }
        return results
    }

    fun pull(generation: String, after: Long, limit: Int): JSONObject {
        if (generation.isEmpty()) throw IllegalArgumentException("Invalid generation")
        if (after < 0) throw IllegalArgumentException("Invalid cursor")
        if (limit !in 1..MAX_PULL_LIMIT) throw IllegalArgumentException("Invalid limit")
        val query = "generation=${encodeQuery(generation)}&after=$after&limit=$limit"
        val json = requestObject("GET", "/v1/sync/pull?$query", authenticated = true)
        val changes = strictArray(json, "changes")
        val cursor = strictLong(json, "cursor")
        if (cursor < 0 || cursor < after) throw malformed()
        if (!json.has("more") || json.isNull("more")) throw malformed()
        if (json.opt("more") !is Boolean) throw malformed()
        for (index in 0 until changes.length()) {
            val item = changes.opt(index) as? JSONObject ?: throw malformed()
            strictString(item, "id")
            if (strictLong(item, "version") < 1) throw malformed()
            if (!item.has("workout")) throw malformed()
            val workout = item.opt("workout")
            if (workout !== JSONObject.NULL && workout !is JSONObject) throw malformed()
        }
        return json
    }

    private fun requestObject(
        method: String,
        path: String,
        body: ByteArray? = null,
        authenticated: Boolean,
    ): JSONObject {
        val bytes = request(method, path, body, authenticated, expectBody = true)
        return try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (_: JSONException) {
            throw malformed()
        }
    }

    private fun request(
        method: String,
        path: String,
        body: ByteArray? = null,
        authenticated: Boolean,
        expectBody: Boolean,
    ): ByteArray {
        if (body != null && body.size > MAX_REQUEST_BYTES) throw IllegalArgumentException("Request too large")
        val url = try {
            URL(server + path)
        } catch (_: IOException) {
            throw IllegalArgumentException("Invalid server address")
        }
        if (!"https".equals(url.protocol, ignoreCase = true)) throw IllegalArgumentException("Server address must use HTTPS")
        val connection = try {
            url.openConnection() as? HttpsURLConnection
        } catch (_: IOException) {
            null
        } ?: throw IOException("Network request failed")
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (authenticated && token.isNotEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { output -> output.write(body) }
            }
            val status = connection.responseCode
            if (status !in 200..299) throw SyncHttpException(status, connection.errorCode())
            if (!expectBody) return ByteArray(0)
            val input = connection.inputStream ?: throw malformed()
            return input.use { readBounded(it) }
        } catch (failure: SyncHttpException) {
            throw failure
        } catch (failure: IOException) {
            throw failure
        } catch (_: RuntimeException) {
            throw IOException("Network request failed")
        } finally {
            connection.disconnect()
        }
    }

    /** Why it was refused, in the server's own word for it. Anything else that answers has none. */
    private fun HttpsURLConnection.errorCode(): String? = try {
        errorStream?.use { JSONObject(String(readBounded(it), Charsets.UTF_8)).opt("error") as? String }
    } catch (_: IOException) { null } catch (_: JSONException) { null }

    private fun readBounded(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_RESPONSE_BYTES) throw IOException("Server response too large")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun strictString(json: JSONObject, name: String): String {
        if (!json.has(name) || json.isNull(name)) throw malformed()
        val value = json.opt(name) as? String ?: throw malformed()
        if (value.isEmpty()) throw malformed()
        return value
    }

    private fun strictInt(json: JSONObject, name: String): Int {
        val value = strictLong(json, name)
        if (value < Int.MIN_VALUE || value > Int.MAX_VALUE) throw malformed()
        return value.toInt()
    }

    private fun strictLong(json: JSONObject, name: String): Long {
        if (!json.has(name) || json.isNull(name)) throw malformed()
        val number = json.opt(name) as? Number ?: throw malformed()
        return when (number) {
            is Int -> number.toLong()
            is Long -> number
            is Short -> number.toLong()
            is Byte -> number.toLong()
            is BigInteger -> number.toString().toLongOrNull() ?: throw malformed()
            is BigDecimal -> try {
                number.longValueExact()
            } catch (_: ArithmeticException) {
                throw malformed()
            }
            else -> {
                val value = number.toDouble()
                if (!value.isFinite() || value != Math.rint(value) ||
                    value < Long.MIN_VALUE || value > Long.MAX_VALUE
                ) throw malformed()
                value.toLong()
            }
        }
    }

    private fun strictArray(json: JSONObject, name: String): JSONArray {
        if (!json.has(name) || json.isNull(name)) throw malformed()
        return json.opt(name) as? JSONArray ?: throw malformed()
    }

    private fun encodeQuery(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun encodePathSegment(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val result = StringBuilder(bytes.size)
        for (byte in bytes) {
            val code = byte.toInt() and 0xff
            val char = code.toChar()
            if (char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' ||
                char == '-' || char == '_' || char == '.' || char == '~'
            ) {
                result.append(char)
            } else {
                result.append('%')
                result.append("0123456789ABCDEF"[code ushr 4])
                result.append("0123456789ABCDEF"[code and 0x0f])
            }
        }
        return result.toString()
    }

    private fun malformed(): Nothing = throw IOException("Malformed server response")

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_REQUEST_BYTES = 1_048_576
        const val MAX_RESPONSE_BYTES = 8_388_608
        const val MAX_BATCH_OPERATIONS = 32
        const val MAX_PULL_LIMIT = 1_000
    }
}
