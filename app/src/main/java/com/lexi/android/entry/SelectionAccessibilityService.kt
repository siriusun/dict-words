package com.lexi.android.entry

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import com.lexi.android.MainActivity
import com.lexi.android.R
import com.lexi.android.data.ReviewSettingsRepository
import com.lexi.android.core.lookup.LookupInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class SelectionAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastText = ""
    private var lastAt = 0L
    @Volatile private var filtersReady = false
    @Volatile private var excludedPackages = emptySet<String>()

    override fun onServiceConnected() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "选区查词", NotificationManager.IMPORTANCE_DEFAULT))
        scope.launch {
            ReviewSettingsRepository(this@SelectionAccessibilityService).settings.collect { settings ->
                excludedPackages = settings.accessibilityExcludedPackages
                filtersReady = true
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED || event.isPassword) return
        val packageName = event.packageName?.toString().orEmpty()
        if (!filtersReady || packageName.isBlank() || packageName == this.packageName || packageName in excludedPackages) return
        val selected = LookupInput.selectedText(event.text.firstOrNull(), event.fromIndex, event.toIndex)
            ?.trim()?.take(LookupInput.MAX_TEXT_LENGTH + 1).orEmpty()
        val kind = LookupInput.classify(selected) ?: return
        val now = System.currentTimeMillis()
        if (selected == lastText && now - lastAt < DEDUPE_WINDOW_MS) return
        lastText = selected
        lastAt = now
        showSelectionNotification(selected, kind)
    }

    private fun showSelectionNotification(selected: String, kind: LookupInput.Kind) {
        val launch = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, selected.take(LookupInput.MAX_TEXT_LENGTH))
            putExtra(MainActivity.EXTRA_TEXT_TRUNCATED, selected.length > LookupInput.MAX_TEXT_LENGTH)
            putExtra(MainActivity.EXTRA_SOURCE, "来自无障碍选区")
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pending = PendingIntent.getActivity(this, 1, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Lexi ${kind.action}")
            .setContentText("点击${kind.action}所选文字")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null, "打开 Lexi", pending).build())
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "lexi_selection_lookup"
        const val NOTIFICATION_ID = 41
        const val DEDUPE_WINDOW_MS = 1200L
    }
}
