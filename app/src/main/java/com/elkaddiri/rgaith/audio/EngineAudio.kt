package com.elkaddiri.rgaith.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural desert V8 engine audio synthesizer (no external audio assets required).
 * Generates rumble harmonics, nitro whine, and water splash noise in a background thread.
 */
class EngineAudio {
    @Volatile private var running = false
    @Volatile private var rpmNorm = 0.2f
    @Volatile private var boosting = false
    @Volatile private var inWater = false
    @Volatile private var muted = false

    // One-shot sparkling gem chime synthesized cleanly on the audio thread
    @Volatile private var chimeTrigger = 0
    @Volatile private var chimeBaseFreq = 880.0

    private var thread: Thread? = null

    fun setParams(speedNorm: Float, isBoosting: Boolean, isInWater: Boolean, isActive: Boolean) {
        rpmNorm = if (isActive) speedNorm.coerceIn(0f, 1.3f) else 0.08f
        boosting = isBoosting && isActive
        inWater = isInWater && isActive
    }

    fun playGemChime(tierOrdinal: Int) {
        // Ascending musical pentatonic scale from Copper up to Royal Pure Diamond
        chimeBaseFreq = when (tierOrdinal) {
            0 -> 587.33 // D5 Copper
            1 -> 659.25 // E5 Silver
            2 -> 783.99 // G5 Gold
            3 -> 880.00 // A5 Emerald
            4 -> 987.77 // B5 Sapphire
            5 -> 1174.66 // D6 Ruby
            else -> 1318.51 // E6 Royal Diamond
        }
        chimeTrigger++
    }

    fun toggleMute(): Boolean {
        muted = !muted
        return muted
    }

    fun isMuted(): Boolean = muted

    fun start() {
        if (running) return
        running = true
        thread = Thread({
            val sampleRate = 22050
            val bufSamples = 1024
            val minBytes = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(bufSamples * 2)

            var track: AudioTrack? = null
            try {
                val builtTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track = builtTrack

                val pcm = ShortArray(bufSamples)
                val rng = Random(7)
                var phase = 0.0
                var boostPhase = 0.0
                var lastChimeTrigger = chimeTrigger
                var chimeSamplesLeft = 0
                var chimeTotalSamples = 1
                var chimePhase1 = 0.0
                var chimePhase2 = 0.0
                var chimeFreq = 880.0

                builtTrack.play()
                while (running) {
                    if (muted) {
                        pcm.fill(0)
                        val wr = builtTrack.write(pcm, 0, pcm.size)
                        if (wr <= 0) Thread.sleep(20)
                        continue
                    }
                    if (chimeTrigger != lastChimeTrigger) {
                        lastChimeTrigger = chimeTrigger
                        chimeFreq = chimeBaseFreq
                        chimeTotalSamples = (sampleRate * 0.28).toInt()
                        chimeSamplesLeft = chimeTotalSamples
                        chimePhase1 = 0.0
                        chimePhase2 = 0.0
                    }

                    val baseFreq = 46.0 + rpmNorm * 92.0 + if (boosting) 28.0 else 0.0
                    val step = (2.0 * PI * baseFreq) / sampleRate
                    val boostStep = (2.0 * PI * (420.0 + rpmNorm * 320.0)) / sampleRate
                    val vol = 0.16 + rpmNorm * 0.14 + if (boosting) 0.08 else 0.0

                    for (i in pcm.indices) {
                        phase += step
                        boostPhase += boostStep
                        val fundamental = sin(phase)
                        val harmonic2 = sin(phase * 2.0) * 0.45
                        val harmonic3 = sin(phase * 3.0) * 0.28
                        val rumble = (rng.nextDouble() - 0.5) * 0.14
                        var sample = (fundamental + harmonic2 + harmonic3 + rumble) * vol
                        if (boosting) {
                            sample += sin(boostPhase) * 0.075
                        }
                        if (inWater) {
                            sample += (rng.nextDouble() - 0.5) * 0.16
                        }
                        if (chimeSamplesLeft > 0) {
                            val env = chimeSamplesLeft.toDouble() / chimeTotalSamples.toDouble()
                            val env2 = env * env
                            val fMult = if (env < 0.62) 1.5 else 1.0 // Sparkling fifth arpeggio!
                            chimePhase1 += (2.0 * PI * chimeFreq * fMult) / sampleRate
                            chimePhase2 += (2.0 * PI * chimeFreq * fMult * 2.0) / sampleRate
                            sample += (sin(chimePhase1) * 0.28 + sin(chimePhase2) * 0.11) * env2
                            chimeSamplesLeft--
                        }
                        pcm[i] = (sample.coerceIn(-0.9, 0.9) * 32767.0).toInt().toShort()
                    }
                    val wr = builtTrack.write(pcm, 0, pcm.size)
                    if (wr <= 0) Thread.sleep(20)
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    track?.stop()
                    track?.release()
                } catch (_: Throwable) {
                }
            }
        }, "RgaithAudio").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        thread?.join(250)
        thread = null
    }
}
