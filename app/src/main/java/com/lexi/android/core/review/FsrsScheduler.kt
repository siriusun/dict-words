package com.lexi.android.core.review

import com.lexi.android.data.ReviewLog
import com.lexi.android.data.StudyCard
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ReviewRating(val grade: Int, val label: String) {
    Again(1, "忘记"), Hard(2, "困难"), Good(3, "记住"), Easy(4, "简单")
}

object FsrsScheduler {
    private const val DAY = 86_400_000L
    private const val MAX_INTERVAL = 365
    private const val DAY_START_HOUR = 4
    private const val STATE_NEW = 0
    private const val STATE_LEARNING = 1
    private const val STATE_REVIEW = 2
    private const val STATE_RELEARNING = 3
    private const val S_MIN = 0.001
    private val weights = doubleArrayOf(
        0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001,
        1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483,
        0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
    )

    fun schedule(card: StudyCard, rating: ReviewRating, at: Long, retention: Double = 0.9): StudyCard {
        require(at > 0) { "复习时间无效" }
        require(retention in setOf(0.85, 0.88, 0.9, 0.92, 0.95)) { "目标记得率无效" }
        val old = readState(card)
        val time = learningClock(at)
        val lastReview = old.lastReview?.let(::learningClock)
        val elapsed = if (old.state != STATE_NEW && lastReview != null) dateDiff(lastReview, time) else 0
        val next = old.copy(
            elapsedDays = elapsed,
            reps = old.reps + 1,
            lastReview = time,
        )
        val memory = nextState(old, elapsed, rating.grade)
        next.stability = memory.first
        next.difficulty = memory.second

        when (old.state) {
            STATE_NEW -> applyNewLearning(next, rating.grade, time, elapsed, retention)
            STATE_LEARNING, STATE_RELEARNING -> applyLearning(next, old, rating.grade, time, elapsed, retention)
            STATE_REVIEW -> applyReview(next, old, rating.grade, time, elapsed, retention)
        }

        val due = if (next.state == STATE_REVIEW) {
            next.scheduledDays = min(next.scheduledDays, MAX_INTERVAL)
            val learningDay = shiftLearningDay(at, next.scheduledDays)
            val linearDue = at + next.scheduledDays * DAY
            if (dayStart(linearDue) == learningDay) linearDue else learningDay
        } else {
            at + (next.due - time)
        }
        next.due = due
        next.lastReview = at
        val gradeName = when (rating) {
            ReviewRating.Again -> "again"
            ReviewRating.Hard -> "hard"
            ReviewRating.Good -> "good"
            ReviewRating.Easy -> "easy"
        }
        return card.copy(
            updatedAt = at,
            dueAt = due,
            stage = when (rating) {
                ReviewRating.Again -> 0
                ReviewRating.Hard -> card.stage
                else -> min(card.stage + 1, 6)
            },
            reviews = next.reps,
            lastReviewedAt = at,
            lastGrade = gradeName,
            fsrs = writeState(next),
            log = (card.log.orEmpty() + ReviewLog(at, rating.grade, old.state)),
        )
    }

    fun dayStart(at: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val local = Instant.ofEpochMilli(at).atZone(zone)
        val date = if (local.hour < DAY_START_HOUR) local.toLocalDate().minusDays(1) else local.toLocalDate()
        return date.atTime(DAY_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
    }

    fun nextDayStart(at: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(dayStart(at, zone)).atZone(zone).plusDays(1).toInstant().toEpochMilli()

    fun retrievability(card: StudyCard, at: Long): Double {
        val state = readState(card)
        if (state.stability <= 0) return 0.0
        val lastReview = state.lastReview
        val elapsed = if (lastReview == null) 0 else dateDiff(learningClock(lastReview), learningClock(at))
        val decay = -weights[20]
        val factor = 0.9.pow(1 / decay) - 1
        return round8((1 + factor * elapsed / state.stability).pow(decay))
    }

    private data class CardState(
        var due: Long,
        var stability: Double,
        var difficulty: Double,
        var elapsedDays: Int,
        var scheduledDays: Int,
        var reps: Int,
        var lapses: Int,
        var learningSteps: Int,
        var state: Int,
        var lastReview: Long?,
    )

    private fun readState(card: StudyCard): CardState {
        val fsrs = card.fsrs
        fun number(key: String, default: Double = 0.0) = fsrs?.get(key)?.jsonPrimitive?.content?.toDoubleOrNull() ?: default
        fun int(key: String, default: Int = 0) = number(key, default.toDouble()).toInt()
        return CardState(
            due = number("due", card.dueAt.toDouble()).toLong(),
            stability = number("stability"),
            difficulty = number("difficulty"),
            elapsedDays = int("elapsed_days"),
            scheduledDays = int("scheduled_days"),
            reps = int("reps", card.reviews),
            lapses = int("lapses"),
            learningSteps = int("learning_steps"),
            state = int("state"),
            lastReview = fsrs?.get("last_review")?.jsonPrimitive?.content?.toLongOrNull(),
        )
    }

    private fun writeState(state: CardState) = buildJsonObject {
        put("due", state.due)
        put("stability", state.stability)
        put("difficulty", state.difficulty)
        put("elapsed_days", state.elapsedDays)
        put("scheduled_days", state.scheduledDays)
        put("reps", state.reps)
        put("lapses", state.lapses)
        put("learning_steps", state.learningSteps)
        put("state", state.state)
        state.lastReview?.let { put("last_review", it) }
    }

    private fun applyNewLearning(card: CardState, grade: Int, now: Long, elapsed: Int, retention: Double) {
        val stepMinutes = when (grade) {
            1 -> 1
            2 -> 6
            3 -> 10
            else -> 0
        }
        applySteps(card, stepMinutes, if (grade == 3) 1 else 0, STATE_LEARNING, now, elapsed, retention)
    }

    private fun applyLearning(card: CardState, previous: CardState, grade: Int, now: Long, elapsed: Int, retention: Double) {
        val isRelearning = previous.state == STATE_RELEARNING
        val steps = if (isRelearning) intArrayOf(10) else intArrayOf(1, 10)
        val index = previous.learningSteps.coerceAtLeast(0)
        val stepMinutes = when {
            grade == 1 -> steps.firstOrNull() ?: 0
            grade == 2 && index < steps.size -> if (steps.size == 1) round(steps[0] * 1.5).toInt() else round((steps[0] + steps[1]) / 2.0).toInt()
            grade == 3 && index + 1 < steps.size -> steps[index + 1]
            else -> 0
        }
        val nextStep = when {
            grade == 1 -> 0
            grade == 2 -> index
            grade == 3 && index + 1 < steps.size -> index + 1
            else -> 0
        }
        applySteps(card, stepMinutes, nextStep, previous.state, now, elapsed, retention)
    }

    private fun applySteps(card: CardState, minutes: Int, nextStep: Int, learningState: Int, now: Long, elapsed: Int, retention: Double) {
        if (minutes in 1..1439) {
            card.learningSteps = nextStep
            card.scheduledDays = 0
            card.state = learningState
            card.due = now + minutes * 60_000L
        } else if (minutes >= 1440) {
            card.learningSteps = nextStep
            card.state = STATE_REVIEW
            card.due = now + minutes * 60_000L
            card.scheduledDays = minutes / 1440
        } else {
            card.learningSteps = 0
            card.state = STATE_REVIEW
            card.scheduledDays = nextInterval(card.stability, elapsed, retention)
            card.due = now + card.scheduledDays * DAY
        }
    }

    private fun applyReview(card: CardState, previous: CardState, grade: Int, now: Long, elapsed: Int, retention: Double) {
        if (grade == 1) {
            val nextStep = nextState(previous, elapsed, grade)
            card.stability = nextStep.first
            card.difficulty = nextStep.second
            card.lapses += 1
            applySteps(card, 10, 0, STATE_RELEARNING, now, elapsed, retention)
            return
        }
        val intervals = (2..4).associateWith { value ->
            val memory = nextState(previous, elapsed, value)
            memory to nextInterval(memory.first, elapsed, retention)
        }
        val hard = min(intervals.getValue(2).second, intervals.getValue(3).second)
        val good = max(intervals.getValue(3).second, hard + 1)
        val easy = max(intervals.getValue(4).second, good + 1)
        val memory = intervals.getValue(grade).first
        card.stability = memory.first
        card.difficulty = memory.second
        card.state = STATE_REVIEW
        card.learningSteps = 0
        card.scheduledDays = when (grade) { 2 -> hard; 3 -> good; else -> easy }
        card.due = now + card.scheduledDays * DAY
    }

    private fun nextState(previous: CardState, elapsed: Int, grade: Int): Pair<Double, Double> {
        val d = previous.difficulty
        val s = previous.stability
        if (d == 0.0 && s == 0.0) return initStability(grade) to initDifficulty(grade)
        require(d >= 1 && s >= S_MIN) { "FSRS memory state is invalid" }
        val r = forgettingCurve(elapsed, s)
        val nextStability = when {
            elapsed == 0 -> shortTermStability(s, grade)
            grade == 1 -> {
                val afterFail = forgetStability(d, s, r)
                min(max(round8(s / exp(weights[17] * weights[18])), S_MIN), afterFail)
            }
            else -> recallStability(d, s, r, grade)
        }
        return nextStability to nextDifficulty(d, grade)
    }

    private fun initStability(grade: Int) = max(weights[grade - 1], 0.1)
    private fun initDifficulty(grade: Int) = round8((weights[4] - exp((grade - 1) * weights[5]) + 1).coerceIn(1.0, 10.0))
    private fun forgettingCurve(elapsed: Int, stability: Double): Double {
        val decay = -weights[20]
        val factor = exp(ln(0.9) / decay) - 1
        return round8((1 + factor * elapsed / stability).pow(decay))
    }
    private fun nextDifficulty(difficulty: Double, grade: Int): Double {
        val delta = -weights[6] * (grade - 3)
        val next = difficulty + round8(delta * (10 - difficulty) / 9)
        return round8((weights[7] * initDifficulty(4) + (1 - weights[7]) * next).coerceIn(1.0, 10.0))
    }
    private fun recallStability(difficulty: Double, stability: Double, recall: Double, grade: Int): Double {
        val hardPenalty = if (grade == 2) weights[15] else 1.0
        val easyBonus = if (grade == 4) weights[16] else 1.0
        val factor = exp(weights[8]) * (11 - difficulty) * stability.pow(-weights[9]) *
            (exp((1 - recall) * weights[10]) - 1) * hardPenalty * easyBonus
        return round8((stability * (1 + factor)).coerceIn(S_MIN, 36500.0))
    }
    private fun forgetStability(difficulty: Double, stability: Double, recall: Double): Double {
        val value = weights[11] * difficulty.pow(-weights[12]) * (stability.plus(1).pow(weights[13]) - 1) *
            exp((1 - recall) * weights[14])
        return round8(value.coerceIn(S_MIN, 36500.0))
    }
    private fun shortTermStability(stability: Double, grade: Int): Double {
        var sinc = stability.pow(-weights[19]) * exp(weights[17] * (grade - 3 + weights[18]))
        if (grade >= 2) sinc = max(sinc, 1.0)
        return round8((stability * sinc).coerceIn(S_MIN, 36500.0))
    }
    private fun nextInterval(stability: Double, elapsed: Int, retention: Double): Int {
        val decay = -weights[20]
        val factor = exp(ln(0.9) / decay) - 1
        val modifier = round8((retention.pow(1 / decay) - 1) / factor)
        return min(max(1, round(stability * modifier).toInt()), MAX_INTERVAL)
    }
    private fun round8(value: Double) = floor(value * 100_000_000 + 0.5) / 100_000_000
    private fun dateDiff(previous: Long, current: Long): Int =
        floor((current - previous).toDouble() / DAY).toInt()

    private fun learningClock(at: Long): Long {
        val zone = ZoneId.systemDefault()
        val offset = Instant.ofEpochMilli(at).atZone(zone).offset.totalSeconds * 1000L
        return at + offset - DAY_START_HOUR * 3_600_000L
    }

    private fun shiftLearningDay(at: Long, days: Int): Long {
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(dayStart(at, zone)).atZone(zone).plusDays(days.toLong())
        return start.toInstant().toEpochMilli()
    }
}
