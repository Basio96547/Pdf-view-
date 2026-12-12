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
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ai.AiPrompts
import app.grapheneos.pdfviewer.ai.NeuralVoice
import app.grapheneos.pdfviewer.ai.VoiceStore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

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
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pages: List<String> = emptyList()
    private var sentences: List<String> = emptyList()
    private var index = 0
    /** Changes with every new start, so callbacks of an old queue are ignored. */
    private var generation = 0
    private var startJob: Job? = null
    private var appContext: Context? = null

    init {
        // The installed neural voice reports sentences like the system voice does.
        NeuralVoice.listeners += object : NeuralVoice.Listener {
            override fun onStart(id: String) = listener.onStart(id)
            override fun onDone(id: String) = listener.onDone(id)
        }
    }

    /**
     * Starts reading at [page] (1-based). [loadPages] gives the text of every page; it runs once and
     * may take a moment on a long lecture.
     */
    fun start(context: Context, key: String, title: String, page: Int, loadPages: suspend () -> List<String>) {
        val app = context.applicationContext
        appContext = app
        stopSpeech()
        startJob?.cancel()
        _state.value = _state.value.copy(active = true, playing = true, page = page, sentence = "", title = title, key = key)
        ContextCompat.startForegroundService(app, Intent(app, ListenService::class.java))
        startJob = scope.launch {
            pages = loadPages()
            if (pages.isEmpty()) {
                stop(app)
                return@launch
            }
            _state.value = _state.value.copy(pageCount = pages.size)
            // Load the installed voice now, so reading does not stall on the first sentence.
            withContext(Dispatchers.IO) { VoiceStore.installed(app)?.let { NeuralVoice.load(app, it) } }
            ensureTts(app) { playPage(page.coerceIn(1, pages.size), 0) }
        }
    }

    fun pause() {
        if (!_state.value.active) return
        generation++
        tts?.stop()
        NeuralVoice.stop()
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
        tts?.setSpeechRate(rate)
        // Takes effect from the sentence being read.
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
        stopSpeech()
        startJob?.cancel()
        pages = emptyList()
        sentences = emptyList()
        _state.value = ListenState(rate = _state.value.rate)
        context.applicationContext.stopService(Intent(context.applicationContext, ListenService::class.java))
    }

    private fun stopSpeech() {
        generation++
        tts?.stop()
        NeuralVoice.stop()
    }

    private fun ensureTts(context: Context, then: () -> Unit) {
        if (ready && tts != null) {
            then()
            return
        }
        tts?.shutdown()
        tts = TextToSpeech(context) { status ->
            scope.launch {
                ready = status == TextToSpeech.SUCCESS
                if (ready) tts?.setOnUtteranceProgressListener(listener)
                // Without a system voice, an installed neural voice can still read.
                if (!ready && VoiceStore.installed(context) == null) {
                    stop(context)
                    return@launch
                }
                then()
            }
        }
    }

    /** Speaks the sentences of [page] from [from], then goes on with the next page. */
    private fun playPage(page: Int, from: Int) {
        if (page !in 1..pages.size) return
        val text = pages[page - 1]
        val voice = appContext?.let { NeuralVoice.voiceFor(it, text) }?.takeIf { NeuralVoice.isLoaded(it) }
        val engine = tts?.takeIf { ready }
        if (voice == null && engine == null) return
        val gen = ++generation
        engine?.stop()
        NeuralVoice.stop()
        sentences = splitSentences(pages[page - 1])
        index = from.coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(page = page, sentence = sentences.getOrElse(index) { "" })
        if (sentences.isEmpty()) {
            // A page without text (a picture): go on to the next one.
            advance(gen)
            return
        }
        if (voice != null) {
            for (i in index until sentences.size) {
                NeuralVoice.enqueue(sentences[i], "$gen:$page:$i", _state.value.rate)
            }
            return
        }
        engine ?: return
        val locale = if (AiPrompts.isArabic(text)) Locale.forLanguageTag("ar") else Locale.getDefault()
        engine.language = if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) locale else Locale.ENGLISH
        engine.setSpeechRate(_state.value.rate)
        for (i in index until sentences.size) {
            engine.speak(sentences[i], TextToSpeech.QUEUE_ADD, null, "$gen:$page:$i")
        }
    }

    private fun advance(gen: Int) {
        if (gen != generation) return
        val s = _state.value
        if (s.page < pages.size) {
            playPage(s.page + 1, 0)
        } else {
            _state.value = s.copy(playing = false, sentence = "")
            index = 0
        }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            val (gen, page, i) = parse(utteranceId) ?: return
            scope.launch {
                if (gen != generation) return@launch
                index = i
                _state.value = _state.value.copy(page = page, sentence = sentences.getOrElse(i) { "" })
            }
        }

        override fun onDone(utteranceId: String?) {
            val (gen, _, i) = parse(utteranceId) ?: return
            scope.launch {
                if (gen == generation && i == sentences.size - 1) advance(gen)
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = onDone(utteranceId)

        private fun parse(id: String?): Triple<Int, Int, Int>? {
            val parts = id?.split(':') ?: return null
            if (parts.size != 3) return null
            return Triple(parts[0].toIntOrNull() ?: return null, parts[1].toIntOrNull() ?: return null, parts[2].toIntOrNull() ?: return null)
        }
    }

    /**
     * Sentences of a page, for reading and highlighting one at a time. Joins the short lines of
     * slides and cuts very long sentences at commas.
     */
    internal fun splitSentences(text: String, maxLength: Int = 320): List<String> {
        val flat = text.replace(Regex("-\\n(?=\\p{L})"), "")
            .replace(Regex("\\s*\\n\\s*\\n\\s*"), ". ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (flat.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        for (raw in flat.split(Regex("(?<=[.!?؟;؛…])\\s+"))) {
            var sentence = raw.trim().trimStart('.', ' ')
            while (sentence.length > maxLength) {
                val cut = listOf(sentence.lastIndexOf("، ", maxLength), sentence.lastIndexOf(", ", maxLength), sentence.lastIndexOf(' ', maxLength))
                    .firstOrNull { it > maxLength / 3 } ?: maxLength
                result += sentence.substring(0, cut + 1).trim()
                sentence = sentence.substring(cut + 1).trim()
            }
            if (sentence.any { it.isLetterOrDigit() }) result += sentence
        }
        return result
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
