package dev.sandeep.kanakku.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

sealed class AiError(msg: String) : Exception(msg) {
    class Offline : AiError("No internet connection")
    class Quota : AiError("Gemini's free limit is used up for now")
    class BadKey : AiError("The API key was not accepted")
    class NoKey : AiError("No API key set")
    class Other(msg: String) : AiError(msg)
}

/** Gemini REST calls with JSON output. Each person uses their own AI Studio key. */
class GeminiClient(private val apiKey: String, private val model: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    // ------------------------------------------------------------ voice

    suspend fun parseVoice(wav: File, ctx: PromptContext): ParsedExpense {
        val b64 = Base64.encodeToString(wav.readBytes(), Base64.NO_WRAP)
        val body = buildJsonObject {
            // Standing rules go in the system instruction; the turn itself carries only "now" and the audio.
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", Prompts.VOICE_RULES) } } }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", Prompts.voiceTurn(ctx)) }
                        addJsonObject { putJsonObject("inlineData") { put("mimeType", "audio/wav"); put("data", b64) } }
                    }
                }
            }
            put("generationConfig", jsonConfig(Prompts.expenseSchema(ctx)))
        }
        val p = json.decodeFromString(ParsedExpense.serializer(), generate(body))
        // The app does the arithmetic itself; the model only reports the sum it heard.
        val sum = p.calc?.let { Calc.eval(it) }
        return if (sum != null && sum > 0) p.copy(amount = sum, note = p.note?.takeIf { it.isNotBlank() } ?: Calc.pretty(p.calc)) else p
    }

    // ------------------------------------------------------------ sms

    @Serializable
    data class SmsItem(
        val index: Int,
        val isTransaction: Boolean = false,
        val type: String = "DEBIT",
        val amount: Double? = null,
        val payee: String? = null,
        val date: String? = null,
        val time: String? = null,
        val last4: String? = null,
    )

    suspend fun parseSms(messages: List<String>, now: LocalDateTime): List<SmsItem> {
        val body = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", Prompts.sms(messages, now)) } }
                }
            }
            put("generationConfig", jsonConfig(Prompts.smsSchema()))
        }
        return json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(SmsItem.serializer()), generate(body))
    }

    // ------------------------------------------------------------ models

    /** Lists the models this key can call with generateContent. */
    suspend fun listModels(): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$BASE/models?pageSize=1000").header("x-goog-api-key", apiKey).get().build()
        val text = execute(req)
        json.parseToJsonElement(text).jsonObject["models"]?.jsonArray.orEmpty().mapNotNull { m ->
            val o = m.jsonObject
            val methods = o["supportedGenerationMethods"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            o["name"]?.jsonPrimitive?.content?.removePrefix("models/")?.takeIf { "generateContent" in methods }
        }
    }

    // ------------------------------------------------------------ plumbing

    private fun jsonConfig(schema: JsonObject) = buildJsonObject {
        put("responseMimeType", "application/json")
        put("responseSchema", schema)
        put("temperature", 0)
    }

    private suspend fun generate(body: JsonObject): String = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("$BASE/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val text = execute(req)
        val root = json.parseToJsonElement(text).jsonObject
        val parts = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?: throw AiError.Other("Gemini returned no answer")
        // Thinking models may send a thought part first; take the last text part.
        parts.mapNotNull { p -> p.jsonObject.takeIf { it["thought"]?.jsonPrimitive?.content != "true" }?.get("text")?.jsonPrimitive?.content }
            .lastOrNull() ?: throw AiError.Other("Gemini returned no text")
    }

    private fun execute(req: Request): String {
        val resp = try { http.newCall(req).execute() } catch (e: IOException) { throw AiError.Offline() }
        resp.use {
            val text = it.body.string()
            when (it.code) {
                in 200..299 -> return text
                429 -> throw AiError.Quota()
                503 -> throw AiError.Other("Gemini is busy right now")
                400 -> if (text.contains("API_KEY_INVALID") || text.contains("API key not valid")) throw AiError.BadKey()
                    else throw AiError.Other(errorMessage(text))
                401, 403 -> throw AiError.BadKey()
                else -> throw AiError.Other(errorMessage(text).ifBlank { "Gemini error ${it.code}" })
            }
        }
    }

    private fun errorMessage(text: String) = runCatching {
        json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
    }.getOrNull() ?: ""

    companion object {
        private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

        /**
         * Picks a default: a Flash model (not Lite unless that's all there is), stable before preview,
         * highest version first. Image, audio-out, live and embedding models are left out.
         */
        /**
         * Picks a default: the smallest current model, Flash-Lite (less demand, faster, plenty for one short
         * clip), then Flash. Stable before preview, highest version first.
         */
        fun pickDefault(models: List<String>): String? {
            val skip = listOf("image", "tts", "live", "audio", "embedding", "native", "robotics", "computer")
            val flash = models.filter { m -> "flash" in m && skip.none { it in m } }
            fun version(m: String) = Regex("""gemini-(\d+(?:\.\d+)?)""").find(m)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            return flash.sortedWith(
                compareBy<String>({ "lite" !in it }, { "preview" in it || "exp" in it }, { -version(it) }, { it.length })
            ).firstOrNull()
        }
    }
}

data class PromptContext(
    val now: LocalDateTime,
    val categories: List<String>,
    val accounts: List<String>,
)

object Prompts {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm, EEEE")

    fun voiceTurn(c: PromptContext) = "Now is ${c.now.format(fmt)} in Asia/Kolkata (India). Here is the voice note."

    val VOICE_RULES = """
You turn one short voice note about money into JSON. The speaker may use English, Malayalam (in Malayalam script or Manglish), Hindi or Hinglish, often mixed.
Resolve dates and times against the "now" given with the note.
Rules:
- amount: rupees as a number. "k" = thousand, lakh = 100000; Malayalam: nooru = 100, ayiram = 1000, laksham = 100000. If no amount is heard, null.
- calc: if they say a sum, write it with digits and + - * / only, else null. "23000 by 4" or "23000 divided by 4" → "23000/4"; "15k split between 3" → "15000/3"; "half of 500" → "500/2"; "3 into 40" (Indian English) → "3*40"; "200 plus 50" → "200+50". Also give amount as your own result.
- Splitting with named people means the speaker's share: divide by the number of people named plus the speaker. "1200, split with Sandeep, Medha and Mishal" → calc "1200/4", note "Split 4 ways with Sandeep, Medha, Mishal". The same for Manglish ("Sandeepum Medhayum aayi share cheythu" → 3 ways). If they say the total is their own share already, don't divide.
- type: CREDIT only if they received money (salary, refund, cashback, "got", "kitti", "credited"); otherwise DEBIT.
- payee: the shop, place or app they paid, short, written in English letters (transliterate Malayalam names). A person only if they actually paid that person ("gave Arun 500"). People they split the bill with are never the payee: then use the shop, or else the item ("Biriyani").
- note: anything else useful in a few words, else null.
- category: exactly one of the allowed values; use "Others" if unsure, "Income" for money received.
- account: one of the allowed values only if they said how they paid (cash, a bank, a card, GPay/UPI), else null.
- date: YYYY-MM-DD only if they said a day or date. Resolve "yesterday", "innale", "minyaannu", "last Friday", "the 5th" against now. Never a future date unless clearly said. Otherwise null.
- time: HH:mm (24 h) only if they said a time or a part of the day: morning 09:00, afternoon 13:00, evening 18:00, night 21:00. "2 manikku" at lunch is 14:00; small hours without am/pm usually mean pm. Otherwise null.
- transcript: what was said, in the original language and script.
- confidence: 0 to 1, how sure you are of the amount.
""".trim()

    fun expenseSchema(c: PromptContext): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("type") { put("type", "STRING"); putJsonArray("enum") { add("DEBIT"); add("CREDIT") } }
            putJsonObject("amount") { put("type", "NUMBER"); put("nullable", true) }
            putJsonObject("calc") { put("type", "STRING"); put("nullable", true); put("description", "the spoken sum, digits and + - * / only, e.g. 23000/4") }
            putJsonObject("payee") { put("type", "STRING"); put("nullable", true) }
            putJsonObject("note") { put("type", "STRING"); put("nullable", true) }
            putJsonObject("category") { put("type", "STRING"); putJsonArray("enum") { c.categories.forEach { add(it) } } }
            putJsonObject("account") {
                put("type", "STRING"); put("nullable", true)
                if (c.accounts.isNotEmpty()) putJsonArray("enum") { c.accounts.forEach { add(it) } }
            }
            putJsonObject("date") { put("type", "STRING"); put("nullable", true); put("description", "YYYY-MM-DD") }
            putJsonObject("time") { put("type", "STRING"); put("nullable", true); put("description", "HH:mm 24h") }
            putJsonObject("transcript") { put("type", "STRING") }
            putJsonObject("confidence") { put("type", "NUMBER") }
        }
        put("required", buildJsonArray { add("type"); add("amount"); add("category"); add("transcript") })
        put("propertyOrdering", JsonArray(listOf("transcript", "type", "calc", "amount", "payee", "note", "category", "account", "date", "time", "confidence").map { JsonPrimitive(it) }))
    }

    fun sms(messages: List<String>, now: LocalDateTime) = buildString {
        appendLine("Below are Indian bank or UPI text messages, numbered. For each, say whether it records money that actually moved")
        appendLine("(not OTPs, offers, reminders, requests or failed payments). Today is ${now.format(fmt)}.")
        appendLine("For real ones give type DEBIT (money out) or CREDIT (money in), amount in rupees, payee (merchant, person or source,")
        appendLine("short, title case), date YYYY-MM-DD and time HH:mm if the message has them, and the account or card's last digits.")
        appendLine("Return one item per message with its index.")
        messages.forEachIndexed { i, m -> appendLine("[$i] ${m.replace('\n', ' ')}") }
    }

    fun smsSchema(): JsonObject = buildJsonObject {
        put("type", "ARRAY")
        putJsonObject("items") {
            put("type", "OBJECT")
            putJsonObject("properties") {
                putJsonObject("index") { put("type", "INTEGER") }
                putJsonObject("isTransaction") { put("type", "BOOLEAN") }
                putJsonObject("type") { put("type", "STRING"); putJsonArray("enum") { add("DEBIT"); add("CREDIT") } }
                putJsonObject("amount") { put("type", "NUMBER"); put("nullable", true) }
                putJsonObject("payee") { put("type", "STRING"); put("nullable", true) }
                putJsonObject("date") { put("type", "STRING"); put("nullable", true) }
                putJsonObject("time") { put("type", "STRING"); put("nullable", true) }
                putJsonObject("last4") { put("type", "STRING"); put("nullable", true) }
            }
            put("required", buildJsonArray { add("index"); add("isTransaction") })
        }
    }
}
