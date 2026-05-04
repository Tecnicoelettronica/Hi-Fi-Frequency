package com.hififrequency.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

class ToneEngine {
    private val sampleRate = 48000
    private val frameSamples = 1024
    @Volatile private var running = false
    @Volatile var currentFrequency: Double = 1000.0
    @Volatile var volume: Double = 0.25

    private var audioThread: Thread? = null
    private var track: AudioTrack? = null
    private var phase = 0.0

    fun start() {
        if (running) return
        running = true
        audioThread = Thread {
            val minBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_FLOAT
            )
            val bufferSize = maxOf(minBuffer, frameSamples * 4 * 4)
            val localTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            track = localTrack
            localTrack.play()

            val buffer = FloatArray(frameSamples)
            while (running) {
                val freq = currentFrequency.coerceAtLeast(1.0)
                val phaseIncrement = 2.0 * PI * freq / sampleRate
                for (i in buffer.indices) {
                    buffer[i] = (sin(phase) * volume).toFloat()
                    phase += phaseIncrement
                    if (phase > 2.0 * PI) phase -= 2.0 * PI
                }
                localTrack.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
            }

            try {
                localTrack.stop()
            } catch (_: Exception) {
            }
            localTrack.flush()
            localTrack.release()
            track = null
        }
        audioThread?.start()
    }

    fun stop() {
        running = false
        try {
            audioThread?.join(300)
        } catch (_: InterruptedException) {
        }
        audioThread = null
        track = null
    }
}
