package org.openfactor.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import org.json.JSONArray
import org.json.JSONObject

/**
 * Every provider at once, on this device only. It speaks real HTTPS with a certificate made for this test, which only
 * this test process trusts, so no key, account or network is ever needed.
 */
internal class FakeProvider : Closeable {
    class Asked(val path: String, val headers: Map<String, String>, val body: String) {
        val json get() = JSONObject(body)
    }
    class Reply(val status: Int = 200, val body: String = "", val headers: String = "", /** Sent one at a time. */ val parts: List<String> = emptyList(), val pause: Long = 0, val breaks: Boolean = false)

    val asked = CopyOnWriteArrayList<Asked>()
    /** Asked about a meal, not for a list of models. */
    val meals get() = asked.filter { it.body.isNotEmpty() }
    @Volatile var models: (Asked) -> Reply = { Reply(body = """{"data":[{"id":"plate-1"},{"id":"plate-2"}]}""") }
    @Volatile var answer: (Asked) -> Reply = { chat(ROTI, DAL) }
    /** The other side hung up before the answer was finished. */
    @Volatile var hungUp = 0

    private val before = HttpsURLConnection.getDefaultSSLSocketFactory()
    private val workers = Executors.newCachedThreadPool()
    private val socket: SSLServerSocket
    val address: String

    init {
        val password = "loopback".toCharArray()
        val store = KeyStore.getInstance("PKCS12").apply { InstrumentationRegistry.getInstrumentation().context.assets.open("loopback-only.p12").use { load(it, password) } }
        val trusted = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("loopback", store.getCertificate(store.aliases().nextElement())) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }
        HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }.socketFactory)
        socket = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }.serverSocketFactory.createServerSocket(0, 20, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        address = "https://127.0.0.1:${socket.localPort}"
        workers.execute { runCatching { while (true) socket.accept().let { workers.execute { runCatching { it.use(::serve) } } } } }
    }

    /** What a client for the real addresses is given instead of them; the path shows which provider was meant. */
    fun route(url: String) = address + "/" + url.removePrefix("https://")

    private fun serve(connection: Socket) {
        val input = BufferedInputStream(connection.getInputStream())
        val first = input.line()
        val headers = generateSequence { input.line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { bytes -> var at = 0; while (at < bytes.size) at += input.read(bytes, at, bytes.size - at) }
        val request = Asked(first.split(' ')[1], headers, String(body))
        asked += request
        val reply = if (body.isEmpty()) models(request) else answer(request)
        val output = connection.getOutputStream()
        val length = if (reply.parts.isEmpty()) "Content-Length: ${reply.body.toByteArray().size}\r\n" else ""
        output.write("HTTP/1.1 ${reply.status} x\r\nConnection: close\r\n$length${reply.headers}\r\n${reply.body}".toByteArray())
        output.flush()
        try {
            reply.parts.forEach { part -> output.write(part.toByteArray()); output.flush(); Thread.sleep(reply.pause) }
        } catch (_: java.io.IOException) { hungUp++ }
        // Half an answer: what was sent is read, and then the line goes dead.
        if (reply.breaks) { Thread.sleep(300); (connection as javax.net.ssl.SSLSocket).setSoLinger(true, 0) }
    }

    private fun InputStream.line(): String = StringBuilder().also { line -> while (true) { val c = read(); if (c < 0 || c == '\n'.code) break; if (c != '\r'.code) line.append(c.toChar()) } }.toString()

    override fun close() {
        HttpsURLConnection.setDefaultSSLSocketFactory(before)
        runCatching { socket.close() }
        workers.shutdownNow()
    }

    companion object {
        fun food(name: String, amount: Double, unit: String, grams: Int, kcal: Int?, protein: Double = 5.0, carbs: Double = 20.0, fat: Double = 3.0, sure: Boolean = true, others: List<String> = emptyList(), said: String = "", each: Double? = null): JSONObject =
            JSONObject().put("name", name).put("others", JSONArray(others)).put("amount", amount).put("unit", unit).put("grams", grams)
                .put("kcal", kcal).put("protein", protein.takeIf { kcal != null }).put("carbs", carbs.takeIf { kcal != null }).put("fat", fat.takeIf { kcal != null }).put("sure", sure)
                .put("said", said).put("each", each)

        val ROTI = food("Roti", 2.0, "piece", 80, 260, 8.0, 50.0, 3.0)
        val DAL = food("Dal tadka", 1.0, "katori", 150, 95, 5.0, 12.0, 3.5, sure = false, others = listOf("Sambar"))

        fun words(vararg foods: JSONObject) = JSONObject().put("foods", JSONArray(foods.toList())).toString()
        private fun event(json: Any) = "data: $json\n\n"
        private fun piece(text: String) = JSONObject().put("choices", JSONArray().put(JSONObject().put("delta", JSONObject().put("content", text))))

        /** The format most providers share, in small pieces, as it really comes. */
        fun chat(vararg foods: JSONObject, pause: Long = 0) = Reply(headers = "Content-Type: text/event-stream\r\n", pause = pause,
            parts = words(*foods).chunked(90).map { event(piece(it)) } + event("[DONE]"))
        fun broken(vararg foods: JSONObject) = Reply(headers = "Content-Type: text/event-stream\r\n", breaks = true, parts = words(*foods).dropLast(8).chunked(90).map { event(piece(it)) })

        fun answer(format: AiFormat, words: String): Reply = Reply(headers = "Content-Type: text/event-stream\r\n", parts = when (format) {
            AiFormat.CHAT -> listOf(event(piece(words)), event("[DONE]"))
            AiFormat.RESPONSES -> listOf(event(JSONObject().put("type", "response.output_text.delta").put("delta", words)),
                event(JSONObject().put("type", "response.completed").put("response", JSONObject().put("status", "completed"))))
            AiFormat.MESSAGES -> listOf(event(JSONObject().put("type", "content_block_delta").put("delta", JSONObject().put("type", "text_delta").put("text", words))),
                event(JSONObject().put("type", "message_delta").put("delta", JSONObject().put("stop_reason", "end_turn"))), event(JSONObject().put("type", "message_stop")))
            AiFormat.GEMINI -> listOf(event(JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
                .put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", words))))))))
        })
    }
}
