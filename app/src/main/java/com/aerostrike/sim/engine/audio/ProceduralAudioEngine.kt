package com.aerostrike.sim.engine.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.aerostrike.sim.core.engine.AudioEvent
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.settings.WeatherType
import kotlin.math.PI
import kotlin.math.sin

private class Voice {
    var active = false
    var kind = 0 // 0=gun, 1=explosion, 2=whistle, 3=alert, 4=chime, 5=thunder, 6=click
    var age = 0f
    var duration = 0.5f
    var delay = 0f
    var gain = 1f
    var freq = 440f
    var phase = 0f
    var water = false
    var lpState = 0f
}

/**
 * Real-time zero-asset procedural audio synthesizer via Android AudioTrack (MODE_STREAM).
 * Generates:
 *  - 4 independent harmonic quadrotor/hexacopter blade-pass oscillators scaled continuously by RPM
 *  - Environmental wind / rain / sandstorm / coastal surf filtered noise beds
 *  - Autocannon transient bursts, Doppler bomb release whistle, speed-of-sound delayed explosions
 *  - MIL-STD-1472H radar lock / caution / advisory tones & mission chimes
 */
class ProceduralAudioEngine(
    private val engine: SimulationEngine
) {
    private val sampleRate = 44100
    private val bufferSamples = 1024
    private var audioTrack: AudioTrack? = null
    private var audioThread: Thread? = null
    @Volatile private var running = false

    private val rotorPhases = FloatArray(4)
    private var lfoPhase = 0f
    private var pinkB0 = 0f; private var pinkB1 = 0f; private var pinkB2 = 0f
    private var windLp = 0f
    private var rainLp = 0f
    private var lockBeepTimer = 0f
    private var rngState = 0x12345678

    private val maxVoices = 24
    private val voices = Array(maxVoices) { Voice() }
    private var voiceCursor = 0

    fun start() {
        if (running) return
        running = true
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(bufferSamples * 4)

        val track = try {
            AudioTrack.Builder()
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
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            running = false
            return
        }

        audioTrack = track
        track.play()

        audioThread = Thread({
            val pcm = ShortArray(bufferSamples)
            val dt = 1f / sampleRate
            while (running) {
                drainEvents()
                val snap = engine.latestSnapshot
                val cfg = engine.settings
                val master = cfg.masterVolume
                val rotorGain = cfg.rotorVolume * master * (if (engine.paused) 0.12f else if (engine.hangarPreview) 0.25f else 1f)
                val envGain = cfg.environmentVolume * master * (if (engine.paused) 0.18f else 1f)
                val combatGain = cfg.combatVolume * master
                val alertGain = cfg.alertsVolume * master

                val baseHz = snap?.airframe?.baseRotorHz ?: 92f
                val rpms = snap?.rotorRpm ?: FloatArray(4) { 0.4f }
                val geRes = if (snap?.groundEffectActive == true) 1.28f else 1f
                val windSpeed = snap?.windAtDrone?.length() ?: 2f
                val droneSpeed = snap?.speedMs ?: 0f
                val weather = snap?.weather ?: WeatherType.CLEAR
                val isLocking = (snap?.threat?.anyLocking == true || snap?.threat?.anyEngaging == true) && !engine.paused && !engine.hangarPreview

                if (isLocking) {
                    lockBeepTimer -= bufferSamples * dt
                    if (lockBeepTimer <= 0f) {
                        val engaging = snap?.threat?.anyEngaging == true
                        spawnVoice(3, if (engaging) 0.11f else 0.16f, 0f, if (engaging) 0.60f else 0.42f, if (engaging) 1380f else 980f)
                        lockBeepTimer = if (engaging) 0.18f else 0.36f
                    }
                } else {
                    lockBeepTimer = 0f
                }

                for (i in 0 until bufferSamples) {
                    val white = nextNoise()

                    // Pink noise approximation
                    pinkB0 = 0.99765f * pinkB0 + white * 0.099046f
                    pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                    pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                    val pink = (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.11f

                    // 1. Quadrotor / Hex harmonic synthesis scaled per individual motor RPM
                    var rotorSample = 0f
                    lfoPhase += 1.5f * dt * (2f * PI.toFloat())
                    val rpmMod = 1f + 0.015f * sin(lfoPhase)
                    if (snap?.crashed != true) {
                        for (m in 0..3) {
                            val freq = baseHz * (0.62f + rpms[m] * 1.18f) * rpmMod * (1f + m * 0.017f)
                            rotorPhases[m] += (freq * dt * 2f * PI.toFloat())
                            if (rotorPhases[m] > 62.8318f) rotorPhases[m] -= 62.8318f
                            val p = rotorPhases[m]
                            // Fundamental + 2nd & 3rd blade-pass harmonics
                            rotorSample += (sin(p) * 0.50f + sin(p * 2f) * 0.28f + sin(p * 3f) * 0.12f)
                        }
                        rotorSample = (rotorSample * 0.14f + pink * 0.18f * ((rpms[0] + rpms[2]) * 0.5f)) * geRes * rotorGain
                    }

                    // 2. Environmental Wind / Rain / Sandstorm bed
                    val windCut = (0.018f + (windSpeed + droneSpeed * 0.45f) * 0.0045f).coerceIn(0.015f, 0.24f)
                    windLp += (pink - windLp) * windCut
                    var envSample = windLp * (0.28f + (windSpeed + droneSpeed * 0.5f) * 0.03f).coerceAtMost(1.0f)
                    if (weather == WeatherType.RAIN || weather == WeatherType.STORM) {
                        rainLp += (white - rainLp) * 0.25f
                        envSample += (white - rainLp) * (if (weather == WeatherType.STORM) 0.16f else 0.10f)
                    } else if (weather == WeatherType.SANDSTORM) {
                        envSample += windLp * 0.45f
                    }
                    envSample *= envGain * 0.45f

                    // 3. Mixed combat / alert / SFX voices
                    var fxSample = 0f
                    for (v in voices) {
                        if (!v.active) continue
                        if (v.delay > 0f) {
                            v.delay -= dt
                            continue
                        }
                        v.age += dt
                        if (v.age >= v.duration) {
                            v.active = false
                            continue
                        }
                        val normT = v.age / v.duration
                        val env = (1f - normT)
                        when (v.kind) {
                            0 -> { // Autocannon burst transient
                                v.phase += 190f * (1f - normT * 0.6f) * dt * 2f * PI.toFloat()
                                val body = sin(v.phase) * env * env * 0.55f
                                val crack = white * env * env * env * 0.85f
                                fxSample += (body + crack) * v.gain * combatGain
                            }
                            1 -> { // Explosion layered sub + rumble + crackle (or water geyser)
                                val f = if (v.water) 95f else 68f * (1f - normT * 0.7f) + 22f
                                v.phase += f * dt * 2f * PI.toFloat()
                                v.lpState += (white - v.lpState) * (if (v.water) 0.16f else 0.04f + (1f - normT) * 0.08f)
                                val sub = sin(v.phase) * (1f - normT) * (if (v.water) 0.25f else 0.72f)
                                fxSample += (sub + v.lpState * 0.95f) * env * v.gain * combatGain
                            }
                            2 -> { // Bomb release downward Doppler whistle
                                val f = 820f - normT * 460f
                                v.phase += f * dt * 2f * PI.toFloat()
                                val attack = (normT * 10f).coerceAtMost(1f)
                                fxSample += sin(v.phase) * attack * env * 0.22f * combatGain
                            }
                            3 -> { // MIL-STD-1472H alert pulse (smooth attack to prevent startle)
                                v.phase += v.freq * dt * 2f * PI.toFloat()
                                val ramp = (v.age / 0.015f).coerceAtMost(1f) * ((v.duration - v.age) / 0.02f).coerceAtMost(1f)
                                fxSample += sin(v.phase) * ramp * v.gain * alertGain
                            }
                            4 -> { // Positive chime / kill / gate / mission complete
                                val f = v.freq * (if (normT > 0.45f) 1.25f else 1f)
                                v.phase += f * dt * 2f * PI.toFloat()
                                val ramp = (v.age / 0.01f).coerceAtMost(1f) * env
                                fxSample += sin(v.phase) * ramp * v.gain * alertGain
                            }
                            5 -> { // Distant thunder roll
                                v.lpState += (pink - v.lpState) * 0.025f
                                fxSample += v.lpState * 2.4f * env * v.gain * envGain
                            }
                            6 -> { // Subtle UI / ARM click
                                v.phase += v.freq * dt * 2f * PI.toFloat()
                                fxSample += sin(v.phase) * env * env * v.gain * cfg.uiVolume * master
                            }
                        }
                    }

                    val mixed = (rotorSample + envSample + fxSample).coerceIn(-0.98f, 0.98f)
                    pcm[i] = (mixed * 32767f).toInt().toShort()
                }

                try {
                    track.write(pcm, 0, bufferSamples)
                } catch (_: Throwable) {
                    break
                }
            }
            try {
                track.stop()
                track.release()
            } catch (_: Throwable) {}
        }, "AerostrikeAudio").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }
    }

    fun playUiClick() {
        spawnVoice(6, 0.045f, 0f, 0.45f, 1180f)
    }

    fun stop() {
        running = false
        audioThread?.join(400)
        audioThread = null
        audioTrack = null
    }

    private fun drainEvents() {
        while (true) {
            val ev = engine.audioEvents.poll() ?: break
            when (ev) {
                AudioEvent.GunFire -> spawnVoice(0, 0.075f, 0f, 0.42f, 190f)
                AudioEvent.BombDrop -> spawnVoice(2, 1.35f, 0f, 0.35f, 820f)
                is AudioEvent.Explosion -> {
                    val atten = (1f / (1f + ev.distM * 0.012f)).coerceIn(0.12f, 1f)
                    val delay = (ev.distM / 343f).coerceIn(0f, 1.8f)
                    spawnVoice(1, if (ev.isSmoke) 0.65f else 1.45f, delay, atten * (if (ev.isSmoke) 0.35f else 0.95f), 68f, ev.isWater)
                }
                is AudioEvent.Thunder -> spawnVoice(5, 2.8f, ev.delaySec, ev.strength, 60f)
                AudioEvent.HitConfirm -> spawnVoice(6, 0.05f, 0f, 0.55f, 1820f)
                AudioEvent.KillConfirm -> spawnVoice(4, 0.24f, 0f, 0.48f, 760f)
                AudioEvent.GatePass -> spawnVoice(4, 0.26f, 0f, 0.46f, 620f)
                AudioEvent.ArmToggle -> spawnVoice(3, 0.09f, 0f, 0.42f, 1060f)
                AudioEvent.CrashImpact -> spawnVoice(1, 0.55f, 0f, 0.68f, 85f)
                AudioEvent.MissionComplete -> spawnVoice(4, 0.55f, 0f, 0.52f, 660f)
                AudioEvent.MissionFailed -> spawnVoice(3, 0.48f, 0f, 0.50f, 340f)
            }
        }
    }

    private fun spawnVoice(kind: Int, duration: Float, delay: Float, gain: Float, freq: Float, water: Boolean = false) {
        val v = voices[voiceCursor]
        voiceCursor = (voiceCursor + 1) % maxVoices
        v.active = true
        v.kind = kind
        v.age = 0f
        v.duration = duration
        v.delay = delay
        v.gain = gain
        v.freq = freq
        v.phase = 0f
        v.water = water
        v.lpState = 0f
    }

    private fun nextNoise(): Float {
        // Xorshift32 fast PRNG for lock-free audio thread
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x shr 17)
        x = x xor (x shl 5)
        rngState = x
        return ((x and 0xFFFF).toFloat() / 32768f) - 1f
    }
}
