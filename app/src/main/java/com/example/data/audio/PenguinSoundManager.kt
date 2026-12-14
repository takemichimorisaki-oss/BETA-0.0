package com.example.data.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.model.PenguinSoundEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private const val SAMPLE_RATE = 22_050
private const val MIN_SOUND_GAP_MS = 110L

private data class ToneNote(
    val freqHz: Double,
    val durationMs: Int,
    val gapAfterMs: Int = 20,
    val amplitude: Double = 0.45
)

class PenguinSoundManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var lastPlayAtMs: Long = 0L

    fun play(
        effect: PenguinSoundEffect,
        enabled: Boolean,
        volume: Float
    ) {
        if (!enabled || volume <= 0.01f) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (now - lastPlayAtMs < MIN_SOUND_GAP_MS) return
            lastPlayAtMs = now
            activeJob?.cancel()
            stopActiveTrackLocked()
            val clampedVolume = volume.coerceIn(0f, 1f)
            activeJob = scope.launch {
                playSequence(notesFor(effect), clampedVolume)
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            activeJob?.cancel()
            activeJob = null
            stopActiveTrackLocked()
        }
    }

    fun release() {
        stop()
        scope.cancel()
    }

    private fun stopActiveTrackLocked() {
        runCatching {
            activeTrack?.let { track ->
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.stop()
                }
                track.release()
            }
        }
        activeTrack = null
    }

    private suspend fun playSequence(notes: List<ToneNote>, volume: Float) {
        val pcm = synthesizePcm(notes, volume)
        if (pcm.isEmpty()) return

        val byteSize = pcm.size * 2
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteSize.coerceAtLeast(1024))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return

        try {
            val written = track.write(pcm, 0, pcm.size)
            if (written <= 0) {
                track.release()
                return
            }
            synchronized(lock) {
                stopActiveTrackLocked()
                activeTrack = track
            }
            track.play()
            val totalDurationMs = (pcm.size * 1000L / SAMPLE_RATE) + 40L
            delay(totalDurationMs)
        } catch (_: Throwable) {
            // Safe no-op in headless/unit-test environments
        } finally {
            synchronized(lock) {
                if (activeTrack === track) {
                    stopActiveTrackLocked()
                } else {
                    runCatching { track.release() }
                }
            }
        }
    }

    private fun synthesizePcm(notes: List<ToneNote>, volume: Float): ShortArray {
        val totalSamples = notes.sumOf { ((it.durationMs + it.gapAfterMs) * SAMPLE_RATE) / 1000 }
        if (totalSamples <= 0) return ShortArray(0)
        val out = ShortArray(totalSamples)
        var cursor = 0
        val masterGain = (volume.coerceIn(0f, 1f) * 0.55f).toDouble()

        for (note in notes) {
            val noteSamples = (note.durationMs * SAMPLE_RATE) / 1000
            val gapSamples = (note.gapAfterMs * SAMPLE_RATE) / 1000
            val attackSamples = (noteSamples * 0.14).toInt().coerceAtLeast(1)
            val releaseStart = (noteSamples * 0.55).toInt().coerceAtLeast(attackSamples)
            for (i in 0 until noteSamples) {
                if (cursor + i >= out.size) break
                val t = i.toDouble() / SAMPLE_RATE
                val env = when {
                    i < attackSamples -> i.toDouble() / attackSamples
                    i >= releaseStart -> {
                        val rem = (noteSamples - i).toDouble() / (noteSamples - releaseStart).coerceAtLeast(1)
                        rem * rem
                    }
                    else -> 1.0
                }
                // Warm sine + gentle octave harmonic for soft marimba/kalimba feel
                val fundamental = sin(2.0 * PI * note.freqHz * t)
                val harmonic = 0.18 * sin(2.0 * PI * (note.freqHz * 2.0) * t)
                val sample = (fundamental + harmonic) * env * note.amplitude * masterGain
                out[cursor + i] = (sample * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            cursor += noteSamples + gapSamples
        }
        return out
    }

    private fun notesFor(effect: PenguinSoundEffect): List<ToneNote> = when (effect) {
        PenguinSoundEffect.GREETING -> listOf(
            ToneNote(523.25, 85, 18, 0.42), // C5
            ToneNote(659.25, 95, 18, 0.45), // E5
            ToneNote(783.99, 140, 10, 0.48) // G5
        )
        PenguinSoundEffect.HAPPY -> listOf(
            ToneNote(659.25, 75, 16, 0.42), // E5
            ToneNote(783.99, 75, 16, 0.45), // G5
            ToneNote(1046.50, 140, 10, 0.48) // C6
        )
        PenguinSoundEffect.PET -> listOf(
            ToneNote(440.00, 80, 15, 0.36), // A4
            ToneNote(523.25, 90, 15, 0.38), // C5
            ToneNote(659.25, 125, 10, 0.36) // E5
        )
        PenguinSoundEffect.EAT_FISH -> listOf(
            ToneNote(392.00, 60, 28, 0.42), // G4 nibble
            ToneNote(493.88, 60, 28, 0.44), // B4 nibble
            ToneNote(587.33, 80, 18, 0.46), // D5 swallow
            ToneNote(783.99, 130, 10, 0.46) // G5 happy
        )
        PenguinSoundEffect.WAKE_UP -> listOf(
            ToneNote(523.25, 85, 18, 0.38),
            ToneNote(587.33, 85, 18, 0.40),
            ToneNote(659.25, 95, 18, 0.42),
            ToneNote(783.99, 150, 10, 0.44)
        )
        PenguinSoundEffect.SLEEP -> listOf(
            ToneNote(440.00, 120, 30, 0.28),
            ToneNote(392.00, 135, 30, 0.26),
            ToneNote(329.63, 190, 10, 0.24)
        )
        PenguinSoundEffect.STREAK_CELEBRATION -> listOf(
            ToneNote(523.25, 85, 15, 0.46),
            ToneNote(659.25, 85, 15, 0.48),
            ToneNote(783.99, 95, 15, 0.50),
            ToneNote(1046.50, 190, 10, 0.54)
        )
        PenguinSoundEffect.UNLOCK_ACCESSORY -> listOf(
            ToneNote(659.25, 75, 14, 0.44),
            ToneNote(830.61, 75, 14, 0.46),
            ToneNote(987.77, 85, 14, 0.48),
            ToneNote(1318.51, 165, 10, 0.50)
        )
        PenguinSoundEffect.SAD_GENTLE -> listOf(
            ToneNote(392.00, 130, 25, 0.30),
            ToneNote(349.23, 180, 10, 0.28)
        )
    }
}
