package app.grapheneos.pdfviewer.ai

import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech

/** Who reads aloud, for "read aloud" and listen mode alike. */
sealed interface VoiceChoice {
    /** The natural voice that comes with the app. */
    data class Natural(val speaker: Speaker) : VoiceChoice

    /** The voice the user installed from an archive (see [VoiceStore]). */
    data object Installed : VoiceChoice

    /** A speech engine of the phone, such as Samsung's. */
    data class Phone(val engine: String) : VoiceChoice

    /** Speakers of the natural voice; [id] is their number in the model. */
    enum class Speaker(val id: Int) { Woman(1), Man(6) }

    companion object {
        private const val PREFS = "voice"
        private const val KEY = "reader"
        private const val NATURAL = "natural:"
        private const val INSTALLED = "installed"
        private const val PHONE = "phone:"

        fun load(context: Context): VoiceChoice {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.getString(KEY, null)?.let { return parse(it) }
            // Chosen before there was a natural voice: the phone's own voice, over an installed one.
            if (prefs.getBoolean("use_phone_voice", false)) {
                PhoneEngine.default(context)?.let { return Phone(it) }
            }
            return parse(null)
        }

        fun save(context: Context, choice: VoiceChoice) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, format(choice)).apply()
        }

        internal fun format(choice: VoiceChoice): String = when (choice) {
            is Natural -> NATURAL + choice.speaker.name
            Installed -> INSTALLED
            is Phone -> PHONE + choice.engine
        }

        internal fun parse(value: String?): VoiceChoice = when {
            value == INSTALLED -> Installed
            value != null && value.startsWith(PHONE) -> Phone(value.removePrefix(PHONE))
            else -> Natural(Speaker.entries.find { it.name == value?.removePrefix(NATURAL) } ?: Speaker.Woman)
        }
    }
}

/** A text-to-speech engine installed on the phone, by the name the phone shows for it. */
data class PhoneEngine(val packageName: String, val label: String) {
    companion object {
        fun list(context: Context): List<PhoneEngine> {
            val packages = context.packageManager
            return packages.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .map { PhoneEngine(it.serviceInfo.packageName, it.loadLabel(packages).toString()) }
                .distinctBy { it.packageName }
        }

        fun label(context: Context, packageName: String): String =
            list(context).find { it.packageName == packageName }?.label ?: packageName

        /** The engine set in the phone's settings. */
        fun default(context: Context): String? =
            android.provider.Settings.Secure.getString(context.contentResolver, "tts_default_synth")
                ?.takeIf { it.isNotEmpty() } ?: list(context).firstOrNull()?.packageName
    }
}
