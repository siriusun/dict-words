package com.lexi.android.core.review

import com.lexi.android.data.BackupCodec
import com.lexi.android.data.CardRow
import com.lexi.android.data.StudyCard

data class ReviewQueue(
    val cards: List<CardRow>,
    val dueLearning: Int,
    val dueReviews: Int,
    val newLeft: Int,
    val newToday: Int,
    val backlog: Boolean,
)

object ReviewQueuePlanner {
    private const val ROUND_SIZE = 20

    fun plan(
        cards: List<CardRow>,
        now: Long,
        newPerDay: Int,
        recallCards: List<CardRow> = emptyList(),
        includeReverse: Boolean = false,
    ): ReviewQueue {
        require(newPerDay in 0..200)
        val progress = cards + recallCards
        val active = if (includeReverse) cards + recallCards + virtualRecalls(cards, recallCards, now) else cards
        val typed = active.map { row -> row to BackupCodec.decodeCard(row.payloadJson) }
        val allByWord = progress.map { it.word to (it to BackupCodec.decodeCard(it.payloadJson)) }.toMap()
        val start = FsrsScheduler.dayStart(now)
        val nextDay = FsrsScheduler.nextDayStart(now)
        fun available(row: CardRow, card: StudyCard): Long {
            if (!includeReverse) return row.dueAt
            if (state(card) in setOf(1, 3)) return row.dueAt
            val sibling = allByWord[row.word]?.first?.takeIf { it.kind != row.kind }
                ?: if (row.kind == "study") recallCards.firstOrNull { it.word == row.word }
                else cards.firstOrNull { it.word == row.word }
            val siblingCard = sibling?.let { BackupCodec.decodeCard(it.payloadJson) }
            return if (siblingCard?.lastReviewedAt?.let { it >= start } == true) maxOf(row.dueAt, nextDay) else row.dueAt
        }
        val dueLearning = typed.filter { (row, card) -> state(card) in setOf(1, 3) && available(row, card) <= now }
            .sortedBy { it.first.dueAt }
        val dueReviews = typed.filter { (row, card) -> state(card) == 2 && available(row, card) <= now }
        val backlog = dueReviews.size > ROUND_SIZE
        val reviews = if (backlog) {
            dueReviews.sortedWith(compareBy({ FsrsScheduler.retrievability(it.second, now) }, { it.first.dueAt }))
        } else dueReviews.sortedBy { it.first.dueAt }
        val usedToday = progress.count { row -> BackupCodec.decodeCard(row.payloadJson).lastReviewedAt >= start }
        val newLeft = (newPerDay - usedToday).coerceAtLeast(0)
        val fresh = typed.filter { (row, card) -> state(card) == 0 && available(row, card) <= now }
            .sortedWith(compareBy({ it.second.addedAt }, { it.first.kind }, { it.second.word }))
        val selected = ArrayList<CardRow>(ROUND_SIZE)
        val words = HashSet<String>()
        for ((row, _) in (dueLearning + reviews + fresh.take(newLeft)).take(ROUND_SIZE)) {
            if (words.add(row.word)) selected += row
        }
        return ReviewQueue(selected, dueLearning.size, dueReviews.size, newLeft, minOf(fresh.size, newLeft), backlog)
    }

    private fun virtualRecalls(cards: List<CardRow>, recalls: List<CardRow>, now: Long): List<CardRow> {
        val existing = recalls.mapTo(hashSetOf()) { it.word }
        return cards.filter { it.word !in existing && state(BackupCodec.decodeCard(it.payloadJson)) == 2 }
            .map { forward ->
                val card = BackupCodec.newCard(forward.word, forward.addedAt)
                CardRow(forward.word, "recall", forward.addedAt, forward.addedAt, forward.addedAt, BackupCodec.encodeCard(card))
            }
    }

    private fun state(card: StudyCard) = card.fsrs?.get("state")?.toString()?.toIntOrNull() ?: 0
}
