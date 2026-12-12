package com.lexi.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import com.lexi.android.core.lookup.LookupInput

class LookupService {
    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun examples(word: String): List<Example> =
        parseYoudaoExamples(requestYoudao("lj:$word", """{"count":12,"dicts":[["blng_sents"]]}"""), word)

    suspend fun chineseDefinitions(word: String): String =
        parseYoudaoDefinitions(requestYoudao(word, """{"count":3,"dicts":[["ec","blng_sents_part"]]}"""), word)

    private suspend fun requestYoudao(query: String, dictionaries: String): JsonObject = withContext(Dispatchers.IO) {
        val url = "https://dict.youdao.com/jsonapi".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("dicts", dictionaries)
            .build()
        val request = Request.Builder().url(url).build()
        execute(client.newCall(request)).use { response ->
            check(response.isSuccessful) { "有道词典暂不可用（HTTP ${response.code}）" }
            val source = requireNotNull(response.body).source()
            val buffer = okio.Buffer()
            while (buffer.size <= 1_000_000) {
                if (source.read(buffer, minOf(8192L, 1_000_001 - buffer.size)) < 0) break
            }
            require(buffer.size <= 1_000_000) { "有道词典响应过大" }
            json.parseToJsonElement(buffer.readUtf8()).jsonObject
        }
    }

    suspend fun lookup(word: String): WordEntry = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.dictionaryapi.dev/api/v2/entries/en/${java.net.URLEncoder.encode(word, "UTF-8")}")
            .get()
            .build()
        execute(client.newCall(request)).use { response ->
            check(response.isSuccessful) { if (response.code == 404) "词典中没有找到这个词" else "词典服务暂不可用（HTTP ${response.code}）" }
            val body = response.body?.string().orEmpty()
            require(body.length <= 1_000_000) { "词典响应过大" }
            val root = json.parseToJsonElement(body).jsonArray
            val entries = root.map { it.jsonObject }
            val meanings = entries.flatMap { entry ->
                entry["meanings"]?.jsonArray.orEmpty().mapNotNull { rawMeaning ->
                    val meaning = rawMeaning.jsonObject
                    val definitions = meaning["definitions"]?.jsonArray.orEmpty().mapNotNull { rawDefinition ->
                        val definition = rawDefinition.jsonObject
                        val text = definition["definition"]?.jsonPrimitive?.contentOrNull?.take(1200).orEmpty()
                        if (text.isBlank()) null else Definition(text, definition["example"]?.jsonPrimitive?.contentOrNull?.take(600).orEmpty())
                    }.take(20)
                    if (definitions.isEmpty()) null else Meaning(
                        meaning["partOfSpeech"]?.jsonPrimitive?.contentOrNull?.take(50).orEmpty(), definitions
                    )
                }
            }.take(5)
            require(meanings.isNotEmpty()) { "词典没有返回可显示的释义" }
            val phonetic = entries.asSequence().flatMap { entry ->
                sequenceOf(entry["phonetic"]?.jsonPrimitive?.contentOrNull) +
                    entry["phonetics"]?.jsonArray.orEmpty().asSequence().map { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
            }.firstOrNull { !it.isNullOrBlank() }.orEmpty().take(150)
            val audio = entries.asSequence().flatMap { it["phonetics"]?.jsonArray.orEmpty().asSequence() }
                .mapNotNull { it.jsonObject["audio"]?.jsonPrimitive?.contentOrNull }
                .firstOrNull { it.startsWith("https://api.dictionaryapi.dev/") }.orEmpty()
            val source = entries.firstNotNullOfOrNull { entry ->
                entry["sourceUrls"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
            }.orEmpty().takeIf { it.startsWith("https://") }.orEmpty()
            WordEntry(word, System.currentTimeMillis(), phonetic, meanings, audio, source)
        }
    }

    private suspend fun execute(call: Call): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }
}

internal fun parseYoudaoDefinitions(root: JsonObject, word: String): String {
    fun JsonObject.objects(key: String) = (get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    val chinese = Regex("[\u3400-\u9fff]")
    val definitions = sequenceOf("simple", "ec")
        .flatMap { (root[it] as? JsonObject)?.objects("word").orEmpty() }
        .filter { record ->
            val phrase = when (val value = record["return-phrase"]) {
                is JsonObject -> (value["l"] as? JsonObject)?.get("i") as? JsonPrimitive
                is JsonPrimitive -> value
                else -> null
            }
            LookupInput.normalize(phrase?.contentOrNull.orEmpty()) == word
        }
        .flatMap { it.objects("trs") }
        .flatMap { it.objects("tr") }
        .flatMap { ((it["l"] as? JsonObject)?.get("i") as? JsonArray).orEmpty() }
        .filterIsInstance<JsonPrimitive>()
        .filter { it.isString }
        .map { it.content.trim() }
        .filter { chinese.containsMatchIn(it) }
        .distinct()
        .take(6)
        .joinToString("\n")
    require(definitions.isNotBlank()) { "暂未找到该词的有道中文释义" }
    require(definitions.length <= 16_000) { "有道中文释义响应过长" }
    return definitions
}

internal fun parseYoudaoExamples(root: JsonObject, word: String): List<Example> {
    val input = root["input"]?.jsonPrimitive?.contentOrNull.orEmpty()
    require(LookupInput.normalize(input.removePrefix("lj:")) == word) { "有道例句词条不匹配" }
    val block = if (input.startsWith("lj:")) "blng_sents" else "blng_sents_part"
    val pairs = root[block]?.jsonObject ?: return emptyList()
    val rows = requireNotNull(pairs["sentence-pair"]) { "有道例句数据格式异常" }.jsonArray
    return rows.mapNotNull { item ->
        val fields = item.jsonObject
        val sentence = fields["sentence"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (sentence.isEmpty()) return@mapNotNull null
        Example(
            sentence.take(600),
            fields["sentence-translation"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(600),
            fields["source"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().take(120),
        )
    }.distinctBy { it.sentence.lowercase() }.take(12)
}
