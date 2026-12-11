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
            if (created) {
                SelectionAction.entries.forEachIndexed { index, action ->
                    menu.add(Menu.NONE, MENU_BASE + index, Menu.NONE, action.labelRes)
                }
            }
            return created
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean =
            original.onPrepareActionMode(mode, menu)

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
