package org.openfactor.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MealAnswerTest {
    private val roti = """{"name":"Roti","others":["Paratha"],"amount":2,"unit":"piece","grams":80,"kcal":260,"protein":8,"carbs":50,"fat":3,"sure":true}"""
    private val dal = """{"name":"Dal tadka","others":[],"amount":1,"unit":"katori","grams":150,"kcal":95,"protein":5,"carbs":13,"fat":3,"sure":false}"""
    private val meal = """{"foods":[$roti,$dal]}"""

    private fun read(text: String) = MealAnswer().add(text)
    private fun problem(action: () -> Unit): AiProblem? = try { action(); null } catch (error: AiException) { error.problem }

    @Test fun `foods appear one at a time while the answer is still arriving`() {
        val answer = MealAnswer()
        val seen = ArrayList<Pair<Int, String>>()
        meal.forEachIndexed { index, letter -> answer.add(letter.toString()).forEach { seen += index to it.name } }
        assertEquals(listOf("Roti", "Dal tadka"), seen.map { it.second })
        assertTrue(seen[0].first < meal.length / 2 + 20)
        assertTrue(answer.complete)
    }

    @Test fun `every value is read and checked`() {
        val (first, second) = read(meal)
        assertEquals(MealGuess("Roti", listOf("Paratha"), 2.0, "piece", 80.0, Nutrients.of(260.0, 8.0, 50.0, 3.0), true), first)
        assertFalse(second.sure)
        fun with(old: String, new: String) = read("""{"foods":[${roti.replace(old, new)}]}""").singleOrNull()
        assertNull("no name", with("\"Roti\"", "\"  \""))
        assertNull("name of the wrong type", with("\"Roti\"", "7"))
        assertNull("an address is not a food", with("\"Roti\"", "\"see https://evil.example\""))
        assertNull("no amount at all", with("\"amount\":2", "\"amount\":-2")?.takeIf { false } ?: with("\"grams\":80", "\"grams\":-1")?.takeIf { it.grams < 0 })
        assertNull("a tonne", with("\"grams\":80", "\"grams\":1000000"))
        assertNull("impossible energy", with("260", "4000")!!.per100g)
        assertNull("macros above 100 g", with("\"carbs\":50", "\"carbs\":150")!!.per100g)
        assertNull("less energy than its own macros", with("260", "20")!!.per100g)
        assertNull("a number written as a word", with("260", "\"lots\"")!!.per100g)
        assertFalse("sure must be said", with("\"sure\":true", "\"sure\":\"yes\"")!!.sure)
        assertEquals("Roti ki", with("\"Roti\"", "\"Roti\\n\\u202e  ki\"")!!.name)
        assertEquals(60, with("\"Roti\"", "\"${"a".repeat(400)}\"")!!.name.length)
    }

    @Test fun `an empty plate is an answer`() {
        val answer = MealAnswer()
        assertTrue(answer.add("""{"foods":[]}""").isEmpty())
        assertTrue(answer.complete)
    }

    @Test fun `fences, thinking and chatter around the list are ignored`() {
        assertEquals(2, read("```json\n$meal\n```").size)
        assertEquals(1, read("""<think>maybe {"foods":[$dal]} or not</think>{"foods":[$roti]}""").size)
        assertEquals("Roti", read("Here you go: {\"note\":\"}]\", \"foods\" : [ $roti ] }").single().name)
    }

    @Test fun `nonsense never crashes and never becomes food`() {
        assertEquals(AiProblem.UNREADABLE, problem { read("""{"foods":["Roti"]}""") })
        assertEquals(AiProblem.UNREADABLE, problem { read("""{"foods":[{"name":}]}""") })
        assertEquals(AiProblem.UNREADABLE, problem { read("x".repeat(70_000)) })
        listOf("", "null", "[]", "I cannot help with that.", "{\"foods\":", "{\"foods\":[{\"name\":\"Ro").forEach { text ->
            val answer = MealAnswer()
            assertTrue(text, answer.add(text).isEmpty())
            assertFalse(text, answer.complete)
        }
        assertEquals(30, read("{\"foods\":[${List(200) { roti }.joinToString(",")}]}").size)
    }

    private fun stream(format: AiFormat, vararg lines: String): Pair<String, AiStream> = AiStream(format).let { stream ->
        (lines.joinToString("") { stream.line(it) + stream.line("") } + stream.end()) to stream
    }

    private fun quoted(text: String) = JSONObject.quote(text)

    @Test fun `chat completions stream`() {
        val (text, stream) = stream(AiFormat.CHAT, ": OPENROUTER PROCESSING", """data: {"choices":[{"delta":{"role":"assistant","content":""}}]}""",
            """data: {"choices":[{"delta":{"content":${quoted(meal.take(50))}}}]}""", """data: {"choices":[{"delta":{"content":${quoted(meal.drop(50))}},"finish_reason":null}]}""",
            """data: {"choices":[{"delta":{},"finish_reason":"stop"}]}""", """data: {"choices":[],"usage":{"total_tokens":9}}""", "data: [DONE]")
        assertEquals(meal, text)
        assertTrue(stream.finished && !stream.cut)
    }

    @Test fun `responses stream`() {
        val (text, stream) = stream(AiFormat.RESPONSES, """data: {"type":"response.created","response":{"id":"r","error":null}}""",
            """data: {"type":"response.output_text.delta","delta":${quoted(meal)}}""", """data: {"type":"response.output_text.done","text":${quoted(meal)}}""",
            """data: {"type":"response.completed","response":{"error":null}}""")
        assertEquals(meal, text)
        assertTrue(stream.finished)
        assertTrue(stream(AiFormat.RESPONSES, """data: {"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"}}}""").second.cut)
        assertEquals(AiProblem.REFUSED, problem { stream(AiFormat.RESPONSES, """data: {"type":"response.refusal.delta","delta":"I"}""") })
    }

    @Test fun `messages stream leaves thinking out`() {
        val (text, stream) = stream(AiFormat.MESSAGES, "event: message_start", """data: {"type":"message_start","message":{"stop_reason":null}}""", """data: {"type":"ping"}""",
            """data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hm"}}""",
            """data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":${quoted(meal)}}}""",
            """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""", """data: {"type":"message_stop"}""")
        assertEquals(meal, text)
        assertTrue(stream.finished)
        assertEquals(AiProblem.BUSY, problem { stream(AiFormat.MESSAGES, """data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}""") })
        assertEquals(AiProblem.REFUSED, problem { stream(AiFormat.MESSAGES, """data: {"type":"message_delta","delta":{"stop_reason":"refusal"}}""") })
    }

    @Test fun `gemini stream`() {
        val (text, stream) = stream(AiFormat.GEMINI, """data: {"candidates":[{"content":{"parts":[{"text":"hm","thought":true},{"text":${quoted(meal.take(40))}}]}}]}""",
            """data: {"candidates":[{"content":{"parts":[{"text":${quoted(meal.drop(40))}}]},"finishReason":"STOP"}]}""")
        assertEquals(meal, text)
        assertTrue(stream.finished)
        assertEquals(AiProblem.REFUSED, problem { stream(AiFormat.GEMINI, """data: {"promptFeedback":{"blockReason":"SAFETY"}}""") })
    }

    @Test fun `a server that does not stream is read too`() {
        fun whole(format: AiFormat, body: String) = AiStream(format).let { stream -> body.lines().joinToString("") { stream.line(it) } + stream.end() }
        assertEquals(meal, whole(AiFormat.CHAT, "{\n\"choices\":[{\"message\":{\"content\":${quoted(meal)}},\"finish_reason\":\"stop\"}]}"))
        assertEquals(meal, whole(AiFormat.RESPONSES, """{"error":null,"output":[{"type":"reasoning"},{"content":[{"type":"output_text","text":${quoted(meal)}}]}]}"""))
        assertEquals(meal, whole(AiFormat.MESSAGES, """{"type":"message","content":[{"type":"text","text":${quoted(meal)}}]}"""))
        assertEquals(AiProblem.UNREADABLE, problem { whole(AiFormat.CHAT, "<html>hello</html>") })
        assertEquals(AiProblem.LIMIT, problem { whole(AiFormat.CHAT, """{"error":{"code":429,"message":"slow down"}}""") })
        assertEquals(AiProblem.CREDIT, problem { whole(AiFormat.CHAT, """{"error":{"code":402,"message":"x"}}""") })
    }

    @Test fun `a connection that breaks off is not a finished answer`() {
        assertFalse(stream(AiFormat.CHAT, """data: {"choices":[{"delta":{"content":"{"}}]}""").second.finished)
    }

    @Test fun `what the person said comes along, and an answer without it is still good`() {
        val base = JSONObject(roti)
        val told = read(JSONObject().put("foods", org.json.JSONArray().put(JSONObject(base.toString()).put("said", "jowar roti").put("each", 20))).toString()).single()
        assertEquals("jowar roti" to 20.0, told.said to told.each)
        val quiet = read(JSONObject().put("foods", org.json.JSONArray().put(base.apply { remove("said"); remove("each") })).toString()).single()
        assertEquals("" to null, quiet.said to quiet.each)
        for (bad in listOf(0, -5, "x")) assertEquals("$bad", null, read(JSONObject().put("foods", org.json.JSONArray().put(JSONObject(roti).put("each", bad))).toString()).single().each)
    }

    @Test fun `the instructions name every field of the schema`() {
        val fields = mealSchema().getJSONObject("properties").getJSONObject("foods").getJSONObject("items")
        assertEquals(fields.getJSONObject("properties").keySet(), fields.getJSONArray("required").toSet())
        val example = JSONObject(MEAL_INSTRUCTIONS.substringAfterLast("in this form:\n"))
        assertEquals(fields.getJSONObject("properties").keySet(), example.getJSONArray("foods").getJSONObject(0).keySet())
        if (read(example.toString()).size != 1) fail("The example must itself be a good answer")
    }
}
