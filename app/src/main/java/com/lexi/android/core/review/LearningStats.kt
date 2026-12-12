package com.lexi.android.core.review

import com.lexi.android.data.StudyCard
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId

internal data class LearningStats(
    val fresh: Int,
    val learning: Int,
    val reviewing: Int,
    val stable: Int,
    val difficult: Int,
    val week: List<ReviewDay>,
    val retentionPassed: Int,
    val retentionTotal: Int,
) {
    val saved: Int get() = fresh + learning + reviewing
    val learned: Int get() = learning + reviewing
}

internal data class ReviewDay(val start: Long, val words: Int)

internal fun learningStats(
    forward: List<StudyCard>,
    reverse: List<StudyCard>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): LearningStats {
    val week = List(7) { mutableSetOf<String>() }
    val starts = generateSequence(FsrsScheduler.dayStart(now, zone)) { FsrsScheduler.dayStart(it - 1, zone) }
        .take(7).toList().asReversed()
    val retentionStart = now - 30 * 86_400_000L
    var retentionTotal = 0
    var retentionPassed = 0
    fun countWord(at: Long, word: String) {
        if (at in starts.first()..now) {
            val day = starts.indexOfLast { it <= at }
            week[day].add(word)
        }
    }
    for (card in forward.asSequence() + reverse.asSequence()) {
        countWord(card.lastReviewedAt, card.word)
        for (review in card.log.orEmpty()) {
            countWord(review.at, card.word)
            if (review.state == 2 && review.at > retentionStart && review.at <= now) {
                retentionTotal++
                if (review.rating > ReviewRating.Again.grade) retentionPassed++
            }
        }
    }
    val (reviewing, other) = forward.partition { it.fsrs?.get("state")?.jsonPrimitive?.intOrNull == 2 }
    val fresh = other.count { it.reviews == 0 }
    return LearningStats(
        fresh = fresh,
        learning = other.size - fresh,
        reviewing = reviewing.size,
        stable = reviewing.count { (it.fsrs?.get("scheduled_days")?.jsonPrimitive?.intOrNull ?: 0) >= 21 },
        difficult = forward.count { it.lastGrade == "again" || it.lastGrade == "hard" },
        week = starts.zip(week) { start, words -> ReviewDay(start, words.size) },
        retentionPassed = retentionPassed,
        retentionTotal = retentionTotal,
    )
}
