package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.ActionMode
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.PopupMenu
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One entry of the glass selection menu: an assistant action, or an item of the WebView menu. */
data class SelectionMenuItem(val title: String, val action: SelectionAction?, val menuIndex: Int = -1)

/** What the glass selection menu shows, anchored to the selection in WebView coordinates. */
data class SelectionMenuState(val items: List<SelectionMenuItem>, val anchor: Rect, val hidden: Boolean)

/**
 * WebView whose text selection menu is drawn by the app (see [selectionMenu]) instead of the
 * system floating toolbar, with the AI actions (summarize, explain, read aloud, ...) first.
 */
class AiWebView(context: Context) : WebView(context) {

    /** Called when the user picks an AI action for the current selection. */
    var selectionActionHandler: ((SelectionAction) -> Unit)? = null

    private val _selectionMenu = MutableStateFlow<SelectionMenuState?>(null)
    val selectionMenu: StateFlow<SelectionMenuState?> = _selectionMenu.asStateFlow()

    private var floatingMode: GlassActionMode? = null

    /** The page has scrolled to y px; true when a finger did it, false for a jump or a zoom. */
    var onScrolled: ((y: Int, byHand: Boolean) -> Unit)? = null
    private var lastByHand = 0L

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // Two fingers zoom; what moves then is not a scroll.
        if (event.pointerCount > 1) lastByHand = 0L
        else if (event.actionMasked == MotionEvent.ACTION_MOVE) lastByHand = event.eventTime
        return super.onTouchEvent(event)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val now = SystemClock.uptimeMillis()
        // A fling goes on after the finger: every step of it belongs to the one before.
        val byHand = now - lastByHand < HAND_GAP_MS
        if (byHand) lastByHand = now
        onScrolled?.invoke(t, byHand)
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        val original = callback ?: return super.startActionMode(callback, type)
        if (type != ActionMode.TYPE_FLOATING) {
            return super.startActionMode(AiActionModeCallback(original), type)
        }
        floatingMode?.finish()
        val mode = GlassActionMode(original)
        if (!mode.create()) return null
        floatingMode = mode
        return mode
    }

    /** Runs an entry the user tapped in the glass selection menu. */
    fun onSelectionMenuItem(item: SelectionMenuItem) {
        floatingMode?.click(item)
    }

    override fun onDetachedFromWindow() {
        floatingMode?.finish()
        super.onDetachedFromWindow()
    }

    /**
     * Action mode with no UI of its own: it keeps the WebView's menu (copy, select all, share...)
     * and publishes it with the assistant actions to [selectionMenu] for Compose to draw.
     */
    private inner class GlassActionMode(private val callback: ActionMode.Callback) : ActionMode() {
        private val menu: Menu = PopupMenu(context, this@AiWebView).menu
        private var hidden = false
        private var finished = false
        private val showAgain = Runnable {
            hidden = false
            publish()
        }

        init {
            type = TYPE_FLOATING
        }

        fun create(): Boolean {
            if (!callback.onCreateActionMode(this, menu)) return false
            callback.onPrepareActionMode(this, menu)
            publish()
            return true
        }

        fun click(item: SelectionMenuItem) {
            val action = item.action
            if (action != null) {
                selectionActionHandler?.invoke(action)
                finish()
                return
            }
            if (item.menuIndex in 0 until menu.size()) {
                callback.onActionItemClicked(this, menu.getItem(item.menuIndex))
            }
        }

        private fun publish() {
            if (finished) return
            val rect = Rect()
            if (callback is ActionMode.Callback2) {
                callback.onGetContentRect(this, this@AiWebView, rect)
            } else {
                rect.set(0, 0, width, height)
            }
            val items = buildList {
                SelectionAction.entries.forEach { add(SelectionMenuItem(context.getString(it.labelRes), it)) }
                for (index in 0 until menu.size()) {
                    val item = menu.getItem(index)
                    val title = item.title?.toString()
                    if (item.isVisible && item.isEnabled && !title.isNullOrBlank()) {
                        add(SelectionMenuItem(title, null, index))
                    }
                }
            }
            _selectionMenu.value = SelectionMenuState(items, rect, hidden)
        }

        override fun invalidate() {
            if (finished) return
            callback.onPrepareActionMode(this, menu)
            publish()
        }

        override fun invalidateContentRect() = publish()

        override fun hide(duration: Long) {
            removeCallbacks(showAgain)
            if (duration == 0L) {
                hidden = false
                publish()
                return
            }
            hidden = true
            publish()
            val delay = if (duration < 0) ViewConfiguration.getDefaultActionModeHideDuration() else duration
            postDelayed(showAgain, delay)
        }

        override fun finish() {
            if (finished) return
            finished = true
            removeCallbacks(showAgain)
            if (floatingMode === this) floatingMode = null
            _selectionMenu.value = null
            callback.onDestroyActionMode(this)
        }

        override fun setTitle(title: CharSequence?) = Unit
        override fun setTitle(resId: Int) = Unit
        override fun setSubtitle(subtitle: CharSequence?) = Unit
        override fun setSubtitle(resId: Int) = Unit
        override fun setCustomView(view: View?) = Unit
        override fun getMenu(): Menu = menu
        override fun getTitle(): CharSequence? = null
        override fun getSubtitle(): CharSequence? = null
        override fun getCustomView(): View? = null
        override fun getMenuInflater(): MenuInflater = MenuInflater(context)
    }

    /** Used for non-floating (primary) action modes, where the system draws the menu. */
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
        const val HAND_GAP_MS = 250L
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
