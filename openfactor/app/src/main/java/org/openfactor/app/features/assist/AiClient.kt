package org.openfactor.app

import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Talks to the person's provider, straight from the phone and over HTTPS only. Nothing here is logged, no redirect is
 * followed with a key in hand, and nothing is ever sent twice: a request costs the person money.
 */
internal class AiClient(private val route: (String) -> String = { it }, private val patience: Long = 180_000, private val silence: Int = 75_000) {

    /** The provider's own list. A key that is refused fails here, before anything is kept. */
    suspend fun models(connection: AiConnection, key: String): List<AiModel> {
        aiKeyCheck(connection, key)?.let { check ->
            // Only a clear "no" counts: these pages are not part of asking about a meal.
            try { exchange(check, false) { it.readText() } } catch (failure: AiException) { if (failure.problem in setOf(AiProblem.KEY, AiProblem.CREDIT, AiProblem.OFFLINE)) throw failure }
        }
        val body = exchange(aiModelsCall(connection, key), false) { it.readText() }
        return try { aiModels(connection.provider, body) } catch (_: Exception) { throw AiException(AiProblem.UNREADABLE) }
    }

    /** Hands over the words of the answer as they come. True when it broke off before its end. */
    suspend fun ask(connection: AiConnection, key: String, question: AiQuestion, session: String, onWords: (String) -> Unit): Boolean {
        val stream = AiStream(connection.provider.format)
        exchange(aiCall(connection, key, question, session), question.photos.isNotEmpty()) { reader ->
            while (!stream.finished) onWords(stream.line(reader.readLine() ?: break))
            onWords(stream.end())
        }
        return stream.cut || !stream.finished
    }

    private suspend fun <T> exchange(call: AiCall, photo: Boolean, read: (BufferedReader) -> T): T = try {
        withTimeout(patience) {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val connection = URL(route(call.url)).openConnection() as? HttpsURLConnection ?: throw AiException(AiProblem.OFFLINE)
                    // Closing the socket is the only thing that ends a blocked read, so Stop takes effect at once.
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { connection.disconnect() } }
                    try { connection.send(call, photo, read) }
                    catch (failure: Exception) {
                        ensureActive()
                        throw when (failure) { is AiException -> failure; is SocketTimeoutException -> AiException(AiProblem.SLOW); else -> AiException(AiProblem.OFFLINE) }
                    } finally { closer.cancel() }
                }
            }
        }
    } catch (_: TimeoutCancellationException) { throw AiException(AiProblem.SLOW) }

    private fun <T> HttpsURLConnection.send(call: AiCall, photo: Boolean, read: (BufferedReader) -> T): T {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = 15_000
        readTimeout = silence
        call.headers.forEach(::setRequestProperty)
        call.body?.toByteArray()?.let { body ->
            doOutput = true
            // A body of known length is written once and cannot be replayed by the platform on a dropped connection.
            setFixedLengthStreamingMode(body.size)
            outputStream.use { it.write(body) }
        }
        val status = responseCode
        if (status != HttpURLConnection.HTTP_OK) throw AiException(aiProblem(status, errorStream?.let { Bounded(it, 64_000).bufferedReader().readText() }.orEmpty(), photo))
        return Bounded(inputStream, 12_000_000).bufferedReader().use(read)
    }

    /** No answer is this long; something else is talking. */
    private class Bounded(input: InputStream, private var left: Int) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) take(1) }
        override fun read(bytes: ByteArray, offset: Int, length: Int): Int = super.read(bytes, offset, length).also { if (it > 0) take(it) }
        private fun take(count: Int) { left -= count; if (left < 0) throw AiException(AiProblem.UNREADABLE) }
    }
}
