package com.lexi.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class TranslationResult(val text: String, val provider: String)

class TranslationService {
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun translate(text: String): TranslationResult = withContext(Dispatchers.IO) {
        require(text.isNotBlank() && text.length <= 5000) { "翻译文本长度无效" }
        try {
            google(text)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            myMemory(text)
        }
    }

    suspend fun translateDefinitions(source: String): TranslationResult = withContext(Dispatchers.IO) {
        require(source.isNotBlank() && source.length <= 8_000) { "英文释义长度无效" }
        val sections = if (source.length <= 5000) listOf(source) else source.lines().filter { it.isNotBlank() }
        val translated = try {
            TranslationResult(sections.joinTranslated { google(it).text }, "google")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // MyMemory limits each request to 500 UTF-8 bytes.
            val chunks = Regex("""(?s).{1,115}(?:\s|$)|.{1,115}""").findAll(source).map { it.value }.toList()
            TranslationResult(chunks.filter { it.isNotBlank() }.joinTranslated { myMemory(it).text }, "mymemory")
        }
        require(translated.text.length <= 16_000) { "中文响应过长" }
        translated
    }

    private suspend fun List<String>.joinTranslated(translate: suspend (String) -> String): String =
        map { translate(it) }.joinToString("\n")

    private suspend fun google(text: String): TranslationResult {
        val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
            .addQueryParameter("client", "gtx")
            .addQueryParameter("sl", "en")
            .addQueryParameter("tl", "zh-CN")
            .addQueryParameter("dt", "t")
            .addQueryParameter("q", text)
            .build()
        val response = execute(Request.Builder().url(url).get().build())
        return response.use {
            check(it.isSuccessful) { "Google 翻译服务暂不可用（HTTP ${it.code}）" }
            val body = readBody(it)
            val segments = json.parseToJsonElement(body).jsonArray.first().jsonArray
            val translated = segments.mapNotNull { segment -> segment.jsonArray.firstOrNull()?.jsonPrimitive?.contentOrNull }
                .joinToString("").trim()
            require(translated.isNotBlank()) { "Google 翻译没有返回可显示内容" }
            TranslationResult(translated, "google")
        }
    }

    private suspend fun myMemory(text: String): TranslationResult {
        val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
            .addQueryParameter("q", text)
            .addQueryParameter("langpair", "en|zh-CN")
            .build()
        val response = execute(Request.Builder().url(url).get().build())
        return response.use {
            check(it.isSuccessful) { "MyMemory 翻译服务暂不可用（HTTP ${it.code}）" }
            val root = json.parseToJsonElement(readBody(it)).jsonObject
            check(root["responseStatus"]?.jsonPrimitive?.contentOrNull == "200") { "MyMemory 翻译服务暂不可用" }
            val translated = root["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.contentOrNull
                .orEmpty().trim()
            require(translated.isNotBlank() && translated.length <= 16_000) { "MyMemory 没有返回可显示内容" }
            TranslationResult(android.text.Html.fromHtml(translated, android.text.Html.FROM_HTML_MODE_LEGACY).toString(), "mymemory")
        }
    }

    private fun readBody(response: Response): String {
        require((response.body?.contentLength() ?: -1) <= MAX_RESPONSE_BYTES) { "翻译响应过大" }
        val source = requireNotNull(response.body).source()
        val buffer = okio.Buffer()
        while (buffer.size <= MAX_RESPONSE_BYTES) {
            val read = source.read(buffer, minOf(8192L, MAX_RESPONSE_BYTES + 1 - buffer.size))
            if (read < 0) break
        }
        require(buffer.size <= MAX_RESPONSE_BYTES) { "翻译响应过大" }
        return buffer.readUtf8()
    }

    private suspend fun execute(request: Request): Response = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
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

    private companion object { const val MAX_RESPONSE_BYTES = 1_000_000L }
}
