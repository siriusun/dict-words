package com.lexi.android.core.review

import com.lexi.android.data.BackupCodec
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class FsrsSchedulerTest {
    @Test fun newCardGradesMatchTheUserscriptGoldenVector() {
        val oldZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val now = 1_794_441_600_000L
            val card = BackupCodec.newCard("vector", now)
            val outcomes = listOf(
                FsrsScheduler.schedule(card, ReviewRating.Again, now),
                FsrsScheduler.schedule(card, ReviewRating.Hard, now),
                FsrsScheduler.schedule(card, ReviewRating.Good, now),
                FsrsScheduler.schedule(card, ReviewRating.Easy, now),
            )
            assertEquals(listOf(60_000L, 360_000L, 600_000L, 691_200_000L), outcomes.map { it.dueAt - now })
            assertEquals(listOf(0, 0, 0, 8), outcomes.map { it.fsrs?.get("scheduled_days")?.toString()?.toInt() })
            assertEquals(listOf(1, 1, 1, 2), outcomes.map { it.fsrs?.get("state")?.toString()?.toInt() })
            assertEquals(2.3065, outcomes[2].fsrs?.get("stability")?.toString()?.toDouble() ?: Double.NaN, 0.00000001)
            assertEquals(2.11810397, outcomes[2].fsrs?.get("difficulty")?.toString()?.toDouble() ?: Double.NaN, 0.00000001)
        } finally {
            TimeZone.setDefault(oldZone)
        }
    }

    @Test fun longTermRatingsAndForgettingMatchTheUserscriptGoldenVector() {
        val oldZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val initial = 1_794_441_600_000L
            val graduated = FsrsScheduler.schedule(BackupCodec.newCard("vector", initial), ReviewRating.Easy, initial)
            val now = graduated.dueAt
            val outcomes = ReviewRating.entries.map { FsrsScheduler.schedule(graduated, it, now) }
            assertEquals(listOf(600_000L, 2_332_800_000L, 3_369_600_000L, 5_702_400_000L), outcomes.map { it.dueAt - now })
            assertEquals(listOf(1.38863246, 26.70418346, 38.90515015, 65.62422648), outcomes.map {
                it.fsrs?.get("stability")?.toString()?.toDouble() ?: 0.0
            })
            assertEquals(1, outcomes.first().fsrs?.get("lapses")?.toString()?.toInt())
            assertEquals(3, outcomes.first().fsrs?.get("state")?.toString()?.toInt())
        } finally {
            TimeZone.setDefault(oldZone)
        }
    }
}
