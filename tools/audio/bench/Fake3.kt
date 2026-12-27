package android.media
class AudioAttributes { class Builder { fun setUsage(i: Int) = this; fun setContentType(i: Int) = this; fun build() = AudioAttributes() }
  companion object { const val USAGE_GAME = 14; const val CONTENT_TYPE_SONIFICATION = 4; const val CONTENT_TYPE_MUSIC = 2 } }
class AudioFormat { class Builder { fun setEncoding(i: Int) = this; fun setSampleRate(i: Int) = this; fun setChannelMask(i: Int) = this; fun build() = AudioFormat() }
  companion object { const val CHANNEL_OUT_STEREO = 12; const val ENCODING_PCM_16BIT = 2 } }
class AudioTrack { class Builder { fun setAudioAttributes(a: AudioAttributes) = this; fun setAudioFormat(a: AudioFormat) = this; fun setBufferSizeInBytes(i: Int) = this; fun setTransferMode(i: Int) = this; fun setPerformanceMode(i: Int) = this; fun build() = AudioTrack() }
  fun play() {}; fun stop() {}; fun release() {}; fun write(b: ShortArray, o: Int, n: Int): Int = Bench.feed(b, n); val underrunCount get() = 0
  companion object { const val MODE_STREAM = 1; const val PERFORMANCE_MODE_LOW_LATENCY = 1; fun getMinBufferSize(a: Int, b: Int, c: Int) = 4096 } }
/** the mixer's thread writes here: each block is handed to the script, which sets the next one's inputs */
object Bench { @Volatile var on: (ShortArray, Int) -> Unit = { _, _ -> }; fun feed(b: ShortArray, n: Int): Int { on(b, n); return n } }
