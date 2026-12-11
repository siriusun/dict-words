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
    val nextAvailableAt: Long? = null,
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
        val forward = cards.map { it to BackupCodec.decodeCard(it.payloadJson) }
        val reverse = recallCards.map { it to BackupCodec.decodeCard(it.payloadJson) }
        val progress = forward + reverse
        val forwardByWord = forward.associate { it.first.word to it.second }
        val reverseByWord = reverse.associate { it.first.word to it.second }
        val typed = if (includeReverse) progress + forward.mapNotNull { (row, card) ->
            if (row.word in reverseByWord || state(card) != 2) return@mapNotNull null
            val recall = BackupCodec.newCard(row.word, row.addedAt)
            row.copy(kind = "recall", updatedAt = row.addedAt, dueAt = row.addedAt,
                payloadJson = BackupCodec.encodeCard(recall)) to recall
        } else forward
        val start = FsrsScheduler.dayStart(now)
        val nextDay = FsrsScheduler.nextDayStart(now)
        fun available(row: CardRow, card: StudyCard): Long {
            if (!includeReverse) return row.dueAt
            if (state(card) in setOf(1, 3)) return row.dueAt
            val siblingCard = if (row.kind == "study") reverseByWord[row.word] else forwardByWord[row.word]
            return if (siblingCard?.lastReviewedAt?.let { it >= start } == true) maxOf(row.dueAt, nextDay) else row.dueAt
        }
        val dueLearning = typed.filter { (row, card) -> state(card) in setOf(1, 3) && available(row, card) <= now }
            .sortedBy { it.first.dueAt }
        val dueReviews = typed.filter { (row, card) -> state(card) == 2 && available(row, card) <= now }
        val backlog = dueReviews.size > ROUND_SIZE
        val reviews = if (backlog) {
            dueReviews.sortedWith(compareBy({ FsrsScheduler.retrievability(it.second, now) }, { it.first.dueAt }))
        } else dueReviews.sortedBy { it.first.dueAt }
        val usedToday = progress.count { (_, card) ->
            card.log?.firstOrNull()?.let { it.state == 0 && it.at in start..now } == true
        }
        val newLeft = (newPerDay - usedToday).coerceAtLeast(0)
        val fresh = typed.filter { (row, card) -> state(card) == 0 && available(row, card) <= now }
            .sortedWith(compareBy({ it.second.addedAt }, { it.first.kind }, { it.second.word }))
        val selected = ArrayList<CardRow>(ROUND_SIZE)
        val words = HashSet<String>()
        for ((row, _) in dueLearning + reviews + fresh.take(newLeft)) {
            if (words.add(row.word)) selected += row
            if (selected.size == ROUND_SIZE) break
        }
        val nextAvailableAt = typed.mapNotNull { (row, card) ->
            val due = available(row, card)
            val eligibleAt = if (state(card) == 0 && newLeft == 0) {
                if (newPerDay == 0) return@mapNotNull null
                maxOf(due, nextDay)
            } else due
            eligibleAt.takeIf { it > now }
        }.minOrNull()
        return ReviewQueue(selected, dueLearning.size, dueReviews.size, newLeft, minOf(fresh.size, newLeft), backlog, nextAvailableAt)
    }

    private fun state(card: StudyCard) = card.fsrs?.get("state")?.toString()?.toIntOrNull() ?: 0
}
