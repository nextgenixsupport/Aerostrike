package com.aerostrike.sim.engine.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import com.aerostrike.sim.core.engine.AudioEvent
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.WeatherType
import kotlin.math.PI
import kotlin.math.sin

/**
 * Hybrid studio audio engine combining:
 *  1. SoundPool playing 10 high-craft 44.1 kHz PCM16 WAV SFX assets (gun, cannon, explosions, water boom, whistle, thunder, chimes)
 *  2. Continuous low-latency AudioTrack synthesizing 5 INDIVIDUAL platform propulsion signatures + weather bed + MIL-STD lock alerts!
 */
class ProceduralAudioEngine(
    private val context: Context,
    private val engine: SimulationEngine
) {
    private val sampleRate = 44100
    private val bufferSamples = 1024
    private var audioTrack: AudioTrack? = null
    private var audioThread: Thread? = null
    private var soundPool: SoundPool? = null
    @Volatile private var running = false

    private var sfxGun = 0; private var sfxCannon = 0; private var sfxExp = 0
    private var sfxWaterBoom = 0; private var sfxWhistle = 0; private var sfxHit = 0
    private var sfxKill = 0; private var sfxArm = 0; private var sfxGate = 0; private var sfxThunder = 0

    private val rotorPhases = FloatArray(4)
    private var lfoPhase = 0f
    private var pinkB0 = 0f; private var pinkB1 = 0f; private var pinkB2 = 0f
    private var windLp = 0f; private var rainLp = 0f; private var alertPhase = 0f
    private var lockBeepTimer = 0f; private var alertSamplesLeft = 0; private var alertFreq = 1000f
    private var rngState = 0x12345678

    fun start() {
        if (running) return
        running = true
        initSoundPool()

        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(bufferSamples * 4)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            running = false; return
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
                val engGain = cfg.rotorVolume * master * (if (engine.paused) 0.12f else if (engine.hangarPreview) 0.25f else 1f)
                val envGain = cfg.environmentVolume * master * (if (engine.paused) 0.18f else 1f)
                val alertGain = cfg.alertsVolume * master

                val baseHz = snap?.airframe?.baseRotorHz ?: 92f
                val rpms = snap?.rotorRpm ?: FloatArray(4) { 0.4f }
                val cat = snap?.airframe?.category ?: PlatformCategory.MULTIROTOR
                val spool = snap?.engineSpool ?: 0.5f
                val transA = snap?.transitionAlpha ?: 0f
                val geRes = if (snap?.groundEffectActive == true) 1.25f else 1f
                val windSpd = snap?.windAtDrone?.length() ?: 2f
                val speed = snap?.speedMs ?: 0f
                val weather = snap?.weather ?: WeatherType.CLEAR
                val isLock = (snap?.threat?.anyLocking == true || snap?.threat?.anyEngaging == true || snap?.stalling == true) && !engine.paused && !engine.hangarPreview

                if (isLock) {
                    lockBeepTimer -= bufferSamples * dt
                    if (lockBeepTimer <= 0f) {
                        val engaging = snap?.threat?.anyEngaging == true || snap?.stalling == true
                        alertFreq = if (engaging) 1420f else 980f
                        alertSamplesLeft = (sampleRate * (if (engaging) 0.10f else 0.14f)).toInt()
                        lockBeepTimer = if (engaging) 0.17f else 0.34f
                    }
                } else lockBeepTimer = 0f

                for (i in 0 until bufferSamples) {
                    val white = nextNoise()
                    pinkB0 = 0.99765f * pinkB0 + white * 0.099046f
                    pinkB1 = 0.96300f * pinkB1 + white * 0.2965164f
                    pinkB2 = 0.57000f * pinkB2 + white * 1.0526913f
                    val pink = (pinkB0 + pinkB1 + pinkB2 + white * 0.1848f) * 0.11f

                    lfoPhase += 1.8f * dt * 2f * PI.toFloat()
                    var engineSample = 0f
                    if (snap?.crashed != true) {
                        engineSample = when (cat) {
                            PlatformCategory.MULTIROTOR -> {
                                var s = 0f
                                val mod = 1f + 0.015f * sin(lfoPhase)
                                for (m in 0..3) {
                                    val f = baseHz * (0.62f + rpms[m] * 1.18f) * mod * (1f + m * 0.017f)
                                    rotorPhases[m] += f * dt * 2f * PI.toFloat()
                                    if (rotorPhases[m] > 62.83f) rotorPhases[m] -= 62.83f
                                    val p = rotorPhases[m]
                                    s += sin(p) * 0.50f + sin(p * 2f) * 0.26f + sin(p * 3f) * 0.12f
                                }
                                (s * 0.15f + pink * 0.16f * spool) * geRes
                            }
                            PlatformCategory.VTOL -> {
                                // Twin low-freq prop-rotor thump smoothly blending into swept turboprop cruise hiss!
                                val f = baseHz * (0.72f + spool * 0.95f) * (1f + transA * 0.28f)
                                rotorPhases[0] += f * dt * 2f * PI.toFloat()
                                rotorPhases[1] += (f * 1.015f) * dt * 2f * PI.toFloat()
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val thump = (sin(rotorPhases[0]) + sin(rotorPhases[1])) * 0.34f + sin(rotorPhases[0] * 2f) * 0.18f
                                val propRush = pink * (0.28f + transA * 0.55f) * (0.5f + spool * 0.6f)
                                thump * (1f - transA * 0.35f) * 0.38f + propRush * 0.45f
                            }
                            PlatformCategory.FIXED_WING -> {
                                // Turbine spool whine + high-speed airflow broadband rush!
                                val tf = 240f + spool * 460f
                                rotorPhases[0] += tf * dt * 2f * PI.toFloat()
                                rotorPhases[1] += (baseHz * (0.8f + spool * 1.1f)) * dt * 2f * PI.toFloat()
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val whine = sin(rotorPhases[0]) * 0.085f + sin(rotorPhases[1]) * 0.16f
                                val jetAir = pink * (0.45f + (speed / 80f) * 0.85f) * 0.45f
                                whine + jetAir
                            }
                            PlatformCategory.FIGHTER_JET -> {
                                // Deep twin-jet turbofan roar + compressor whine + afterburner crackle!
                                val fanHz = 310f + spool * 760f
                                val rumbleHz = 62f + spool * 68f
                                rotorPhases[0] += fanHz * dt * 2f * PI.toFloat()
                                rotorPhases[1] += rumbleHz * dt * 2f * PI.toFloat()
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val abBoost = if (snap?.afterburner == true) 1.55f else 1.0f
                                val whine = sin(rotorPhases[0]) * (0.09f + spool * 0.05f)
                                val sub = (sin(rotorPhases[1]) * 0.35f + sin(rotorPhases[1] * 2f) * 0.18f) * abBoost * 0.35f
                                val roar = pink * (0.58f + (speed / 180f) * 1.05f) * 0.56f * abBoost
                                val crackle = if (snap?.afterburner == true && white > 0.72f) white * 0.24f else 0f
                                whine + sub + roar + crackle
                            }
                            PlatformCategory.NAVAL_USV -> {
                                // Deep marine diesel / waterjet thrum + bow surf hiss
                                val f = baseHz * (0.85f + spool * 1.25f)
                                rotorPhases[0] += f * dt * 2f * PI.toFloat()
                                rotorPhases[1] += (f * 0.5f) * dt * 2f * PI.toFloat()
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val thrum = (sin(rotorPhases[0]) * 0.4f + sin(rotorPhases[1]) * 0.38f) * 0.30f
                                val wake = pink * (0.28f + (speed / 26f) * 0.9f) * 0.52f
                                thrum + wake
                            }
                            PlatformCategory.LAND_UGV -> {
                                // Heavy armored diesel growl + speed-scaled track clatter!
                                val f = baseHz * (0.80f + spool * 1.30f)
                                rotorPhases[0] += f * dt * 2f * PI.toFloat()
                                rotorPhases[1] += (6f + speed * 2.4f) * dt * 2f * PI.toFloat() // track link clatter cadence!
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val rumble = (sin(rotorPhases[0]) * 0.48f + sin(rotorPhases[0] * 1.5f) * 0.22f) * 0.34f
                                val clatter = (if (sin(rotorPhases[1]) > 0.72f) white * 0.22f else 0f) * (speed / 12f).coerceIn(0f, 1f)
                                rumble + clatter
                            }
                        } * engGain
                    }

                    // Weather / Wind / Surf Bed
                    val windCut = (0.018f + (windSpd + speed * 0.45f) * 0.0045f).coerceIn(0.015f, 0.24f)
                    windLp += (pink - windLp) * windCut
                    var envSample = windLp * (0.28f + (windSpd + speed * 0.45f) * 0.025f).coerceAtMost(1.0f)
                    if (weather == WeatherType.RAIN || weather == WeatherType.STORM) {
                        rainLp += (white - rainLp) * 0.25f
                        envSample += (white - rainLp) * (if (weather == WeatherType.STORM) 0.16f else 0.10f)
                    } else if (weather == WeatherType.SANDSTORM) envSample += windLp * 0.45f
                    envSample *= envGain * 0.45f

                    // MIL-STD Alert pulse
                    var alSample = 0f
                    if (alertSamplesLeft > 0) {
                        alertPhase += alertFreq * dt * 2f * PI.toFloat()
                        alSample = sin(alertPhase) * 0.26f * alertGain
                        alertSamplesLeft--
                    }

                    val mixed = (engineSample + envSample + alSample).coerceIn(-0.98f, 0.98f)
                    pcm[i] = (mixed * 32767f).toInt().toShort()
                }
                try { track.write(pcm, 0, bufferSamples) } catch (_: Throwable) { break }
            }
            try { track.stop(); track.release() } catch (_: Throwable) {}
        }, "AerostrikeAudio").apply { priority = Thread.MAX_PRIORITY - 1; start() }
    }

    private fun initSoundPool() {
        val sp = SoundPool.Builder()
            .setMaxStreams(12)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        soundPool = sp
        fun load(name: String): Int = runCatching {
            context.assets.openFd("audio/$name.wav").use { sp.load(it, 1) }
        }.getOrDefault(0)
        sfxGun = load("sfx_gun")
        sfxCannon = load("sfx_cannon")
        sfxExp = load("sfx_explosion")
        sfxWaterBoom = load("sfx_water_boom")
        sfxWhistle = load("sfx_bomb_whistle")
        sfxHit = load("sfx_hit_armor")
        sfxKill = load("sfx_kill")
        sfxArm = load("sfx_arm")
        sfxGate = load("sfx_gate")
        sfxThunder = load("sfx_thunder")
    }

    private fun play(id: Int, vol: Float, rate: Float = 1f) {
        if (id != 0 && vol > 0.01f) {
            soundPool?.play(id, vol.coerceIn(0f, 1f), vol.coerceIn(0f, 1f), 1, 0, rate.coerceIn(0.6f, 1.4f))
        }
    }

    fun playUiClick() {
        play(sfxArm, engine.settings.uiVolume * engine.settings.masterVolume * 0.45f, 1.32f)
    }

    fun stop() {
        running = false
        audioThread?.join(400)
        audioThread = null
        audioTrack = null
        soundPool?.release()
        soundPool = null
    }

    private fun drainEvents() {
        val cfg = engine.settings
        val cVol = cfg.combatVolume * cfg.masterVolume
        val aVol = cfg.alertsVolume * cfg.masterVolume
        val eVol = cfg.environmentVolume * cfg.masterVolume
        while (true) {
            val ev = engine.audioEvents.poll() ?: break
            when (ev) {
                AudioEvent.GunFire -> play(sfxGun, cVol * 0.58f, 0.94f + (rngState and 15) * 0.008f)
                AudioEvent.CannonBlast -> play(sfxCannon, cVol * 0.92f, 0.98f)
                AudioEvent.BombDrop -> play(sfxWhistle, cVol * 0.62f, 1.0f)
                is AudioEvent.Explosion -> {
                    val atten = (1f / (1f + ev.distM * 0.011f)).coerceIn(0.14f, 1f)
                    play(if (ev.isWater) sfxWaterBoom else sfxExp, cVol * atten * (if (ev.isSmoke) 0.35f else 0.95f), if (ev.isSmoke) 1.25f else 0.92f)
                }
                is AudioEvent.Thunder -> play(sfxThunder, eVol * ev.strength * 0.85f, 0.9f)
                AudioEvent.HitConfirm -> play(sfxHit, cVol * 0.65f, 1.05f)
                AudioEvent.KillConfirm -> play(sfxKill, aVol * 0.72f, 1.0f)
                AudioEvent.GatePass -> play(sfxGate, aVol * 0.70f, 1.0f)
                AudioEvent.ArmToggle -> play(sfxArm, aVol * 0.65f, 1.0f)
                AudioEvent.CrashImpact -> play(sfxCannon, cVol * 0.85f, 0.78f)
                AudioEvent.MissionComplete -> play(sfxGate, aVol * 0.85f, 1.15f)
                AudioEvent.MissionFailed -> play(sfxArm, aVol * 0.78f, 0.65f)
            }
        }
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13); x = x xor (x shr 17); x = x xor (x shl 5)
        rngState = x
        return ((x and 0xFFFF).toFloat() / 32768f) - 1f
    }
}
