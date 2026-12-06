package com.nfcattendance.app.feedback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates the feedback sounds in code (no audio files needed):
 *  - check-in: rising two-tone chime
 *  - check-out: falling two-tone chime
 *  - ignored scan: single soft tone
 *  - error / unknown tag: low double buzz
 */
class SoundPlayer {

    fun checkIn() = play(listOf(880.0 to 120, 1320.0 to 200))
    fun checkOut() = play(listOf(1320.0 to 120, 880.0 to 200))
    fun ignored() = play(listOf(660.0 to 150))
    fun error() = play(listOf(220.0 to 180, 0.0 to 80, 220.0 to 180))

    private fun play(notes: List<Pair<Double, Int>>) {
        thread(name = "feedback-sound") {
            runCatching {
                val rate = 44_100
                val samples = notes.flatMap { (freq, ms) -> tone(freq, ms, rate).toList() }.toShortArray()
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.size * 2)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep(notes.sumOf { it.second }.toLong() + 100)
                track.release()
            }
        }
    }

    private fun tone(freq: Double, ms: Int, rate: Int): ShortArray {
        val n = rate * ms / 1000
        return ShortArray(n) { i ->
            if (freq == 0.0) 0.toShort() else {
                val envelope = minOf(1.0, i / (rate * 0.01), (n - i) / (rate * 0.02))
                (sin(2 * PI * freq * i / rate) * envelope * Short.MAX_VALUE * 0.6).toInt().toShort()
            }
        }
    }
}
