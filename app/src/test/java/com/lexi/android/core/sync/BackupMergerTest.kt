package com.lexi.android.core.sync

import com.lexi.android.core.review.FsrsScheduler
import com.lexi.android.core.review.ReviewRating
import com.lexi.android.data.BackupCodec
import com.lexi.android.data.HistoryEvent
import com.lexi.android.data.LexiBackup
import com.lexi.android.data.Meaning
import com.lexi.android.data.Definition
import com.lexi.android.data.WordEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupMergerTest {
    private val now = 1_794_441_600_000L
    private val word = WordEntry("vector", now, "", listOf(Meaning("noun", listOf(Definition("A quantity.")))))

    @Test fun replaysCompleteDivergentReviewLogs() {
        val initial = BackupCodec.newCard("vector", now)
        val local = FsrsScheduler.schedule(initial, ReviewRating.Good, now)
        val remote = FsrsScheduler.schedule(initial, ReviewRating.Easy, now + 86_400_000)
        val result = BackupMerger.merge(
            LexiBackup(3, listOf(word), emptyList(), listOf(local)),
            LexiBackup(3, listOf(word), emptyList(), listOf(remote)),
            0.9,
        )
        val merged = result.backup.book.single()
        assertEquals(2, merged.reviews)
        assertEquals(listOf(3, 4), merged.log?.map { it.rating })
        assertEquals(1, result.summary.progressReplayed)
        assertEquals(FsrsScheduler.schedule(FsrsScheduler.schedule(initial, ReviewRating.Good, now), ReviewRating.Easy,
            now + 86_400_000), merged)
    }

    @Test fun rejectsConflictingHistoryIdsBeforeProducingAMerge() {
        val local = HistoryEvent("12345678-1234-1234", "vector", now)
        val remote = local.copy(word = "other")
        assertThrows(IllegalArgumentException::class.java) {
            BackupMerger.merge(LexiBackup(3, listOf(word), listOf(local), emptyList()),
                LexiBackup(3, listOf(word), listOf(remote), emptyList()), 0.9)
        }
    }
}
