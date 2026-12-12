package com.lexi.android

import android.content.Intent
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.viewinterop.AndroidView
import com.lexi.android.core.lookup.LookupInput

@Composable
internal fun LookupSelectionText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier,
    onSelection: (String) -> Unit,
) {
    val onSelectionState = rememberUpdatedState(onSelection)
    val lineHeight = with(LocalDensity.current) { style.lineHeight.roundToPx() }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            var selectionMode: ActionMode? = null
            object : TextView(context) {
                override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                    super.onSelectionChanged(selStart, selEnd)
                    val mode = selectionMode ?: return
                    post { if (selectionMode === mode) mode.invalidate() }
                }
            }.apply {
                setTextIsSelectable(true)
                includeFontPadding = false
                isSaveEnabled = false
                customSelectionActionModeCallback = object : ActionMode.Callback {
                    private val actionId = View.generateViewId()

                    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                        selectionMode = mode
                        return true
                    }

                    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                        for (index in 0 until menu.size()) {
                            val item = menu.getItem(index)
                            val intent = item.intent
                            if (intent?.action == Intent.ACTION_PROCESS_TEXT &&
                                intent.component?.packageName == context.packageName
                            ) item.isVisible = false
                        }
                        menu.removeItem(actionId)
                        val selected = LookupInput.selectedText(this@apply.text, selectionStart, selectionEnd)
                        val kind = selected?.let(LookupInput::classify)
                        if (kind != null) {
                            menu.add(Menu.NONE, actionId, 0, kind.action)
                                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                        }
                        return true
                    }

                    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                        if (item.itemId != actionId) return false
                        val selected = LookupInput.selectedText(this@apply.text, selectionStart, selectionEnd)
                            ?.takeIf { LookupInput.classify(it) != null } ?: return true
                        mode.finish()
                        onSelectionState.value(selected)
                        return true
                    }

                    override fun onDestroyActionMode(mode: ActionMode) {
                        selectionMode = null
                    }
                }
            }
        },
        update = { view ->
            if (view.text.toString() != text) view.text = text
            view.setTextColor(color.toArgb())
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSize.value)
            view.setLineHeight(lineHeight)
        },
    )
}
