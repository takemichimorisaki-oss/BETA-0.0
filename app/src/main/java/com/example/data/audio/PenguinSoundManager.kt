package com.example.data.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.util.Log
import com.example.R
import com.example.model.PenguinSoundEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val TAG = "PenguinSoundManager"
private const val SAMPLE_RATE = 22_050
private const val MIN_SOUND_GAP_MS = 140L

private data class BabyChirpTone(
    val startHz: Double,
    val endHz: Double,
    val durationMs: Int,
    val gapAfterMs: Int = 45,
    val vibratoHz: Double = 18.0,
    val vibratoDepthHz: Double = 65.0,
    val amplitude: Double = 0.65
)

class PenguinSoundManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private var soundPool: SoundPool? = null
    private val loadedSoundIds = mutableMapOf<Int, Int>()
    private val readySampleIds = mutableSetOf<Int>()
    private var activeStreamId: Int = 0
    private var activeJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var lastPlayAtMs: Long = 0L

    init {
        initSoundPool()
    }

    private fun initSoundPool() {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) {
                    synchronized(lock) {
                        readySampleIds.add(sampleId)
                    }
                }
            }
            val petId = pool.load(appContext, R.raw.penguin_pet_chirp, 1)
            val eatId = pool.load(appContext, R.raw.penguin_eat_happy, 1)
            val callId = pool.load(appContext, R.raw.penguin_baby_call, 1)
            synchronized(lock) {
                soundPool = pool
                loadedSoundIds[R.raw.penguin_pet_chirp] = petId
                loadedSoundIds[R.raw.penguin_eat_happy] = eatId
                loadedSoundIds[R.raw.penguin_baby_call] = callId
            }
        }.onFailure { err ->
            Log.w(TAG, "SoundPool no disponible en este entorno; usando respaldo sintetizado.", err)
        }
    }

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
            stopPlaybackLocked()

            val clampedVolume = volume.coerceIn(0f, 1f)
            val rawRes = rawResourceFor(effect)
            val pool = soundPool
            val sampleId = rawRes?.let { loadedSoundIds[it] }
            if (pool != null && sampleId != null && sampleId in readySampleIds) {
                val streamId = runCatching {
                    pool.play(sampleId, clampedVolume, clampedVolume, 1, 0, rateFor(effect))
                }.getOrDefault(0)
                if (streamId != 0) {
                    activeStreamId = streamId
                    return
                }
            }

            // Fallback sintético agudo de cría de pingüino si SoundPool aún está cargando o no está disponible
            activeJob = scope.launch {
                playSynthesizedChirps(chirpsFor(effect), clampedVolume)
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            stopPlaybackLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            stopPlaybackLocked()
            runCatching { soundPool?.release() }
            soundPool = null
            loadedSoundIds.clear()
            readySampleIds.clear()
        }
        scope.cancel()
    }

    private fun stopPlaybackLocked() {
        activeJob?.cancel()
        activeJob = null
        if (activeStreamId != 0) {
            runCatching { soundPool?.stop(activeStreamId) }
            activeStreamId = 0
        }
        stopActiveTrackLocked()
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

    private fun rawResourceFor(effect: PenguinSoundEffect): Int? = when (effect) {
        PenguinSoundEffect.PET -> R.raw.penguin_pet_chirp
        PenguinSoundEffect.EAT_FISH -> R.raw.penguin_eat_happy
        PenguinSoundEffect.GREETING,
        PenguinSoundEffect.BABY_CALL,
        PenguinSoundEffect.HAPPY,
        PenguinSoundEffect.WAKE_UP,
        PenguinSoundEffect.STREAK_CELEBRATION,
        PenguinSoundEffect.UNLOCK_ACCESSORY -> R.raw.penguin_baby_call
        PenguinSoundEffect.SLEEP,
        PenguinSoundEffect.SAD_GENTLE -> R.raw.penguin_pet_chirp
    }

    private fun rateFor(effect: PenguinSoundEffect): Float = when (effect) {
        PenguinSoundEffect.SLEEP -> 0.78f
        PenguinSoundEffect.SAD_GENTLE -> 0.85f
        PenguinSoundEffect.STREAK_CELEBRATION -> 1.12f
        PenguinSoundEffect.UNLOCK_ACCESSORY -> 1.08f
        PenguinSoundEffect.HAPPY -> 1.05f
        else -> 1.0f
    }

    private suspend fun playSynthesizedChirps(chirps: List<BabyChirpTone>, volume: Float) {
        val pcm = synthesizeBabyChirpPcm(chirps, volume)
        if (pcm.isEmpty()) return

        val byteSize = pcm.size * 2
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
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
                .setBufferSizeInBytes(byteSize.coerceAtLeast(2048))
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
            val totalDurationMs = (pcm.size * 1000L / SAMPLE_RATE) + 50L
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

    private fun synthesizeBabyChirpPcm(chirps: List<BabyChirpTone>, volume: Float): ShortArray {
        val totalSamples = chirps.sumOf { ((it.durationMs + it.gapAfterMs) * SAMPLE_RATE) / 1000 }
        if (totalSamples <= 0) return ShortArray(0)
        val out = ShortArray(totalSamples)
        var cursor = 0
        val masterGain = (volume.coerceIn(0f, 1f) * 0.72f).toDouble()

        for (chirp in chirps) {
            val n = (chirp.durationMs * SAMPLE_RATE) / 1000
            val gap = (chirp.gapAfterMs * SAMPLE_RATE) / 1000
            var phase = 0.0
            for (i in 0 until n) {
                if (cursor + i >= out.size) break
                val t = i.toDouble() / SAMPLE_RATE
                val u = i.toDouble() / (n - 1).coerceAtLeast(1)
                val baseF = chirp.startHz + (chirp.endHz - chirp.startHz) * u.pow(0.75)
                val freq = baseF + chirp.vibratoDepthHz * sin(2.0 * PI * chirp.vibratoHz * t)
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val attack = (u / 0.14).coerceAtMost(1.0)
                val release = ((1.0 - u) / 0.28).coerceAtMost(1.0).pow(1.15)
                val env = attack * release
                val wave = 0.78 * sin(phase) + 0.16 * sin(2.0 * phase) + 0.06 * sin(3.0 * phase)
                val sample = wave * env * chirp.amplitude * masterGain
                out[cursor + i] = (sample * Short.MAX_VALUE).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
            }
            cursor += n + gap
        }
        return out
    }

    private fun chirpsFor(effect: PenguinSoundEffect): List<BabyChirpTone> = when (effect) {
        PenguinSoundEffect.PET -> listOf(
            BabyChirpTone(1750.0, 2320.0, 160, 50, 16.0, 55.0, 0.68),
            BabyChirpTone(1950.0, 2480.0, 140, 20, 18.0, 60.0, 0.56)
        )
        PenguinSoundEffect.EAT_FISH -> listOf(
            BabyChirpTone(1450.0, 1980.0, 110, 45, 20.0, 65.0, 0.64),
            BabyChirpTone(1680.0, 2300.0, 110, 45, 20.0, 70.0, 0.68),
            BabyChirpTone(1950.0, 2720.0, 180, 20, 16.0, 80.0, 0.72)
        )
        PenguinSoundEffect.GREETING,
        PenguinSoundEffect.BABY_CALL,
        PenguinSoundEffect.HAPPY,
        PenguinSoundEffect.WAKE_UP,
        PenguinSoundEffect.STREAK_CELEBRATION,
        PenguinSoundEffect.UNLOCK_ACCESSORY -> listOf(
            BabyChirpTone(1980.0, 2760.0, 105, 65, 22.0, 85.0, 0.72),
            BabyChirpTone(2060.0, 2880.0, 105, 65, 22.0, 90.0, 0.74),
            BabyChirpTone(2160.0, 3040.0, 125, 20, 20.0, 95.0, 0.76)
        )
        PenguinSoundEffect.SLEEP -> listOf(
            BabyChirpTone(1420.0, 1180.0, 170, 50, 10.0, 25.0, 0.42),
            BabyChirpTone(1260.0, 1020.0, 190, 20, 8.0, 20.0, 0.36)
        )
        PenguinSoundEffect.SAD_GENTLE -> listOf(
            BabyChirpTone(1620.0, 1340.0, 165, 55, 12.0, 30.0, 0.48),
            BabyChirpTone(1480.0, 1220.0, 190, 20, 10.0, 25.0, 0.44)
        )
    }
}
