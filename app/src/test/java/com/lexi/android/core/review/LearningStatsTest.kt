package com.lexi.android.core.review

import com.lexi.android.data.BackupCodec
import com.lexi.android.data.ReviewLog
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class LearningStatsTest {
    @Test fun countsDistinctWordsAcrossCardDirectionsAndUsesTheLearningDayBoundary() {
        val now = Instant.parse("2026-12-11T06:00:00Z").toEpochMilli()
        val zone = ZoneId.of("UTC")
        val start = FsrsScheduler.dayStart(now, zone)
        val fresh = BackupCodec.newCard("mint", start - 1000)
        val forward = BackupCodec.newCard("cove", start - 86_400_000).copy(
            reviews = 2,
            lastReviewedAt = start + 100,
            lastGrade = "good",
            fsrs = buildJsonObject { put("state", 2)
                put("scheduled_days", 21) },
            log = listOf(ReviewLog(start - 1, 3, 0), ReviewLog(start + 100, 3, 2)),
        )
        val reverse = forward.copy(lastReviewedAt = start + 200, lastGrade = "again",
            log = listOf(ReviewLog(start + 200, 1, 2), ReviewLog(now + 1, 3, 2)))
        val legacy = BackupCodec.newCard("fern", start - 86_400_000).copy(
            reviews = 1, lastReviewedAt = start, lastGrade = "hard", log = null,
        )

        val stats = learningStats(listOf(fresh, forward, legacy), listOf(reverse), now, zone)

        assertEquals(listOf(0, 0, 0, 0, 0, 1, 2), stats.week.map { it.words })
        assertEquals(3, stats.saved)
        assertEquals(2, stats.learned)
        assertEquals(1, stats.stable)
        assertEquals(1, stats.difficult)
        assertEquals(1, stats.retentionPassed)
        assertEquals(2, stats.retentionTotal)
    }
}
