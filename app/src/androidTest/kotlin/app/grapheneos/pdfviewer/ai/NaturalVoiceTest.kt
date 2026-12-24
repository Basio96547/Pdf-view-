package app.grapheneos.pdfviewer.ai

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The voice that comes with the app, from its files in the APK to the end of the sound. */
@RunWith(AndroidJUnit4::class)
class NaturalVoiceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun readsArabicAloud() {
        // Sound that could not be made or played ends at once; this sentence takes about five seconds.
        assertTrue("The sentence was heard to its end", timeToRead(VoiceChoice.Natural(VoiceChoice.Speaker.Woman)) > 2_000)
    }

    @Test
    fun readsWhenThePhoneEngineIsGone() {
        assertTrue(timeToRead(VoiceChoice.Phone("app.no.such.engine")) > 1_000)
    }

    /** Milliseconds between the start and the end of the reading. */
    private fun timeToRead(choice: VoiceChoice): Long {
        VoiceChoice.save(context, choice)
        var start = 0L
        var end = 0L
        val finished = CountDownLatch(1)
        lateinit var speaker: SentenceSpeaker
        instrumentation.runOnMainSync {
            speaker = SentenceSpeaker(context, "test", object : SentenceSpeaker.Listener {
                override fun onStart(index: Int) {
                    start = SystemClock.elapsedRealtime()
                }

                override fun onDone(index: Int) {
                    end = SystemClock.elapsedRealtime()
                    finished.countDown()
                }

                override fun onUnavailable() = finished.countDown()
            })
            speaker.say(listOf("المضادات الحيوية أدوية تقتل الجراثيم أو توقف نموها، ولا تفيد في علاج الأمراض الفيروسية."))
        }
        assertTrue("The voice answered", finished.await(3, TimeUnit.MINUTES))
        instrumentation.runOnMainSync { speaker.shutdown() }
        return end - start
    }
}
