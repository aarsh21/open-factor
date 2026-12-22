package org.openfactor.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Requests over real HTTPS to a provider that lives in this test. */
class AiClientTest {
    private val fake = FakeProvider()
    private val client = AiClient(fake::route, patience = 4_000, silence = 1_500)
    private val key = "sk-test-0123456789abcdef"
    private val question = MealQuestion("2 rotis and dal", null).asked()

    @After fun close() = fake.close()

    private fun connection(provider: AiProvider) = AiConnection(provider, AiModel("m-1"), if (provider == AiProvider.CUSTOM) "https://food.example/v1" else "")
    private fun problem(photo: Boolean = false, provider: AiProvider = AiProvider.OPENAI): AiProblem? = runBlocking {
        try { client.ask(connection(provider), key, if (photo) MealQuestion("", "aGk=").asked() else question, "s") { }; null } catch (failure: AiException) { failure.problem }
    }

    @Test fun everyProviderIsAskedInItsOwnWordsAndUnderstood() = runBlocking {
        for (provider in AiProvider.entries) {
            fake.asked.clear()
            fake.answer = { FakeProvider.answer(provider.format, FakeProvider.words(FakeProvider.ROTI, FakeProvider.DAL)) }
            val answer = MealAnswer()
            val foods = ArrayList<MealGuess>()
            val cut = client.ask(connection(provider), key, MealQuestion("with ghee", "aGVsbG8=").asked(), "session-1") { foods += answer.add(it) }
            assertFalse(provider.name, cut)
            assertEquals(provider.name, listOf("Roti", "Dal tadka"), foods.map { it.name })
            val asked = fake.asked.single()
            assertTrue("${provider.name} carries the key in a header", asked.headers.values.any { key in it })
            assertFalse("${provider.name} never carries it in the address or the body", key in asked.path || key in asked.body)
            assertTrue("${provider.name} gets the photo and the words", "aGVsbG8=" in asked.body.replace("\\/", "/") && "with ghee" in asked.body)
            assertTrue(provider.name, asked.path.startsWith("/" + connection(provider).base.removePrefix("https://")))
        }
    }

    @Test fun everyProblemHasItsOwnName() {
        fun with(status: Int, body: String = "{}", photo: Boolean = false): AiProblem? { fake.answer = { FakeProvider.Reply(status, body) }; return problem(photo) }
        assertEquals(AiProblem.KEY, with(401))
        assertEquals(AiProblem.CREDIT, with(429, """{"error":{"code":"insufficient_quota"}}"""))
        assertEquals(AiProblem.LIMIT, with(429))
        assertEquals(AiProblem.MODEL, with(404))
        assertEquals(AiProblem.BLIND, with(400, """{"error":{"message":"This model does not support image input"}}""", photo = true))
        assertEquals(AiProblem.BUSY, with(503, "<html>"))
        fake.answer = { FakeProvider.Reply(200, "<html>Sign in to the airport network</html>") }
        assertEquals(AiProblem.UNREADABLE, problem())
        assertEquals("nothing was sent a second time", 7, fake.meals.size)
    }

    @Test fun aKeyIsNeverCarriedToAnotherAddress() {
        fake.answer = { FakeProvider.Reply(307, "", "Location: ${fake.address}/elsewhere\r\n") }
        assertTrue(problem() != null)
        assertEquals(1, fake.asked.size)
    }

    @Test fun silenceEndsAndStopIsImmediate() = runBlocking {
        fake.answer = { FakeProvider.Reply(headers = "Content-Type: text/event-stream\r\n", parts = listOf(": wait\n\n", ": wait\n\n"), pause = 6_000) }
        assertEquals(AiProblem.SLOW, problem())
        val started = System.nanoTime()
        val asking = async { client.ask(connection(AiProvider.MISTRAL), key, question, "s") { } }
        delay(400)
        asking.cancel()
        try { asking.await() } catch (_: CancellationException) { }
        assertTrue("stopping does not wait for the provider", (System.nanoTime() - started) / 1_000_000 < 1_400)
    }

    @Test fun anUnreachableProviderIsSaidToBeUnreachable() {
        fake.close()
        assertEquals(AiProblem.OFFLINE, problem())
    }

    @Test fun whatArrivedBeforeTheLineBrokeIsHandedOver() = runBlocking {
        fake.answer = { FakeProvider.broken(FakeProvider.ROTI, FakeProvider.DAL) }
        val answer = MealAnswer()
        val foods = ArrayList<MealGuess>()
        val cut = try { client.ask(connection(AiProvider.GROQ), key, question, "s") { foods += answer.add(it) } } catch (_: AiException) { true }
        assertTrue(cut)
        assertEquals(listOf("Roti"), foods.map { it.name })
        assertFalse(answer.complete)
    }

    @Test fun anOpenListOfModelsDoesNotProveAKey() = runBlocking {
        fake.models = { asked -> if (asked.path.endsWith("/key")) FakeProvider.Reply(401, """{"error":{"message":"User not found.","code":401}}""")
            else FakeProvider.Reply(body = """{"data":[{"id":"google/gemini-helium","architecture":{"input_modalities":["image","text"],"output_modalities":["text"]}}]}""") }
        val refused = try { client.models(connection(AiProvider.OPENROUTER), key); null } catch (failure: AiException) { failure.problem }
        assertEquals(AiProblem.KEY, refused)
    }

    @Test fun nothingAboutTheKeyIsLogged() {
        fake.answer = { FakeProvider.Reply(401, """{"error":{"message":"Incorrect API key provided: $key"}}""") }
        problem()
        val log = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "4000")).inputStream.bufferedReader().use { it.readText() }
        assertFalse(key in log)
        assertFalse(key in AiException(AiProblem.KEY).toString() + aiCall(connection(AiProvider.OPENAI), key, question, "s"))
    }
}
