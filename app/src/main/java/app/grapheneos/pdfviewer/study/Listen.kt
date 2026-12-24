package app.grapheneos.pdfviewer.study

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.SentenceSpeaker
import app.grapheneos.pdfviewer.ai.SpokenText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What listen mode is doing. */
data class ListenState(
    val active: Boolean = false,
    val playing: Boolean = false,
    val page: Int = 0,
    val pageCount: Int = 0,
    val sentence: String = "",
    val rate: Float = 1f,
    val title: String = "",
    /** [DocKey] of the lecture being read, so only its reader follows along. */
    val key: String = ""
)

/**
 * Reads a lecture aloud page after page, sentence by sentence, like an audiobook. The text of the
 * pages is read once at the start, so reading goes on with the screen off; [ListenService] keeps
 * the app running and shows the controls in a notification.
 */
object ListenPlayer {
    val RATES = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

    private val _state = MutableStateFlow(ListenState())
    val state: StateFlow<ListenState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var speaker: SentenceSpeaker? = null
    private var pages: List<String> = emptyList()
    private var sentences: List<String> = emptyList()
    /** The sentence being read, and the one the speaker was started at. */
    private var index = 0
    private var from = 0
    private var startJob: Job? = null

    /**
     * Starts reading at [page] (1-based). [loadPages] gives the text of every page; it runs once and
     * may take a moment on a long lecture.
     */
    fun start(context: Context, key: String, title: String, page: Int, loadPages: suspend () -> List<String>) {
        val app = context.applicationContext
        speaker?.stop()
        startJob?.cancel()
        _state.value = _state.value.copy(active = true, playing = true, page = page, sentence = "", title = title, key = key)
        ContextCompat.startForegroundService(app, Intent(app, ListenService::class.java))
        pages = emptyList()
        startJob = scope.launch {
            pages = loadPages()
            if (pages.isEmpty()) {
                stop(app)
                return@launch
            }
            _state.value = _state.value.copy(pageCount = pages.size)
            if (speaker == null) speaker = SentenceSpeaker(app, "listen", listener(app))
            index = 0
            val first = page.coerceIn(1, pages.size)
            // Paused meanwhile: resume() starts it.
            if (_state.value.playing) playPage(first, 0) else _state.value = _state.value.copy(page = first)
        }
    }

    fun pause() {
        if (!_state.value.active) return
        speaker?.stop()
        _state.value = _state.value.copy(playing = false)
    }

    fun resume() {
        val s = _state.value
        if (!s.active || s.playing) return
        _state.value = s.copy(playing = true)
        playPage(s.page, index)
    }

    fun toggle() = if (_state.value.playing) pause() else resume()

    fun setRate(rate: Float) {
        _state.value = _state.value.copy(rate = rate)
        restartSentence()
    }

    /** Reads on from the sentence being read, with another speed or voice. */
    fun restartSentence() {
        if (_state.value.playing) playPage(_state.value.page, index)
    }

    fun nextPage() = jump(_state.value.page + 1)
    fun previousPage() = jump(_state.value.page - 1)

    private fun jump(page: Int) {
        if (!_state.value.active || page !in 1..pages.size) return
        _state.value = _state.value.copy(playing = true)
        playPage(page, 0)
    }

    fun stop(context: Context) {
        speaker?.stop()
        startJob?.cancel()
        pages = emptyList()
        sentences = emptyList()
        _state.value = ListenState(rate = _state.value.rate)
        context.applicationContext.stopService(Intent(context.applicationContext, ListenService::class.java))
    }

    /** Speaks the sentences of [page] from [start], then goes on with the next page. */
    private fun playPage(page: Int, start: Int) {
        // Still being read from the document; start() goes on when they are here.
        if (pages.isEmpty()) return
        // A page without text (a picture): go on to the next one.
        val shown = (page..pages.size).firstOrNull { SpokenText.sentences(pages[it - 1]).isNotEmpty() }
        if (shown == null) {
            speaker?.stop()
            _state.value = _state.value.copy(playing = false, sentence = "")
            index = 0
            return
        }
        sentences = SpokenText.sentences(pages[shown - 1])
        index = if (shown == page) start.coerceIn(sentences.indices) else 0
        from = index
        _state.value = _state.value.copy(page = shown, sentence = sentences[index])
        speaker?.say(sentences.drop(from), _state.value.rate)
    }

    private fun listener(context: Context) = object : SentenceSpeaker.Listener {
        override fun onStart(index: Int) {
            this@ListenPlayer.index = from + index
            _state.value = _state.value.copy(sentence = sentences.getOrElse(from + index) { "" })
        }

        override fun onDone(index: Int) {
            if (from + index == sentences.size - 1) playPage(_state.value.page + 1, 0)
        }

        override fun onUnavailable() = stop(context)
    }
}

/** Keeps listen mode going with the screen off and shows play / pause / stop in a notification. */
class ListenService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.listen_channel), NotificationManager.IMPORTANCE_LOW)
        )
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(ListenPlayer.state.value),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        scope.launch {
            ListenPlayer.state.collect { state ->
                if (!state.active) {
                    stopSelf()
                } else {
                    manager?.notify(NOTIFICATION_ID, notification(state))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> ListenPlayer.toggle()
            ACTION_NEXT -> ListenPlayer.nextPage()
            ACTION_STOP -> ListenPlayer.stop(this)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun action(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, ListenService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun notification(state: ListenState): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 3, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
        val pageText = if (state.pageCount > 0) getString(R.string.listen_page, state.page, state.pageCount) else getString(R.string.listen_preparing)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(state.title.ifEmpty { getString(R.string.listen_title) })
            .setContentText(pageText)
            .setSubText(state.sentence.take(80))
            .setOngoing(state.playing)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(
                0,
                getString(if (state.playing) R.string.listen_pause else R.string.listen_play),
                action(ACTION_TOGGLE, 10)
            )
            .addAction(0, getString(R.string.listen_next_page), action(ACTION_NEXT, 11))
            .addAction(0, getString(R.string.listen_stop), action(ACTION_STOP, 12))
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    companion object {
        private const val CHANNEL = "listen"
        private const val NOTIFICATION_ID = 42
        const val ACTION_TOGGLE = "app.grapheneos.pdfviewer.listen.TOGGLE"
        const val ACTION_NEXT = "app.grapheneos.pdfviewer.listen.NEXT"
        const val ACTION_STOP = "app.grapheneos.pdfviewer.listen.STOP"
    }
}
