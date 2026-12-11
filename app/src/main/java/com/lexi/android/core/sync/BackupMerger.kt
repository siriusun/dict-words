package com.lexi.android.core.sync

import com.lexi.android.core.review.FsrsScheduler
import com.lexi.android.core.review.ReviewRating
import com.lexi.android.data.BackupCodec
import com.lexi.android.data.LexiBackup
import com.lexi.android.data.StudyCard
import com.lexi.android.data.SyncDeletion
import com.lexi.android.data.WordEntry

data class MergeSummary(
    var wordsAdded: Int = 0,
    var historyAdded: Int = 0,
    var progressAdded: Int = 0,
    var progressReplayed: Int = 0,
    var progressIncomplete: Int = 0,
    var progressUnchanged: Int = 0,
    var progressKeptNewer: Int = 0,
)

data class MergeResult(val backup: LexiBackup, val summary: MergeSummary)

object BackupMerger {
    fun merge(current: LexiBackup, incoming: LexiBackup, retention: Double): MergeResult {
        require(retention in setOf(0.85, 0.88, 0.9, 0.92, 0.95)) { "目标记得率无效" }
        val summary = MergeSummary()
        val deletions = (current.deletions + incoming.deletions)
            .sortedWith(compareBy<SyncDeletion> { it.at }.thenBy { it.deleted })
            .associateBy { it.kind to it.target }
        fun keepsCard(card: StudyCard): Boolean {
            val mark = deletions["favorite" to card.word]
            return mark == null || !mark.deleted || card.addedAt > mark.at
        }
        val words = current.words.associateByTo(linkedMapOf()) { it.word }
        incoming.words.forEach { item ->
            val old = words[item.word]
            if (old == null) summary.wordsAdded++
            words[item.word] = mergeWordEntries(old, item)
        }

        val history = current.history.filter { deletions["history" to it.id]?.deleted != true }
            .associateByTo(linkedMapOf()) { it.id }
        incoming.history.forEach { event ->
            if (deletions["history" to event.id]?.deleted == true) return@forEach
            val old = history[event.id]
            require(old == null || (old.word == event.word && old.at == event.at)) { "历史 ID 冲突，未导入数据" }
            if (old == null) {
                history[event.id] = event
                summary.historyAdded++
            }
        }

        fun mergeCards(local: List<StudyCard>, remote: List<StudyCard>): List<StudyCard> {
            val cards = local.associateByTo(linkedMapOf()) { it.word }
            remote.forEach { incomingCard ->
                val result = mergeCard(cards[incomingCard.word], incomingCard, retention)
                cards[incomingCard.word] = result.first
                when (result.second) {
                    "added" -> summary.progressAdded++
                    "replayed" -> summary.progressReplayed++
                    "incomplete" -> summary.progressIncomplete++
                    "incompleteNewer" -> { summary.progressIncomplete++; summary.progressKeptNewer++ }
                    "newer" -> summary.progressKeptNewer++
                    else -> summary.progressUnchanged++
                }
            }
            return cards.values.toList()
        }

        val currentBook = current.book.filter(::keepsCard)
        val incomingBook = incoming.book.filter(::keepsCard)
        val currentFavorites = currentBook.mapTo(hashSetOf()) { it.word }
        val incomingFavorites = incomingBook.mapTo(hashSetOf()) { it.word }
        return MergeResult(
            LexiBackup(
                schemaVersion = 3,
                words = words.values.toList(),
                history = history.values.sortedWith(compareByDescending<com.lexi.android.data.HistoryEvent> { it.at }.thenBy { it.id }),
                book = mergeCards(currentBook, incomingBook),
                recall = mergeCards(
                    current.recall.filter { it.word in currentFavorites && keepsCard(it) },
                    incoming.recall.filter { it.word in incomingFavorites && keepsCard(it) },
                ),
                deletions = deletions.values.toList(),
            ),
            summary,
        )
    }

    fun mergeWord(current: WordEntry, incoming: WordEntry): WordEntry = mergeWordEntries(current, incoming)

    private fun mergeWordEntries(current: WordEntry?, incoming: WordEntry): WordEntry {
        if (current == null) return incoming
        val newer = if (incoming.fetchedAt > current.fetchedAt) incoming else current
        val translation = listOf(current, incoming)
            .filter { !it.translation.isNullOrBlank() && translationMatches(it, newer) }
            .maxByOrNull { it.translatedAt ?: 0L }
        val youdao = listOf(current, incoming).filter { !it.youdaoTranslation.isNullOrBlank() }
            .maxByOrNull { it.youdaoTranslatedAt ?: 0L }
        val examples = listOf(current, incoming).filter { it.examples != null }
            .maxByOrNull { it.examplesFetchedAt ?: 0L }
        val phonetic = listOf(newer, current, incoming).firstOrNull { it.phonetic.isNotBlank() }
        return newer.copy(
            phonetic = phonetic?.phonetic ?: newer.phonetic,
            phoneticSource = phonetic?.phoneticSource,
            wordForms = newer.wordForms ?: current.wordForms ?: incoming.wordForms,
            examples = examples?.examples,
            examplesFetchedAt = examples?.examplesFetchedAt,
            translation = translation?.translation,
            translatedAt = translation?.translatedAt,
            translationSource = translation?.translationSource,
            translationProvider = translation?.translationProvider,
            youdaoTranslation = youdao?.youdaoTranslation,
            youdaoTranslatedAt = youdao?.youdaoTranslatedAt,
        )
    }

    private fun translationMatches(candidate: WordEntry, target: WordEntry): Boolean {
        val expected = candidate.translationSource
        if (expected != null) return expected == translationSource(target)
        return candidate.meanings.firstOrNull()?.definitions?.firstOrNull()?.definition ==
            target.meanings.firstOrNull()?.definitions?.firstOrNull()?.definition
    }

    private fun translationSource(entry: WordEntry) = entry.meanings.flatMap { meaning ->
        meaning.definitions.map { definition ->
            "${if (meaning.partOfSpeech.isNotBlank()) "${meaning.partOfSpeech}: " else ""}${definition.definition}"
        }
    }.take(6).mapIndexed { index, value -> "${index + 1}. $value" }.joinToString("\n")

    private fun mergeCard(current: StudyCard?, incoming: StudyCard, retention: Double): Pair<StudyCard, String> {
        if (current == null) return incoming to "added"
        val newer = if (incoming.updatedAt > current.updatedAt) incoming else current
        val other = if (newer === incoming) current else incoming
        val known = newer.log.orEmpty().mapTo(hashSetOf()) { "${it.at}:${it.rating}" }
        val extra = other.log.orEmpty().filter { "${it.at}:${it.rating}" !in known }
        if (newer.log.orEmpty().size != newer.reviews || other.log.orEmpty().size != other.reviews)
            return newer to if (newer === incoming) "incompleteNewer" else "incomplete"
        if (extra.isEmpty()) return newer to if (newer === incoming) "newer" else "unchanged"
        val log = (newer.log.orEmpty() + extra).distinctBy { it.at to it.rating }
            .sortedWith(compareBy({ it.at }, { it.rating }))
        if (log.firstOrNull()?.state != 0) return newer to if (newer === incoming) "incompleteNewer" else "incomplete"
        var replayed = BackupCodec.newCard(newer.word, minOf(current.addedAt, incoming.addedAt))
        for (event in log) replayed = FsrsScheduler.schedule(replayed, ReviewRating.entries[event.rating - 1], event.at, retention)
        return replayed to "replayed"
    }
}
