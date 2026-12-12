package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView

/**
 * WebView that adds the AI actions (explain, simplify, translate, read aloud) to the text
 * selection menu of the PDF page.
 */
class AiWebView(context: Context) : WebView(context) {

    /** Called when the user picks an AI action for the current selection. */
    var selectionActionHandler: ((SelectionAction) -> Unit)? = null

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        val original = callback ?: return super.startActionMode(callback, type)
        return super.startActionMode(AiActionModeCallback(original), type)
    }

    private inner class AiActionModeCallback(
        private val original: ActionMode.Callback
    ) : ActionMode.Callback2() {

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            val created = original.onCreateActionMode(mode, menu)
            if (created) addActions(menu)
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val changed = original.onPrepareActionMode(mode, menu)
            // The WebView may rebuild its menu when the selection changes; put ours back.
            val added = addActions(menu)
            return changed || added
        }

        /** Adds Summarize, Explain, Read aloud, ... first in the menu. Returns whether it changed. */
        private fun addActions(menu: Menu): Boolean {
            var added = false
            SelectionAction.entries.forEachIndexed { index, action ->
                if (menu.findItem(MENU_BASE + index) == null) {
                    menu.add(Menu.NONE, MENU_BASE + index, index, action.labelRes)
                        .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                    added = true
                }
            }
            return added
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val action = SelectionAction.entries.getOrNull(item.itemId - MENU_BASE)
            if (action == null) return original.onActionItemClicked(mode, item)
            selectionActionHandler?.invoke(action)
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) = original.onDestroyActionMode(mode)

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
            if (original is ActionMode.Callback2) {
                original.onGetContentRect(mode, view, outRect)
            } else {
                super.onGetContentRect(mode, view, outRect)
            }
        }
    }

    private companion object {
        const val MENU_BASE = 0x4200
    }
}

/** Decodes the JSON string literal that `WebView.evaluateJavascript` returns for a string. */
fun decodeJsString(value: String?): String {
    if (value.isNullOrEmpty() || value == "null") return ""
    return try {
        org.json.JSONTokener(value).nextValue() as? String ?: ""
    } catch (_: org.json.JSONException) {
        ""
    }
}
