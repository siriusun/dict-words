package com.lexi.android.core.sync

import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.Buffer
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class NutstoreWebDav(private val config: SyncCredentials) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val folderUrl = "https://dav.jianguoyun.com/dav/${Uri.encode(config.folder)}/"

    suspend fun get(filename: String): String? {
        val response = request("GET", filename)
        return response.use {
            if (it.code == 404) return null
            if (it.code != 200) throw webdavError(it.code)
            readBounded(it, MAX_BACKUP_BYTES)
        }
    }

    suspend fun listSnapshots(): List<String> {
        val response = request("PROPFIND", "", DAV_BODY, mapOf("Depth" to "1", "Content-Type" to XML_TYPE))
        val xml = response.use {
            if (it.code != 207) throw webdavError(it.code)
            readBounded(it, MAX_BACKUP_BYTES)
        }
        val parserInput = xml.removePrefix("\uFEFF").replaceFirst(Regex("^\\s*<\\?xml\\s+[^?]*\\?>"), "")
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            setInput(StringReader(parserInput))
        }
        require(parser.nextTag() == XmlPullParser.START_TAG && parser.namespace == DAV_NS && parser.name == "multistatus") {
            "坚果云返回的文件列表无效"
        }
        val folder = URI(folderUrl)
        val folderPath = Uri.decode(folder.rawPath)
        val snapshots = linkedSetOf<String>()
        var responseCount = 0
        var href: String? = null
        var status: String? = null
        var hasResourceType = false
        var isCollection = false
        var foundSuccessfulResourceType = false
        var successfulIsCollection = false
        var hrefText: StringBuilder? = null
        var statusText: StringBuilder? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when {
                    parser.namespace != DAV_NS -> Unit
                    parser.name == "response" -> {
                        responseCount++
                        require(responseCount < MAX_FOLDER_ITEMS) { "同步目录条目过多，文件列表可能不完整" }
                        href = null
                        foundSuccessfulResourceType = false
                        successfulIsCollection = false
                    }
                    parser.name == "href" -> hrefText = StringBuilder()
                    parser.name == "propstat" -> {
                        status = null
                        hasResourceType = false
                        isCollection = false
                    }
                    parser.name == "status" -> statusText = StringBuilder()
                    parser.name == "resourcetype" -> hasResourceType = true
                    parser.name == "collection" -> isCollection = true
                }
                XmlPullParser.TEXT -> {
                    hrefText?.append(parser.text)
                    statusText?.append(parser.text)
                }
                XmlPullParser.END_TAG -> if (parser.namespace == DAV_NS) when (parser.name) {
                    "href" -> { href = hrefText?.toString()?.trim(); hrefText = null }
                    "status" -> { status = statusText?.toString()?.trim(); statusText = null }
                    "propstat" -> if (status?.matches(Regex("HTTP/\\S+ 200(?: .*|)")) == true && hasResourceType) {
                        foundSuccessfulResourceType = true
                        successfulIsCollection = isCollection
                    }
                    "response" -> {
                        val resolved = href?.let { runCatching { folder.resolve(URI(it)) }.getOrNull() }
                        if (resolved != null && resolved.scheme == folder.scheme && resolved.host.equals(folder.host, true) &&
                            resolved.port == folder.port && resolved.rawQuery == null && resolved.rawFragment == null) {
                            val path = Uri.decode(resolved.rawPath)
                            if (path.startsWith(folderPath)) {
                                val filename = path.removePrefix(folderPath)
                                if (SNAPSHOT_NAME.matches(filename)) {
                                    check(foundSuccessfulResourceType) { "坚果云未返回完整的快照信息" }
                                    if (!successfulIsCollection) snapshots += filename
                                }
                            }
                        }
                    }
                }
            }
        }
        return snapshots.sorted()
    }

    suspend fun putSnapshot(filename: String, json: String) {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "快照超过 32 MiB" }
        val response = request("PUT", filename, json, mapOf("If-None-Match" to "*", "Content-Type" to JSON_TYPE))
        response.use { if (it.code !in setOf(200, 201, 204)) throw webdavError(it.code) }
    }

    suspend fun delete(filename: String) {
        val response = request("DELETE", filename)
        response.use { if (it.code != 404 && it.code !in 200..299) throw webdavError(it.code) }
    }

    private suspend fun request(method: String, filename: String, content: String? = null, headers: Map<String, String> = emptyMap()): Response {
        require(filename.isEmpty() || SAFE_FILE.matches(filename)) { "同步文件名无效" }
        val url = folderUrl + filename
        val body = content?.toRequestBody(if (method == "PROPFIND") XML_TYPE.toMediaType() else JSON_TYPE.toMediaType())
        val builder = Request.Builder().url(url).method(method, body)
            .header("Authorization", Credentials.basic(config.account, config.password, Charsets.UTF_8))
            .header("Cache-Control", "no-cache")
        headers.forEach { (name, value) -> builder.header(name, value) }
        return execute(client.newCall(builder.build()))
    }

    private suspend fun execute(call: Call): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: java.io.IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }

    private fun readBounded(response: Response, limit: Long): String {
        if ((response.body?.contentLength() ?: -1) > limit) throw IllegalArgumentException("坚果云响应超过 32 MiB")
        val source = requireNotNull(response.body).source()
        val buffer = Buffer()
        while (buffer.size <= limit) {
            val read = source.read(buffer, minOf(8192L, limit + 1 - buffer.size))
            if (read < 0) break
        }
        require(buffer.size <= limit) { "坚果云响应超过 32 MiB" }
        return buffer.readUtf8()
    }

    private fun webdavError(status: Int) = when (status) {
        401 -> IllegalStateException("坚果云认证失败，请检查账号和应用密码")
        403 -> IllegalStateException("坚果云拒绝访问，请检查应用密码和同步目录读写权限")
        404, 409 -> IllegalStateException("找不到坚果云同步目录，请先创建一级文件夹并检查名称")
        412, 423 -> IllegalStateException("云端快照已变化或正在使用，请重新同步")
        429, 507 -> IllegalStateException("坚果云请求受限或空间不足，请检查账号额度")
        in 300..399 -> IllegalStateException("坚果云返回了意外重定向，已停止同步")
        else -> IllegalStateException("坚果云请求失败（HTTP $status）")
    }

    companion object {
        const val LEGACY_FILE = "lexi-sync.json"
        private const val DAV_NS = "DAV:"
        private const val XML_TYPE = "application/xml; charset=utf-8"
        private const val JSON_TYPE = "application/json; charset=utf-8"
        private const val DAV_BODY = "<propfind xmlns=\"DAV:\"><prop><resourcetype/></prop></propfind>"
        private const val MAX_BACKUP_BYTES = 32L * 1024 * 1024
        private const val MAX_FOLDER_ITEMS = 750
        private val SNAPSHOT_NAME = Regex("lexi-sync-snapshot-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.json")
        private val SAFE_FILE = Regex("(?:lexi-sync\\.json|lexi-sync-snapshot-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.json)")
    }
}
