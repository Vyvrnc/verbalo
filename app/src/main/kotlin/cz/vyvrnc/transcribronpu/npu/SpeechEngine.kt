package cz.vyvrnc.transcribronpu.npu

import android.content.Context
import androidx.annotation.StringRes
import cz.vyvrnc.transcribronpu.tiny.TinyModel
import dev.soupslurpr.transcribro.R

/** The speech model chosen in the settings. */
enum class SpeechEngine(val id: String, @StringRes val labelRes: Int, @StringRes val missingRes: Int) {
    WHISPER("whisper", R.string.settings_engine_whisper, R.string.file_error_model_missing),
    TINY("tinyasr", R.string.settings_engine_tiny, R.string.file_error_tiny_missing);

    fun ready(context: Context, language: String): Boolean = when (this) {
        WHISPER -> NpuModel.ready(context)
        TINY -> TinyModel.pack(language)?.let { TinyModel.ready(context, it) } == true
    }

    companion object {
        /**
         * The model that transcribes [language] ("cs", ..., "auto") under the current setting.
         * Whisper, when downloaded, covers the languages whose tinyasr pack is not, and "auto".
         */
        fun forLanguage(context: Context, language: String): SpeechEngine = when {
            NpuSettings.engine(context) != TINY || TinyModel.pack(language) == null -> WHISPER
            TINY.ready(context, language) || !WHISPER.ready(context, language) -> TINY
            else -> WHISPER
        }
    }
}
