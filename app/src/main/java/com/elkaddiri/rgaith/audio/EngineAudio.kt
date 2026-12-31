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
    @Volatile private var drifting = false
    @Volatile private var muted = false

    // One-shot sparkling gem chime synthesized cleanly on the audio thread
    @Volatile private var chimeTrigger = 0
    @Volatile private var chimeBaseFreq = 880.0

    // One-shot countdown beep, gear shift flutter & landing/crash thud
    @Volatile private var beepTrigger = 0
    @Volatile private var beepIsGo = false
    @Volatile private var shiftTrigger = 0
    @Volatile private var thudTrigger = 0
    @Volatile private var thudStrength = 0.5f

    private var thread: Thread? = null

    fun setParams(
        speedNorm: Float,
        isBoosting: Boolean,
        isInWater: Boolean,
        isActive: Boolean,
        isDrifting: Boolean = false
    ) {
        rpmNorm = if (isActive) speedNorm.coerceIn(0f, 1.3f) else 0.08f
        boosting = isBoosting && isActive
        inWater = isInWater && isActive
        drifting = isDrifting && isActive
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

    fun playCountdownTone(isGo: Boolean) {
        beepIsGo = isGo
        beepTrigger++
    }

    fun playGearShift() {
        shiftTrigger++
    }

    fun playThud(strength: Float = 0.6f) {
        thudStrength = strength.coerceIn(0.2f, 1.0f)
        thudTrigger++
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
                var skidPhase = 0.0

                var lastChimeTrigger = chimeTrigger
                var chimeSamplesLeft = 0
                var chimeTotalSamples = 1
                var chimePhase1 = 0.0
                var chimePhase2 = 0.0
                var chimeFreq = 880.0

                var lastBeepTrigger = beepTrigger
                var beepSamplesLeft = 0
                var beepTotalSamples = 1
                var beepPhase = 0.0
                var beepFreq = 587.33

                var lastShiftTrigger = shiftTrigger
                var shiftSamplesLeft = 0
                var shiftTotalSamples = 1
                var shiftPhase = 0.0

                var lastThudTrigger = thudTrigger
                var thudSamplesLeft = 0
                var thudTotalSamples = 1
                var thudPhase = 0.0
                var thudAmp = 0.0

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
                    if (beepTrigger != lastBeepTrigger) {
                        lastBeepTrigger = beepTrigger
                        beepFreq = if (beepIsGo) 1174.66 else 587.33
                        beepTotalSamples = (sampleRate * (if (beepIsGo) 0.34 else 0.14)).toInt()
                        beepSamplesLeft = beepTotalSamples
                        beepPhase = 0.0
                    }
                    if (shiftTrigger != lastShiftTrigger) {
                        lastShiftTrigger = shiftTrigger
                        shiftTotalSamples = (sampleRate * 0.11).toInt()
                        shiftSamplesLeft = shiftTotalSamples
                        shiftPhase = 0.0
                    }
                    if (thudTrigger != lastThudTrigger) {
                        lastThudTrigger = thudTrigger
                        thudTotalSamples = (sampleRate * 0.12).toInt()
                        thudSamplesLeft = thudTotalSamples
                        thudPhase = 0.0
                        thudAmp = thudStrength.toDouble() * 0.42
                    }

                    val baseFreq = 46.0 + rpmNorm * 98.0 + if (boosting) 26.0 else 0.0
                    val step = (2.0 * PI * baseFreq) / sampleRate
                    val boostStep = (2.0 * PI * (420.0 + rpmNorm * 320.0)) / sampleRate
                    val skidStep = (2.0 * PI * (760.0 + rpmNorm * 260.0)) / sampleRate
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
                        if (drifting) {
                            skidPhase += skidStep
                            sample += sin(skidPhase) * 0.065 + (rng.nextDouble() - 0.5) * 0.12
                        }
                        if (chimeSamplesLeft > 0) {
                            val env = chimeSamplesLeft.toDouble() / chimeTotalSamples.toDouble()
                            val env2 = env * env
                            val fMult = if (env < 0.62) 1.5 else 1.0
                            chimePhase1 += (2.0 * PI * chimeFreq * fMult) / sampleRate
                            chimePhase2 += (2.0 * PI * chimeFreq * fMult * 2.0) / sampleRate
                            sample += (sin(chimePhase1) * 0.28 + sin(chimePhase2) * 0.11) * env2
                            chimeSamplesLeft--
                        }
                        if (beepSamplesLeft > 0) {
                            val env = beepSamplesLeft.toDouble() / beepTotalSamples.toDouble()
                            beepPhase += (2.0 * PI * beepFreq) / sampleRate
                            sample += (sin(beepPhase) * 0.24 + sin(beepPhase * 2.0) * 0.06) * env
                            beepSamplesLeft--
                        }
                        if (shiftSamplesLeft > 0) {
                            val env = shiftSamplesLeft.toDouble() / shiftTotalSamples.toDouble()
                            val wf = 980.0 + env * 650.0
                            shiftPhase += (2.0 * PI * wf) / sampleRate
                            sample += (sin(shiftPhase) * 0.05 + (rng.nextDouble() - 0.5) * 0.07) * env
                            shiftSamplesLeft--
                        }
                        if (thudSamplesLeft > 0) {
                            val env = thudSamplesLeft.toDouble() / thudTotalSamples.toDouble()
                            val tf = 36.0 + env * 64.0
                            thudPhase += (2.0 * PI * tf) / sampleRate
                            sample += (sin(thudPhase) + (rng.nextDouble() - 0.5) * 0.45) * thudAmp * env
                            thudSamplesLeft--
                        }
                        pcm[i] = (sample.coerceIn(-0.92, 0.92) * 32767.0).toInt().toShort()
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
