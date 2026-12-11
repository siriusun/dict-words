package com.lexi.android.data

import androidx.room.Entity

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToInt
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray

@Serializable
data class LexiBackup(
    val schemaVersion: Int,
    val words: List<WordEntry>,
    val history: List<HistoryEvent>,
    val book: List<StudyCard>,
    val recall: List<StudyCard> = emptyList(),
    val exportedAt: String? = null,
    val settings: kotlinx.serialization.json.JsonObject? = null,
    val siteRules: List<kotlinx.serialization.json.JsonObject>? = null,
    val deletions: List<SyncDeletion> = emptyList(),
)

@Serializable
@Entity(tableName = "sync_deletions", primaryKeys = ["kind", "target"])
data class SyncDeletion(val kind: String, val target: String, val at: Long, val deleted: Boolean)

@Serializable
data class WordEntry(
    val word: String,
    val fetchedAt: Long,
    val phonetic: String,
    val meanings: List<Meaning>,
    val audio: String = "",
    val sourceUrl: String = "",
    val license: License = License(),
    val translation: String? = null,
    val translatedAt: Long? = null,
    val translationSource: String? = null,
    val translationProvider: String? = null,
    val youdaoTranslation: String? = null,
    val youdaoTranslatedAt: Long? = null,
    val phoneticSource: String? = null,
    val wordForms: kotlinx.serialization.json.JsonObject? = null,
    val examples: List<Example>? = null,
    val examplesFetchedAt: Long? = null,
)

@Serializable data class Meaning(val partOfSpeech: String, val definitions: List<Definition>)
@Serializable data class Definition(val definition: String, val example: String = "")
@Serializable data class License(val name: String = "", val url: String = "")
@Serializable data class Example(val sentence: String, val translation: String = "", val source: String = "")

@Serializable
data class HistoryEvent(
    val id: String,
    val word: String,
    val at: Long,
    val context: String = "",
    val title: String = "",
    val sourceUrl: String = "",
)

@Serializable
data class StudyCard(
    val word: String,
    val addedAt: Long,
    val updatedAt: Long,
    val dueAt: Long,
    val stage: Int,
    val reviews: Int,
    val lastReviewedAt: Long,
    val lastGrade: String,
    val fsrs: kotlinx.serialization.json.JsonObject? = null,
    val log: List<ReviewLog>? = null,
)

@Serializable data class ReviewLog(val at: Long, val rating: Int, val state: Int)

data class ImportPreview(val backup: LexiBackup, val summary: String)

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val wordPattern = Regex("[a-z]+(?:[-'][a-z]+)*")
    private val eventIdPattern = Regex("[a-zA-Z0-9-]{10,80}")

    private const val MAX_BYTES = 32 * 1024 * 1024

    fun readBounded(input: java.io.InputStream): ByteArray =
        input.readNBytes(MAX_BYTES + 1).also { require(it.size <= MAX_BYTES) { "备份超过 32 MiB" } }

    fun parse(content: String): ImportPreview {
        require(content.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { "备份超过 32 MiB" }
        val root = json.parseToJsonElement(content).jsonObject
        var backup = json.decodeFromString<LexiBackup>(content)
        require(backup.schemaVersion in 1..3) { "不支持 schemaVersion ${backup.schemaVersion}" }
        require(backup.schemaVersion != 3 || root["recall"] is kotlinx.serialization.json.JsonArray) { "v3 备份缺少 recall 数组" }
        backup.settings?.let { settings ->
            settings["newPerDay"]?.let { value -> require(value.jsonPrimitive.intOrNull?.let { it in 0..200 } == true) { "备份每日新词设置无效" } }
            settings["retention"]?.let { value -> require(value.jsonPrimitive.doubleOrNull in setOf(0.85, 0.88, 0.9, 0.92, 0.95)) { "备份目标记得率无效" } }
            settings["reverse"]?.let { value -> require(value.jsonPrimitive.booleanOrNull != null) { "备份反向卡设置无效" } }
        }
        require(backup.siteRules == null || backup.siteRules.size <= 10_000) { "网页规则数量超过上限" }
        if (backup.schemaVersion == 1) {
            backup = backup.copy(book = backup.book.map { if (it.fsrs == null) it.copy(fsrs = legacyFsrs(it)) else it })
        }
        require(backup.words.size <= 10_000 && backup.history.size <= 30_000 &&
            backup.book.size <= 10_000 && backup.recall.size <= 10_000) { "记录数量超过导入上限" }
        require(backup.words.map { it.word }.distinct().size == backup.words.size) { "词条重复" }
        require(backup.history.map { it.id }.distinct().size == backup.history.size) { "历史事件 ID 重复" }
        require(backup.deletions.map { it.kind to it.target }.toSet().size == backup.deletions.size &&
            backup.deletions.all {
                timestamp(it.at) && when (it.kind) {
                    "history" -> eventIdPattern.matches(it.target)
                    "favorite" -> validWord(it.target)
                    else -> false
                }
            }) { "同步删除记录无效" }
        require(backup.book.map { it.word }.distinct().size == backup.book.size &&
            backup.recall.map { it.word }.distinct().size == backup.recall.size) { "复习卡重复" }
        val knownWords = backup.words.map { it.word }.toSet()
        backup.words.forEach { entry ->
            require(validWord(entry.word) && timestamp(entry.fetchedAt) && entry.phonetic.length <= 150)
            require(entry.meanings.isNotEmpty() && entry.meanings.size <= 5)
            entry.meanings.forEach { meaning ->
                require(meaning.partOfSpeech.length <= 50 && meaning.definitions.isNotEmpty() && meaning.definitions.size <= 20)
                meaning.definitions.forEach { require(it.definition.isNotBlank() && it.definition.length <= 1200 && it.example.length <= 600) }
            }
            require(entry.audio.isEmpty() || (safeHttps(entry.audio) &&
                (java.net.URI(entry.audio).host == "api.dictionaryapi.dev" || java.net.URI(entry.audio).host.endsWith(".gstatic.com") ||
                    java.net.URI(entry.audio).host == "gstatic.com"))) { "音频 URL 无效" }
            require(entry.sourceUrl.isEmpty() || safeHttps(entry.sourceUrl)) { "词典来源 URL 无效" }
            require(entry.license.name.length <= 120 && (entry.license.url.isEmpty() || safeHttps(entry.license.url))) { "词典许可信息无效" }
            if (entry.translation != null) require(entry.translation.length <= 16_000 && entry.translatedAt?.let(::timestamp) == true)
            if (entry.translationSource != null) require(!entry.translation.isNullOrBlank() && entry.translationSource.length <= 8_000)
            if (entry.translationProvider != null) require(entry.translationProvider in setOf("mymemory", "google", "youdao") && !entry.translation.isNullOrBlank())
            if (entry.youdaoTranslation != null || entry.youdaoTranslatedAt != null) require(
                !entry.youdaoTranslation.isNullOrBlank() && entry.youdaoTranslation.length <= 16_000 && entry.youdaoTranslatedAt?.let(::timestamp) == true
            )
            if (entry.phoneticSource != null) require(entry.phoneticSource in setOf("youdao", "datamuse") && entry.phonetic.isNotBlank())
            entry.wordForms?.let { forms ->
                val base = forms["base"]?.jsonPrimitive?.contentOrNull
                val values = forms["forms"] as? kotlinx.serialization.json.JsonArray
                require(base != null && validWord(base) && values != null && values.size <= 20) { "词形信息无效" }
                values.forEach { item ->
                    val form = item.jsonObject
                    val name = form["name"]?.jsonPrimitive?.contentOrNull
                    val value = form["value"]?.jsonPrimitive?.contentOrNull
                    require(!name.isNullOrBlank() && name.length <= 30 && !value.isNullOrBlank() && value.length <= 200) { "词形信息无效" }
                }
            }
            if (entry.examples != null || entry.examplesFetchedAt != null) require(
                entry.examples != null && entry.examples.size <= 12 && entry.examplesFetchedAt?.let(::timestamp) == true &&
                    entry.examples.all { it.sentence.isNotBlank() && it.sentence.length <= 600 && it.translation.length <= 600 && it.source.length <= 120 }
            )
        }
        backup.history.forEach {
            require(validWord(it.word) && it.word in knownWords && timestamp(it.at) && eventIdPattern.matches(it.id)) { "查询历史字段无效" }
            require(it.context.length <= 300 && it.title.length <= 120 && (it.sourceUrl.isEmpty() || safeHttps(it.sourceUrl)))
        }
        (backup.book + backup.recall).forEach {
            require(validWord(it.word) && it.word in knownWords && timestamp(it.addedAt) && timestamp(it.updatedAt) &&
                timestamp(it.dueAt) && it.stage in 0..6 && it.reviews >= 0 &&
                (it.lastReviewedAt == 0L || timestamp(it.lastReviewedAt)) && it.lastGrade in setOf("", "again", "hard", "good", "easy"))
            require(it.log == null || (backup.schemaVersion == 3 && it.log.isNotEmpty() && it.log.size <= it.reviews &&
                it.log.all { log -> timestamp(log.at) && log.rating in 1..4 && log.state in 0..3 } &&
                it.log.zipWithNext().all { (previous, next) -> previous.at <= next.at } &&
                it.log.last().at == it.lastReviewedAt && it.log.last().rating == when (it.lastGrade) {
                    "again" -> 1
                    "hard" -> 2
                    "good" -> 3
                    "easy" -> 4
                    else -> -1
                })) { "复习日志无效" }
            val fsrs = it.fsrs
            require(backup.schemaVersion < 2 || fsrs != null) { "复习卡缺少 FSRS 状态" }
            if (fsrs != null) {
                fun number(name: String) = fsrs[name]?.jsonPrimitive?.content?.toDoubleOrNull()
                fun integer(name: String) = number(name)?.takeIf { it % 1.0 == 0.0 }?.toLong()
                val state = integer("state")
                val due = integer("due")
                val reps = integer("reps")
                val lastReview = integer("last_review")
                require(due == it.dueAt && reps == it.reviews.toLong() && state?.let { value -> value in 0L..3L } == true &&
                    number("stability")?.let { value -> value.isFinite() && value in 0.0..36500.0 } == true &&
                    number("difficulty")?.let { value -> value.isFinite() && value in 0.0..10.0 } == true &&
                    number("elapsed_days")?.let { value -> value.isFinite() && value in 0.0..100_000_000.0 } == true &&
                    integer("scheduled_days")?.let { value -> value in 0L..36500L } == true &&
                    integer("learning_steps")?.let { value -> value in 0L..2L } == true &&
                    integer("lapses")?.let { value -> value in 0L..it.reviews.toLong() } == true) { "FSRS 状态无效" }
                if (state == 0L) require(it.reviews == 0 && it.lastReviewedAt == 0L && it.lastGrade.isEmpty() && lastReview == null &&
                    number("stability") == 0.0 && number("difficulty") == 0.0 && integer("lapses") == 0L &&
                    integer("learning_steps") == 0L && integer("scheduled_days") == 0L)
                else require(it.reviews > 0 && number("stability")!! >= S_MIN && number("difficulty")!! >= 1.0 &&
                    lastReview == it.lastReviewedAt && timestamp(it.lastReviewedAt) && it.lastReviewedAt <= it.dueAt && it.lastGrade.isNotEmpty())
            }
        }
        val siteRuleCount = backup.siteRules?.size ?: 0
        val rules = if (siteRuleCount == 0) "" else " · $siteRuleCount 条仅油猴网页规则"
        val deletions = if (backup.deletions.isEmpty()) "" else "\n将合并 ${backup.deletions.size} 条删除或撤销记录，可能移除本机的旧记录。"
        return ImportPreview(backup, "${backup.words.size} 个词条 · ${backup.history.size} 条历史 · ${backup.book.size + backup.recall.size} 张复习卡$rules$deletions")
    }

    fun encode(backup: LexiBackup): String = json.encodeToString(backup)
    fun encodeWord(value: WordEntry) = json.encodeToString(value)
    fun encodeHistory(value: HistoryEvent) = json.encodeToString(value)
    fun encodeCard(value: StudyCard) = json.encodeToString(value)
    fun decodeWord(value: String) = json.decodeFromString<WordEntry>(value)
    fun decodeHistory(value: String) = json.decodeFromString<HistoryEvent>(value)
    fun decodeCard(value: String) = json.decodeFromString<StudyCard>(value)
    fun newCard(word: String, now: Long): StudyCard = StudyCard(
        word, now, now, now, 0, 0, 0, "",
        fsrs = buildJsonObject {
            put("due", JsonPrimitive(now))
            put("stability", JsonPrimitive(0.0))
            put("difficulty", JsonPrimitive(0.0))
            put("elapsed_days", JsonPrimitive(0.0))
            put("scheduled_days", JsonPrimitive(0))
            put("learning_steps", JsonPrimitive(0))
            put("reps", JsonPrimitive(0))
            put("lapses", JsonPrimitive(0))
            put("state", JsonPrimitive(0))
        },
    )
    private fun legacyFsrs(card: StudyCard) = buildJsonObject {
        val oldInterval = if (card.lastReviewedAt > 0) (card.dueAt - card.lastReviewedAt).toDouble() / 86_400_000.0
            else listOf(1, 1, 3, 7, 14, 30, 60)[card.stage].toDouble()
        val stability = if (card.reviews == 0) 0.0 else oldInterval.coerceIn(0.1, 36500.0)
        put("due", JsonPrimitive(card.dueAt))
        put("stability", JsonPrimitive(stability))
        put("difficulty", JsonPrimitive(if (card.reviews == 0) 0.0 else 5.0))
        put("elapsed_days", JsonPrimitive(0.0))
        put("scheduled_days", JsonPrimitive(if (card.reviews == 0) 0 else oldInterval.roundToInt().coerceIn(0, 36500)))
        put("learning_steps", JsonPrimitive(0))
        put("reps", JsonPrimitive(card.reviews))
        put("lapses", JsonPrimitive(0))
        put("state", JsonPrimitive(if (card.reviews == 0) 0 else if (card.lastGrade == "again") 3 else 2))
        if (card.reviews > 0) put("last_review", JsonPrimitive(card.lastReviewedAt.takeIf { it > 0 } ?: card.addedAt))
    }
    private fun validWord(value: String) = value == value.trim().lowercase() && wordPattern.matches(value)
    private fun timestamp(value: Long) = value in 1..8_640_000_000_000_000
    private const val S_MIN = 0.001
    private fun safeHttps(value: String) = runCatching {
        val uri = java.net.URI(value)
        uri.scheme == "https" && uri.host != null && uri.userInfo == null
    }.getOrDefault(false)
}
