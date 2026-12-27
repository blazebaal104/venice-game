// The music's own channel. There is no music in the game: this is where it will come in (the Vibes app, docs/sound.md "La musica").
// It is kept apart from the rest on purpose: its own AudioTrack at 48 kHz (the game's mixer runs at 24), its own thread, its own volume
// (Settings.volMusic), and it steps back by itself while somebody speaks. With nothing connected no thread runs and nothing is open.
//
//   Music.connect(object : Music.Source { override fun read(out: ShortArray, frames: Int): Int = ... })     // starts
//   Music.connect(null)                                                                                    // fades out, closes
package com.blazebaal.venice.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.*

object Music {
    const val RATE = 48000; private const val FRAMES = 1024
    /** where music comes from. Called on the music's own thread: it may wait, decode, read a socket; the game never waits for it */
    interface Source {
        /** up to [frames] of left, right, left, right at 48 kHz into [out]; how many there were; 0: none for now (silence); -1: it is over */
        fun read(out: ShortArray, frames: Int): Int
        /** no longer needed */ fun close() {}
    }
    /** what is wanted: the slider, the game stopped, the voices' push (0: nobody speaks). Written by the game, read by the thread */
    @Volatile var volume = 0.7f; @Volatile var master = 0.8f; @Volatile var paused = false; @Volatile var voices = 0f
    /** how far down it goes while somebody speaks, and how long it takes to go and to come back, seconds */
    const val UNDER = 0.22f; const val DOWN = 0.18f; const val BACK = 0.9f
    @Volatile private var source: Source? = null; private var thread: Thread? = null; @Volatile private var g = 0f
    val playing get() = source != null
    /** how loud it is right now, 0..1 (for the tests) */ val level get() = g

    @Synchronized fun connect(s: Source?) {
        source = s; if (s == null || thread?.isAlive == true) return
        thread = Thread({ run() }, "music").apply { isDaemon = true; priority = Thread.NORM_PRIORITY + 1; start() }
    }
    /** what the volume is to be now, and one step of [dt] seconds towards it: pure, the tests run it */
    fun want(): Float = if (source == null || paused) 0f else master * volume * (1f - (1f - UNDER) * voices.coerceIn(0f, 1f))
    fun ease(now: Float, to: Float, dt: Float): Float = now + (to - now) * (1f - exp(-dt / ((if (to < now) DOWN else BACK) / 3f)))

    private fun run() {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT), FRAMES * 4 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build()
        val b = ShortArray(FRAMES * 2); var last: Source? = null; g = 0f
        try {
            track.play()
            while (true) {
                val s = source; if (last != null && s !== last) { try { last.close() } catch (_: Throwable) { } }; last = s
                if (s == null && g < 0.002f) break
                var n = if (s == null || paused && g < 0.002f) 0 else try { s.read(b, FRAMES) } catch (_: Throwable) { -1 }
                if (n < 0) { synchronized(this) { if (source === s) source = null }; n = 0 }
                java.util.Arrays.fill(b, n * 2, b.size, 0.toShort())
                val g0 = g; g = ease(g, want(), FRAMES / RATE.toFloat()); val d = (g - g0) / FRAMES
                for (i in 0 until n) { val v = g0 + d * i; b[i * 2] = (b[i * 2] * v).toInt().toShort(); b[i * 2 + 1] = (b[i * 2 + 1] * v).toInt().toShort() }
                track.write(b, 0, b.size)
            }
        } catch (_: Throwable) { } finally { try { track.stop() } catch (_: Throwable) { }; track.release() }
    }
}
