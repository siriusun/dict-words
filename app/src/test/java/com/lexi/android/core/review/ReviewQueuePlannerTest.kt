package com.lexi.android.core.review

import com.lexi.android.data.BackupCodec
import com.lexi.android.data.CardRow
import com.lexi.android.data.StudyCard
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class ReviewQueuePlannerTest {
    @Test fun prioritizesLearningAndAppliesDailyNewLimit() {
        val oldZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val now = 1_794_441_600_000L
            val learning = FsrsScheduler.schedule(BackupCodec.newCard("first", now), ReviewRating.Again, now)
            val second = BackupCodec.newCard("second", now + 1)
            val third = BackupCodec.newCard("third", now + 2)
            val queue = ReviewQueuePlanner.plan(listOf(row("study", learning), row("study", second), row("study", third)),
                now + 120_000, 2)
            assertEquals(listOf("first", "second"), queue.cards.map { it.word })
            assertEquals(1, queue.newLeft)
            val waiting = ReviewQueuePlanner.plan(listOf(row("study", learning)), now, 2)
            assertEquals(emptyList<CardRow>(), waiting.cards)
            assertEquals(learning.dueAt, waiting.nextAvailableAt)
        } finally {
            TimeZone.setDefault(oldZone)
        }
    }

    @Test fun reverseCardWaitsUntilTheFollowingLearningDay() {
        val oldZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val now = 1_794_441_600_000L
            val first = FsrsScheduler.schedule(BackupCodec.newCard("vector", now), ReviewRating.Easy, now)
            val graduated = FsrsScheduler.schedule(first, ReviewRating.Good, first.dueAt)
            val row = row("study", graduated)
            val due = ReviewQueuePlanner.plan(listOf(row), graduated.lastReviewedAt, 20, includeReverse = true)
            assertEquals(emptyList<String>(), due.cards.map { it.kind })
            val nextDay = FsrsScheduler.nextDayStart(graduated.lastReviewedAt)
            val tomorrow = ReviewQueuePlanner.plan(listOf(row), nextDay, 20, includeReverse = true)
            assertEquals(listOf("recall"), tomorrow.cards.map { it.kind })
            assertEquals(emptyList<String>(), ReviewQueuePlanner.plan(listOf(row), nextDay, 20).cards.map { it.kind })
        } finally {
            TimeZone.setDefault(oldZone)
        }
    }

    @Test fun reviewingAnExistingCardDoesNotUseANewSlot() {
        val oldZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val now = 1_794_441_600_000L
            val oldReview = FsrsScheduler.schedule(BackupCodec.newCard("used", now - 2 * 86_400_000L), ReviewRating.Easy, now - 2 * 86_400_000L)
            val reviewedToday = FsrsScheduler.schedule(oldReview, ReviewRating.Good, now)
            val fresh = BackupCodec.newCard("fresh", now + 1)
            val queue = ReviewQueuePlanner.plan(listOf(row("study", reviewedToday), row("study", fresh)), now + 60_000, 1)
            assertEquals(1, queue.newLeft)
            assertEquals(listOf("fresh"), queue.cards.map { it.word })
        } finally {
            TimeZone.setDefault(oldZone)
        }
    }

    private fun row(kind: String, card: StudyCard) =
        CardRow(card.word, kind, card.addedAt, card.updatedAt, card.dueAt, BackupCodec.encodeCard(card))
}
