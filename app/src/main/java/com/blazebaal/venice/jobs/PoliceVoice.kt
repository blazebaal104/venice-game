// The voices of the police job, spoken by the phone's own Italian voice (Android's TextToSpeech, on the device): the radio,
// the officer over the loudhailer, the one who is stopped. A phone without an Italian voice shows the words only.
package com.blazebaal.venice.jobs

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.blazebaal.venice.audio.Audio
import java.util.Locale

object PoliceVoice {
    class Tone(val pitch: Float, val rate: Float, val gain: Float)
    val RADIO = Tone(0.92f, 1.18f, 0.75f); val OFFICER = Tone(0.85f, 1.12f, 1f); val SUSPECT = Tone(1.12f, 1.2f, 0.85f); val MATE = Tone(1.02f, 1.22f, 0.9f)
    @Volatile private var ctx: Context? = null
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    fun init(c: Context) { ctx = c.applicationContext }
    fun warm() {
        val c = ctx ?: return
        if (tts != null) return
        try {
            tts = TextToSpeech(c) { st ->
                ready = st == TextToSpeech.SUCCESS && (tts?.setLanguage(Locale.ITALIAN) ?: TextToSpeech.LANG_MISSING_DATA) >= TextToSpeech.LANG_AVAILABLE
            }
        } catch (e: Exception) { android.util.Log.w("Venice", "no voice", e) }
    }
    fun say(text: String, t: Tone) {
        val v = tts ?: return
        val g = Audio.master * Audio.sfxVol * t.gain
        if (!ready || g < 0.02f) return
        try {
            v.setPitch(t.pitch); v.setSpeechRate(t.rate)
            v.speak(text, if (t === SUSPECT || t === MATE) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, g.coerceIn(0f, 1f)) }, "police")
        } catch (e: Exception) { ready = false }
    }
    fun hush() { try { tts?.stop(); tts?.shutdown() } catch (e: Exception) { }; tts = null; ready = false }
}
