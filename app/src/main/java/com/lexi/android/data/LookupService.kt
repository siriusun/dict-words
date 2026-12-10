package com.lexi.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class LookupService {
    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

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
