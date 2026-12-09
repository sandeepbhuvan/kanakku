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
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", Prompts.voiceSystem(ctx)) } } }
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

    // ------------------------------------------------------------ splits

    /**
     * One call for the Split tab: typed text, a voice clip and/or a bill photo in, items and people out.
     * The app does all the maths; the model only reads and tidies.
     */
    suspend fun parseSplit(
        text: String?, wav: File?, imageJpeg: ByteArray?, people: List<String>, groups: Map<String, List<String>>, categories: List<String>,
    ): dev.sandeep.kanakku.split.AiSplit {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", Prompts.SPLIT_RULES) } } }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") {
                        addJsonObject { put("text", Prompts.splitTurn(text, people, groups)) }
                        wav?.let { f -> addJsonObject { putJsonObject("inlineData") { put("mimeType", "audio/wav"); put("data", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)) } } }
                        imageJpeg?.let { b -> addJsonObject { putJsonObject("inlineData") { put("mimeType", "image/jpeg"); put("data", Base64.encodeToString(b, Base64.NO_WRAP)) } } }
                    }
                }
            }
            put("generationConfig", jsonConfig(Prompts.splitSchema(categories)))
        }
        return json.decodeFromString(dev.sandeep.kanakku.split.AiSplit.serializer(), generate(body))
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
    /** The languages the user said they speak, in English, e.g. "English and Malayalam". */
    val languages: String = "English and Malayalam",
    /** ISO code of the user's own currency. */
    val currency: String = "INR",
    /** Each account's exact name (as in [accounts]) and the words that point to it. */
    val accountWords: Map<String, List<String>> = emptyMap(),
    /** Categories the user added themselves, beyond the built-in ones. */
    val customCategories: List<String> = emptyList(),
    /** "KSRTC → Transport, Cash": how the user usually files their payees. */
    val payees: List<String> = emptyList(),
)

object Prompts {
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm, EEEE")

    fun voiceTurn(c: PromptContext) =
        "Now is ${c.now.format(fmt)} in Asia/Kolkata (India). The speaker usually speaks ${c.languages}. Their own currency is ${c.currency}. Here is the voice note."

    val VOICE_RULES = """
You turn one short voice note about money into JSON. The speaker is in India and may use English or any Indian language, often mixed with English, spoken natively or as romanised speech (Manglish, Hinglish, Tanglish and so on).
Resolve dates and times against the "now" given with the note.
Rules:
- amount: a number, in the currency they said (their own currency if they named none). "k" = thousand, lakh = 100000, crore = 10000000. Understand number words in any Indian language (Malayalam nooru = 100, ayiram = 1000, laksham = 100000; Hindi sau = 100, hazaar = 1000). If no amount is heard, null.
- currency: the ISO 4217 code only when they name a currency other than their own: dollars or bucks → USD (unless they say Canadian, Australian, Singapore and so on), dirham → AED, riyal → SAR (QAR if Qatari, OMR if Omani), dinar → KWD (BHD if Bahraini), pounds → GBP, euros → EUR, yen → JPY, ringgit → MYR, baht → THB. "Rupees" when their own currency isn't INR → INR. Otherwise null. Never convert the amount yourself.
- calc: if they say a sum, write it with digits and + - * / only, else null. "23000 by 4" or "23000 divided by 4" → "23000/4"; "15k split between 3" → "15000/3"; "half of 500" → "500/2"; "3 into 40" (Indian English) → "3*40"; "200 plus 50" → "200+50". Also give amount as your own result.
- Splitting with named people means the speaker's share: divide by the number of people named plus the speaker. "1200, split with Sandeep, Medha and Mishal" → calc "1200/4", note "Split 4 ways with Sandeep, Medha, Mishal". The same for Manglish ("Sandeepum Medhayum aayi share cheythu" → 3 ways). If they say the total is their own share already, don't divide.
- type: CREDIT only if they received money (salary, refund, cashback, "got", "kitti", "mila", "credited"); otherwise DEBIT.
- payee: the shop, place or app they paid, short, written in English letters (transliterate names from any script). A person only if they actually paid that person ("gave Arun 500"). People they split the bill with are never the payee: then use the shop, or else the item ("Biriyani").
- note: anything else useful in a few words, else null.
- category: exactly one of the user's categories listed below; use "Others" if unsure, "Income" for money received.
- account: one of the user's accounts listed below, only when they explicitly said how they paid (cash, a bank, a card, GPay/UPI, a wallet). Never guess from the shop or the amount. If what they said fits more than one account equally, or they said nothing about it, null: the app then uses their default account.
- date: YYYY-MM-DD only if they said a day or date. Resolve "yesterday" in any language ("innale", "kal", "nethu"), "day before yesterday" ("minyaannu", "parson"), "last Friday", "the 5th" against now. Hindi "kal" means yesterday when the money is already spent. Never a future date unless clearly said. Otherwise null.
- time: HH:mm (24 h) only if they said a time or a part of the day: morning 09:00, afternoon 13:00, evening 18:00, night 21:00. "2 manikku" at lunch is 14:00; small hours without am/pm usually mean pm. Otherwise null.
- transcript: what was said, in the original language and script.
- confidence: 0 to 1, how sure you are of the amount.
""".trim()

    /** The standing rules plus this user's own categories and accounts. */
    fun voiceSystem(c: PromptContext) = buildString {
        append(VOICE_RULES)
        append("\n\nThe user's categories: ").append(c.categories.joinToString(", ")).append('.')
        if (c.customCategories.isNotEmpty())
            append(" They added ").append(c.customCategories.joinToString(", "))
                .append(" themselves: prefer one of these whenever it fits better than a general one.")
        if (c.accounts.isEmpty()) append("\nThe user has no accounts set up: account is always null.")
        else {
            append("\nThe user's accounts, each with words that refer to it. Return the name before the colon exactly:")
            c.accounts.forEach { a ->
                append("\n- ").append(a)
                c.accountWords[a]?.takeIf { it.isNotEmpty() }?.let { append(": ").append(it.joinToString(", ")) }
            }
        }
        if (c.payees.isNotEmpty()) {
            append("\nPayees the user has paid before, with the category and account they usually use. When the note is about one of them, ")
                .append("write the payee exactly this way and use that category; use that account only if they didn't say how they paid:")
            c.payees.forEach { append("\n- ").append(it) }
        }
    }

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
            putJsonObject("currency") { put("type", "STRING"); put("nullable", true); put("description", "ISO 4217, only for a currency other than the user's own") }
        }
        put("required", buildJsonArray { add("type"); add("amount"); add("category"); add("transcript") })
        put("propertyOrdering", JsonArray(listOf("transcript", "type", "calc", "amount", "currency", "payee", "note", "category", "account", "date", "time", "confidence").map { JsonPrimitive(it) }))
    }

    val SPLIT_RULES = """
You help split a shared bill between friends in India. Input is any mix of: typed text, a voice note (English or any Indian language, often mixed), and a photo of a bill or receipt.
Return JSON only. Do no arithmetic beyond reading numbers; the app works out each person's share.
- The person using the app is "Me". "I", "me", "my", "myself", and the same words in any Indian language ("njan", "ente", "ഞാൻ", "main", "mera", "naan", "nenu", "ami") all mean Me. Include Me in people unless they clearly say they are not part of it.
- people: everyone sharing, as names. Use the spelling from the known people list when a name matches it (allow small spelling or transliteration differences). A group name stands for all its members. Write new names in English letters, title case.
- Bill photo: read every line item. Fix OCR mistakes so names read naturally ("CHKN BIRYNI" → "Chicken Biryani", "P0TAT0" → "Potato"). amount is the line total in rupees (quantity × rate if both are printed). Leave out headings, addresses, GSTIN, phone numbers, bill numbers and dates.
- extras: tax (GST, CGST, SGST, VAT), service charge, tip, delivery, packing, round-off as separate entries; discounts as negative amounts. Never also include them in items.
- total: the bill's grand total if printed or said, else null.
- items: for speech or text without a bill, make items only when they name things with prices ("biryani 300, juice 120"). If they only give a total, items is empty.
- sharedBy on an item: the people who shared that item. Empty list means everyone. "Arun didn't have drinks" → drinks items shared by everyone except Arun. "Medha's juice" → sharedBy ["Medha"].
- quantities on an item: when they say how many each person had, list each person with their count (halves allowed): "I had 2 rotis, Medha 1, Arun half" → [Me 2, Medha 1, Arun 0.5]. People with none are left out. Then sharedBy can be empty.
- unitPrice on an item: the price of ONE, when the price they say or the bill prints is per piece, plate or glass ("roti 20 each", "biryani 250 a plate", a rate column). Then set amount to 0; the app multiplies. If the price said is for the whole line ("rotis 100 in all"), put it in amount and leave unitPrice null. When they give a price and different counts per person without saying "in all", treat it as the price of one.
- shares: only when they say how to divide a total without items: "Medha pays 40%" → PERCENT 40; "Arun pays 500" → AMOUNT 500; "I pay double" → Me PARTS 2. Everyone not listed shares the rest equally. Else empty.
- merchant: the shop or restaurant if known, else null. category: one of the allowed values that best fits the bill.
- transcript: the cleaned-up text you read or heard, short.
""".trim()

    fun splitTurn(text: String?, people: List<String>, groups: Map<String, List<String>>) = buildString {
        appendLine("Known people: ${people.joinToString(", ").ifBlank { "none yet" }}.")
        if (groups.isNotEmpty()) appendLine("Groups: " + groups.entries.joinToString("; ") { (g, m) -> "$g = ${m.joinToString(", ")}" } + ".")
        if (!text.isNullOrBlank()) appendLine("Typed: $text")
        append("Split this.")
    }

    fun splitSchema(categories: List<String>): JsonObject = buildJsonObject {
        put("type", "OBJECT")
        putJsonObject("properties") {
            putJsonObject("transcript") { put("type", "STRING") }
            putJsonObject("merchant") { put("type", "STRING"); put("nullable", true) }
            putJsonObject("category") { put("type", "STRING"); put("nullable", true); if (categories.isNotEmpty()) putJsonArray("enum") { categories.forEach { add(it) } } }
            putJsonObject("people") { put("type", "ARRAY"); putJsonObject("items") { put("type", "STRING") } }
            putJsonObject("items") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("name") { put("type", "STRING") }
                        putJsonObject("amount") { put("type", "NUMBER") }
                        putJsonObject("sharedBy") { put("type", "ARRAY"); putJsonObject("items") { put("type", "STRING") } }
                        putJsonObject("unitPrice") { put("type", "NUMBER"); put("nullable", true) }
                        putJsonObject("quantities") {
                            put("type", "ARRAY")
                            putJsonObject("items") {
                                put("type", "OBJECT")
                                putJsonObject("properties") {
                                    putJsonObject("person") { put("type", "STRING") }
                                    putJsonObject("qty") { put("type", "NUMBER") }
                                }
                                put("required", buildJsonArray { add("person"); add("qty") })
                            }
                        }
                    }
                    put("required", buildJsonArray { add("name"); add("amount") })
                }
            }
            putJsonObject("extras") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("name") { put("type", "STRING") }
                        putJsonObject("amount") { put("type", "NUMBER") }
                    }
                    put("required", buildJsonArray { add("name"); add("amount") })
                }
            }
            putJsonObject("total") { put("type", "NUMBER"); put("nullable", true) }
            putJsonObject("shares") {
                put("type", "ARRAY")
                putJsonObject("items") {
                    put("type", "OBJECT")
                    putJsonObject("properties") {
                        putJsonObject("person") { put("type", "STRING") }
                        putJsonObject("kind") { put("type", "STRING"); putJsonArray("enum") { add("AMOUNT"); add("PERCENT"); add("PARTS") } }
                        putJsonObject("value") { put("type", "NUMBER") }
                    }
                    put("required", buildJsonArray { add("person"); add("kind"); add("value") })
                }
            }
        }
        put("required", buildJsonArray { add("transcript"); add("people"); add("items"); add("extras") })
        put("propertyOrdering", JsonArray(listOf("transcript", "merchant", "category", "people", "items", "extras", "total", "shares").map { JsonPrimitive(it) }))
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
