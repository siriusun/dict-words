package com.lexi.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lexi.android.core.review.FsrsScheduler
import com.lexi.android.core.review.LearningStats
import com.lexi.android.core.review.ReviewDay
import com.lexi.android.core.review.ReviewQueue
import com.lexi.android.core.review.ReviewQueuePlanner
import com.lexi.android.core.review.learningStats
import com.lexi.android.data.BackupCodec
import com.lexi.android.data.LexiDatabase
import com.lexi.android.data.ReviewSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
internal fun TodayPage(database: LexiDatabase, settings: ReviewSettings, onReview: () -> Unit, onSearch: () -> Unit) {
    var snapshot by remember { mutableStateOf<Pair<ReviewQueue, LearningStats>?>(null) }
    LaunchedEffect(database, settings.newPerDay, settings.reverseCards) {
        database.dao().observeCards().collectLatest { rows ->
            val (forward, reverse) = rows.partition { it.kind == "study" }
            while (isActive) {
                val now = System.currentTimeMillis()
                val (queue, stats) = withContext(Dispatchers.Default) {
                    ReviewQueuePlanner.plan(forward, now, settings.newPerDay, reverse, settings.reverseCards) to
                        learningStats(forward.map { BackupCodec.decodeCard(it.payloadJson) },
                            reverse.map { BackupCodec.decodeCard(it.payloadJson) }, now)
                }
                snapshot = queue to stats
                val nextChange = minOf(FsrsScheduler.nextDayStart(now), queue.nextAvailableAt ?: Long.MAX_VALUE)
                delay((nextChange - System.currentTimeMillis()).coerceAtLeast(1L))
            }
        }
    }
    val (queue, stats) = snapshot ?: run {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LexiCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("今日学习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TodayMetric(stats.week.last().words, "已复习 · 词", Modifier.weight(1f), colors.primary, prominent = true)
                    TodayMetric(queue.dueLearning + queue.dueReviews, "到期复习 · 卡", Modifier.weight(1f), prominent = true)
                }
                HorizontalDivider(color = colors.outlineVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TodayMetric(queue.newToday, "可学新卡", Modifier.weight(1f))
                    TodayMetric(stats.saved, "收藏词数", Modifier.weight(1f))
                }
                if (queue.cards.isNotEmpty()) {
                    LexiButton(onClick = onReview, modifier = Modifier.fillMaxWidth()) { Text("开始复习") }
                } else {
                    Text("当前没有待学卡片", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        ReviewWeek(stats.week)
        VocabularyProgress(stats, settings.retention)
        OutlinedButton(onClick = onSearch, modifier = Modifier.fillMaxWidth()) { Text("查词或翻译") }
    }
}

@Composable
private fun TodayMetric(
    value: Int,
    label: String,
    modifier: Modifier,
    numberColor: Color = MaterialTheme.colorScheme.onSurface,
    prominent: Boolean = false,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value.toString(), color = numberColor, fontWeight = FontWeight.SemiBold,
            style = if (prominent) MaterialTheme.typography.displaySmall else MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReviewWeek(days: List<ReviewDay>) {
    val colors = MaterialTheme.colorScheme
    val max = days.maxOf { it.words }.coerceAtLeast(1)
    val zone = ZoneId.systemDefault()
    val barShape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp)
    LexiCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("近 7 天复习", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                days.forEachIndexed { index, day ->
                    val today = index == days.lastIndex
                    val date = Instant.ofEpochMilli(day.start).atZone(zone).toLocalDate()
                    val label = if (today) "今日" else "${date.monthValue}/${date.dayOfMonth}"
                    val color = if (today) colors.primary else colors.onSurfaceVariant
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$label，复习 ${day.words} 个词" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(day.words.toString(), style = MaterialTheme.typography.labelSmall, color = color)
                        Box(Modifier.fillMaxWidth().height(58.dp), contentAlignment = Alignment.BottomCenter) {
                            val barHeight = if (day.words == 0) 3.dp else 58.dp * (day.words.toFloat() / max)
                            val barColor = when {
                                day.words == 0 -> colors.outlineVariant
                                today -> colors.primary
                                else -> colors.primary.copy(alpha = 0.5f)
                            }
                            Box(Modifier.fillMaxWidth(0.66f).height(barHeight.coerceAtLeast(3.dp)).background(barColor, barShape))
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
                    }
                }
            }
        }
    }
}

@Composable
private fun VocabularyProgress(stats: LearningStats, target: Double) {
    val colors = MaterialTheme.colorScheme
    val stages = listOf(
        Triple(stats.fresh, "未学习", colors.outline),
        Triple(stats.learning, "学习／重学", colors.tertiary),
        Triple(stats.reviewing, "长期复习", colors.primary),
    )
    LexiCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("词汇进度", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("已学习 ${stats.learned} / ${stats.saved} 词", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(colors.outlineVariant)) {
                stages.forEach { (count, _, color) ->
                    if (count > 0) Box(Modifier.weight(count.toFloat()).height(8.dp).background(color))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stages.forEach { (count, label, color) -> TodayMetric(count, label, Modifier.weight(1f), color) }
            }
            Text("较稳固 ${stats.stable} 词 · 上次困难或忘记 ${stats.difficult} 词",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            HorizontalDivider(color = colors.outlineVariant)
            Text("近 30 天长期复习记得率", style = MaterialTheme.typography.labelLarge)
            val retention = if (stats.retentionTotal == 0) "暂无长期复习记录"
            else "${(100.0 * stats.retentionPassed / stats.retentionTotal).roundToInt()}% · ${stats.retentionTotal} 次复习"
            Text("$retention · 目标 ${(target * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
