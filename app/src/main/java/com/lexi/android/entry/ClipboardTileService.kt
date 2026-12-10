package com.lexi.android.entry

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lexi.android.MainActivity

class ClipboardTileService : TileService() {
    override fun onStartListening() {
        val launch = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.ACTION_READ_CLIPBOARD
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        qsTile?.apply {
            label = "Lexi 查词"
            subtitle = "读取剪贴板"
            state = Tile.STATE_ACTIVE
            setActivityLaunchForClick(launch)
            updateTile()
        }
    }
}
