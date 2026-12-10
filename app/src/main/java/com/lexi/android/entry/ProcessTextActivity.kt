package com.lexi.android.entry

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.lexi.android.MainActivity

class ProcessTextActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val selectedText = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty()
        if (selectedText.isNotBlank()) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_TEXT, selectedText.take(5000))
                putExtra(MainActivity.EXTRA_SOURCE, "来自其他应用")
                putExtra(MainActivity.EXTRA_REVIEW_BEFORE_LOOKUP, selectedText.length > 5000)
                putExtra(MainActivity.EXTRA_TEXT_TRUNCATED, selectedText.length > 5000)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
        }
        finish()
    }
}
