package com.aerostrike.sim.engine.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.SoundPool
import com.aerostrike.sim.core.engine.AudioEvent
import com.aerostrike.sim.core.engine.RenderSnapshot
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.core.settings.WeatherType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Hybrid studio audio engine (v7.0.0):
 *  1. SoundPool (maxStreams=16) playing 10 PCM16 WAV SFX + 16 VHF-radio DSP tactical voice callouts
 *     (Piper TTS MIT en_US-ryan-low) with cooldown & priority spacing
 *  2. Streamed MediaPlayer looping CC0 OpenGameArt adaptive music (menu / flight / combat) directly
 *     from APK FD (~near-zero RAM!) with smooth sidechain ducking during voice callouts & pause
 *  3. Continuous low-latency AudioTrack synthesizing 6 individual platform propulsion signatures,
 *     weather bed, and MIL-STD radar lock alerts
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

    // Streamed adaptive music state (guarded by musicLock)
    private val musicLock = Any()
    private var musicPlayer: MediaPlayer? = null
    private var mpPrepared = false
    private var activeMusicTrack = ""
    private var lastMusicGain = -1f
    private var combatHoldSec = 0f
    private var voDuckSec = 0f

    // SFX sample IDs
    private var sfxGun = 0; private var sfxCannon = 0; private var sfxExp = 0
    private var sfxWaterBoom = 0; private var sfxWhistle = 0; private var sfxHit = 0
    private var sfxKill = 0; private var sfxArm = 0; private var sfxGate = 0; private var sfxThunder = 0

    // Tactical AWACS / Pilot VHF radio voice callout IDs
    private var voArmed = 0; private var voSafe = 0; private var voTakeoff = 0
    private var voAirborne = 0; private var voAfterburner = 0; private var voBomb = 0
    private var voFlares = 0; private var voKill = 0; private var voGate = 0
    private var voLock = 0; private var voStall = 0; private var voPullup = 0
    private var voDamage = 0; private var voBingo = 0; private var voComplete = 0
    private var voFailed = 0

    // Voice spacing & edge-detection telemetry
    private var globalVoCd = 0f
    private val voCooldowns = HashMap<String, Float>(16)
    private var lastWorldRev = -1
    private var prevOnSurface = true
    private var prevAfterburner = false
    private var prevThreat = false
    private var prevStall = false
    private var prevHealthPct = 100f
    private var prevBatteryPct = 100f
    private var prevAmmo = 100

    private val rotorPhases = FloatArray(4)
    private var lfoPhase = 0f
    private var pinkB0 = 0f; private var pinkB1 = 0f; private var pinkB2 = 0f
    private var windLp = 0f; private var rainLp = 0f; private var alertPhase = 0f
    private var lockBeepTimer = 0f; private var alertSamplesLeft = 0; private var alertFreq = 1000f
    private var rngState = 0x12345678
    private var musicTickAccum = 0f

    @Synchronized
    fun start() {
        if (running) return
        running = true
        initSoundPool()
        resetVoiceEdgeState()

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
            running = false
            releaseSoundPool()
            return
        }

        audioTrack = track
        try {
            track.play()
        } catch (_: Throwable) {
            try { track.release() } catch (_: Throwable) {}
            audioTrack = null
            running = false
            releaseSoundPool()
            return
        }

        audioThread = Thread({
            val pcm = ShortArray(bufferSamples)
            val dt = 1f / sampleRate
            val bufDt = bufferSamples * dt
            while (running) {
                tickVoiceTimers(bufDt)
                drainEvents()
                val snap = engine.latestSnapshot
                if (snap != null) {
                    evaluateVoiceTelemetry(snap)
                }

                musicTickAccum += bufDt
                if (musicTickAccum >= 0.12f) {
                    updateMusic(snap, musicTickAccum)
                    musicTickAccum = 0f
                }

                val cfg = engine.settings
                val master = cfg.masterVolume
                val engGain = cfg.rotorVolume * master * (if (engine.paused) 0.12f else if (engine.hangarPreview) 0.22f else 1f)
                val envGain = cfg.environmentVolume * master * (if (engine.paused) 0.18f else 1f)
                val alertGain = cfg.alertsVolume * master

                val baseHz = snap?.airframe?.baseRotorHz ?: 92f
                val rpms = snap?.rotorRpm ?: DEFAULT_RPMS
                val cat = snap?.airframe?.category ?: PlatformCategory.MULTIROTOR
                val spool = snap?.engineSpool ?: 0.5f
                val transA = snap?.transitionAlpha ?: 0f
                val geRes = if (snap?.groundEffectActive == true) 1.25f else 1f
                val windSpd = snap?.windAtDrone?.length() ?: 2f
                val speed = snap?.speedMs ?: 0f
                val weather = snap?.weather ?: WeatherType.CLEAR
                val isLock = (snap?.threat?.anyLocking == true || snap?.threat?.anyEngaging == true || snap?.stalling == true) && !engine.paused && !engine.hangarPreview

                if (isLock) {
                    lockBeepTimer -= bufDt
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
                                val f = baseHz * (0.80f + spool * 1.30f)
                                rotorPhases[0] += f * dt * 2f * PI.toFloat()
                                rotorPhases[1] += (6f + speed * 2.4f) * dt * 2f * PI.toFloat()
                                if (rotorPhases[0] > 62.83f) rotorPhases[0] -= 62.83f
                                if (rotorPhases[1] > 62.83f) rotorPhases[1] -= 62.83f
                                val rumble = (sin(rotorPhases[0]) * 0.48f + sin(rotorPhases[0] * 1.5f) * 0.22f) * 0.34f
                                val clatter = (if (sin(rotorPhases[1]) > 0.72f) white * 0.22f else 0f) * (speed / 12f).coerceIn(0f, 1f)
                                rumble + clatter
                            }
                        } * engGain
                    }

                    val windCut = (0.018f + (windSpd + speed * 0.45f) * 0.0045f).coerceIn(0.015f, 0.24f)
                    windLp += (pink - windLp) * windCut
                    var envSample = windLp * (0.28f + (windSpd + speed * 0.45f) * 0.025f).coerceAtMost(1.0f)
                    if (weather == WeatherType.RAIN || weather == WeatherType.STORM) {
                        rainLp += (white - rainLp) * 0.25f
                        envSample += (white - rainLp) * (if (weather == WeatherType.STORM) 0.16f else 0.10f)
                    } else if (weather == WeatherType.SANDSTORM) envSample += windLp * 0.45f
                    envSample *= envGain * 0.45f

                    var alSample = 0f
                    if (alertSamplesLeft > 0) {
                        alertPhase += alertFreq * dt * 2f * PI.toFloat()
                        alSample = sin(alertPhase) * 0.26f * alertGain
                        alertSamplesLeft--
                    }

                    val mixed = (engineSample + envSample + alSample).coerceIn(-0.98f, 0.98f)
                    pcm[i] = (mixed * 32767f).toInt().toShort()
                }
                try {
                    track.write(pcm, 0, bufferSamples)
                } catch (_: Throwable) {
                    break
                }
            }
            try { track.stop() } catch (_: Throwable) {}
            try { track.release() } catch (_: Throwable) {}
        }, "AerostrikeAudio").apply { priority = Thread.MAX_PRIORITY - 1; start() }

        updateMusic(engine.latestSnapshot, 0f)
    }

    private fun initSoundPool() {
        releaseSoundPool()
        val sp = try {
            SoundPool.Builder()
                .setMaxStreams(16)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
        } catch (_: Throwable) {
            return
        }
        soundPool = sp
        fun loadWav(name: String): Int = runCatching {
            context.assets.openFd("audio/$name.wav").use { sp.load(it, 1) }
        }.getOrDefault(0)

        // 10 SFX assets
        sfxGun = loadWav("sfx_gun")
        sfxCannon = loadWav("sfx_cannon")
        sfxExp = loadWav("sfx_explosion")
        sfxWaterBoom = loadWav("sfx_water_boom")
        sfxWhistle = loadWav("sfx_bomb_whistle")
        sfxHit = loadWav("sfx_hit_armor")
        sfxKill = loadWav("sfx_kill")
        sfxArm = loadWav("sfx_arm")
        sfxGate = loadWav("sfx_gate")
        sfxThunder = loadWav("sfx_thunder")

        // 16 VHF-radio DSP tactical voice callouts
        voArmed = loadWav("vo_armed")
        voSafe = loadWav("vo_safe")
        voTakeoff = loadWav("vo_takeoff")
        voAirborne = loadWav("vo_airborne")
        voAfterburner = loadWav("vo_afterburner")
        voBomb = loadWav("vo_bomb")
        voFlares = loadWav("vo_flares")
        voKill = loadWav("vo_kill")
        voGate = loadWav("vo_gate")
        voLock = loadWav("vo_lock")
        voStall = loadWav("vo_stall")
        voPullup = loadWav("vo_pullup")
        voDamage = loadWav("vo_damage")
        voBingo = loadWav("vo_bingo")
        voComplete = loadWav("vo_complete")
        voFailed = loadWav("vo_failed")
    }

    private fun releaseSoundPool() {
        runCatching { soundPool?.release() }
        soundPool = null
    }

    private fun updateMusic(snap: RenderSnapshot?, dt: Float) {
        if (!running) return
        val cfg = engine.settings
        val threatActive = snap != null && (snap.threat.anyLocking || snap.threat.anyEngaging) && !engine.hangarPreview
        if (threatActive) combatHoldSec = 12f
        else if (combatHoldSec > 0f) combatHoldSec = (combatHoldSec - dt).coerceAtLeast(0f)

        val desiredTrack = when {
            cfg.musicVolume * cfg.masterVolume <= 0.01f -> ""
            engine.hangarPreview -> "music_menu"
            combatHoldSec > 0f -> "music_combat"
            else -> "music_flight"
        }

        val duck = when {
            voDuckSec > 0f -> 0.32f
            engine.paused -> 0.42f
            else -> 1.0f
        }
        val targetGain = (cfg.musicVolume * cfg.masterVolume * duck).coerceIn(0f, 1f)

        synchronized(musicLock) {
            if (!running) return
            if (desiredTrack.isEmpty()) {
                if (activeMusicTrack.isNotEmpty() || musicPlayer != null) {
                    releaseMusicLocked()
                }
                return
            }
            if (desiredTrack != activeMusicTrack || musicPlayer == null) {
                switchMusicLocked(desiredTrack, targetGain)
            } else if (mpPrepared && abs(targetGain - lastMusicGain) > 0.02f) {
                runCatching { musicPlayer?.setVolume(targetGain, targetGain) }
                lastMusicGain = targetGain
            }
        }
    }

    private fun switchMusicLocked(trackName: String, initialGain: Float) {
        releaseMusicLocked()
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            context.assets.openFd("audio/$trackName.ogg").use { afd ->
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            mp.isLooping = true
            mp.setOnErrorListener { failed, _, _ ->
                synchronized(musicLock) {
                    if (musicPlayer === failed) {
                        mpPrepared = false
                        activeMusicTrack = ""
                    }
                }
                true
            }
            mp.setOnPreparedListener { ready ->
                synchronized(musicLock) {
                    if (!running || musicPlayer !== ready) return@synchronized
                    mpPrepared = true
                    val cfg = engine.settings
                    val duck = if (voDuckSec > 0f) 0.32f else if (engine.paused) 0.42f else 1f
                    val g = (cfg.musicVolume * cfg.masterVolume * duck).coerceIn(0f, 1f)
                    runCatching {
                        ready.setVolume(g, g)
                        ready.start()
                    }
                    lastMusicGain = g
                }
            }
            musicPlayer = mp
            activeMusicTrack = trackName
            lastMusicGain = initialGain
            mpPrepared = false
            mp.prepareAsync()
        } catch (_: Throwable) {
            runCatching { mp.release() }
            musicPlayer = null
            activeMusicTrack = ""
            mpPrepared = false
        }
    }

    private fun releaseMusicLocked() {
        val old = musicPlayer
        musicPlayer = null
        mpPrepared = false
        activeMusicTrack = ""
        lastMusicGain = -1f
        if (old != null) {
            runCatching { if (old.isPlaying) old.stop() }
            runCatching { old.release() }
        }
    }

    private fun play(id: Int, vol: Float, rate: Float = 1f, priority: Int = 1) {
        if (id != 0 && vol > 0.01f) {
            runCatching {
                soundPool?.play(id, vol.coerceIn(0f, 1f), vol.coerceIn(0f, 1f), priority, 0, rate.coerceIn(0.6f, 1.4f))
            }
        }
    }

    private fun playVoice(
        id: Int,
        key: String,
        cooldownSec: Float,
        priority: Int = 2,
        force: Boolean = false
    ) {
        if (id == 0) return
        val vol = (engine.settings.voiceVolume * engine.settings.masterVolume).coerceIn(0f, 1f)
        if (vol <= 0.01f) return
        val keyCd = voCooldowns[key] ?: 0f
        if (keyCd > 0f && !force) return
        if (!force) {
            val minGap = if (priority >= 3) 0.55f else 1.75f
            if (globalVoCd > minGap) return
            if (priority < 3 && globalVoCd > 0f) return
        }
        voCooldowns[key] = cooldownSec
        globalVoCd = if (priority >= 3) 1.5f else 1.85f
        voDuckSec = 2.0f
        play(id, vol, 1.0f, priority = priority + 1)
    }

    private fun tickVoiceTimers(dt: Float) {
        if (globalVoCd > 0f) globalVoCd = (globalVoCd - dt).coerceAtLeast(0f)
        if (voDuckSec > 0f) voDuckSec = (voDuckSec - dt).coerceAtLeast(0f)
        if (voCooldowns.isNotEmpty()) {
            val it = voCooldowns.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val nv = e.value - dt
                if (nv <= 0f) it.remove() else e.setValue(nv)
            }
        }
    }

    private fun resetVoiceEdgeState() {
        prevOnSurface = true
        prevAfterburner = false
        prevThreat = false
        prevStall = false
        prevHealthPct = 100f
        prevBatteryPct = 100f
        prevAmmo = 100
        globalVoCd = 0f
        voDuckSec = 0f
        voCooldowns.clear()
    }

    private fun evaluateVoiceTelemetry(snap: RenderSnapshot) {
        if (engine.worldRevision != lastWorldRev || engine.hangarPreview) {
            lastWorldRev = engine.worldRevision
            prevOnSurface = snap.onSurface
            prevAfterburner = snap.afterburner
            prevThreat = snap.threat.anyLocking || snap.threat.anyEngaging
            prevStall = snap.stalling
            prevHealthPct = snap.healthPct
            prevBatteryPct = snap.batteryPct
            prevAmmo = snap.ammo
            return
        }
        if (engine.paused || snap.crashed) return

        val cat = snap.airframe.category
        val isAir = cat != PlatformCategory.LAND_UGV && cat != PlatformCategory.NAVAL_USV
        val threatNow = snap.threat.anyLocking || snap.threat.anyEngaging

        if (isAir && prevOnSurface && !snap.onSurface && snap.speedMs > 8f) {
            playVoice(voAirborne, "airborne", 22f, priority = 2)
        }
        if (!prevAfterburner && snap.afterburner) {
            playVoice(voAfterburner, "ab", 14f, priority = 1)
        }
        if (!prevThreat && threatNow) {
            playVoice(voLock, "lock", 9f, priority = 3)
        }
        if (isAir && !prevStall && snap.stalling) {
            playVoice(voStall, "stall", 7.5f, priority = 3)
        }
        if (isAir && !snap.onSurface && snap.aglM < 18f && snap.climbRateMs < -9.5f) {
            playVoice(voPullup, "pullup", 8f, priority = 3)
        }
        if (snap.healthPct < 40f && prevHealthPct >= 40f) {
            playVoice(voDamage, "damage", 15f, priority = 3)
        }
        if ((engine.settings.batteryDrainEnabled && snap.batteryPct < 22f && prevBatteryPct >= 22f) ||
            (snap.ammo == 0 && prevAmmo > 0)
        ) {
            playVoice(voBingo, "bingo", 20f, priority = 2)
        }

        prevOnSurface = snap.onSurface
        prevAfterburner = snap.afterburner
        prevThreat = threatNow
        prevStall = snap.stalling
        prevHealthPct = snap.healthPct
        prevBatteryPct = snap.batteryPct
        prevAmmo = snap.ammo
    }

    fun playUiClick() {
        play(sfxArm, engine.settings.uiVolume * engine.settings.masterVolume * 0.45f, 1.32f)
    }

    @Synchronized
    fun stop() {
        running = false
        val t = audioThread
        audioThread = null
        if (t != null && t !== Thread.currentThread()) {
            try { t.join(450) } catch (_: InterruptedException) {}
        }
        audioTrack = null
        synchronized(musicLock) { releaseMusicLocked() }
        releaseSoundPool()
    }

    fun release() {
        stop()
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
                AudioEvent.BombDrop -> {
                    play(sfxWhistle, cVol * 0.62f, 1.0f)
                    playVoice(voBomb, "bomb", 3.5f, priority = 1)
                }
                is AudioEvent.Explosion -> {
                    val atten = (1f / (1f + ev.distM * 0.011f)).coerceIn(0.14f, 1f)
                    play(if (ev.isWater) sfxWaterBoom else sfxExp, cVol * atten * (if (ev.isSmoke) 0.35f else 0.95f), if (ev.isSmoke) 1.25f else 0.92f)
                }
                is AudioEvent.Thunder -> play(sfxThunder, eVol * ev.strength * 0.85f, 0.9f)
                AudioEvent.HitConfirm -> play(sfxHit, cVol * 0.65f, 1.05f)
                AudioEvent.KillConfirm -> {
                    play(sfxKill, aVol * 0.72f, 1.0f)
                    playVoice(voKill, "kill", 3.2f, priority = 2)
                }
                AudioEvent.GatePass -> {
                    play(sfxGate, aVol * 0.70f, 1.0f)
                    playVoice(voGate, "gate", 4.0f, priority = 1)
                }
                is AudioEvent.ArmToggle -> {
                    play(sfxArm, aVol * 0.65f, if (ev.armed) 1.08f else 0.88f)
                    playVoice(if (ev.armed) voArmed else voSafe, "arm", 0.7f, priority = 2, force = true)
                }
                AudioEvent.TakeoffCleared -> playVoice(voTakeoff, "takeoff", 5.0f, priority = 2, force = true)
                AudioEvent.FlareDeploy -> playVoice(voFlares, "flares", 2.5f, priority = 2)
                AudioEvent.CrashImpact -> play(sfxCannon, cVol * 0.85f, 0.78f)
                AudioEvent.MissionComplete -> {
                    play(sfxGate, aVol * 0.85f, 1.15f)
                    playVoice(voComplete, "end", 3.5f, priority = 3, force = true)
                }
                AudioEvent.MissionFailed -> {
                    play(sfxArm, aVol * 0.78f, 0.65f)
                    playVoice(voFailed, "end", 3.5f, priority = 3, force = true)
                }
            }
        }
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13); x = x xor (x shr 17); x = x xor (x shl 5)
        rngState = x
        return ((x and 0xFFFF).toFloat() / 32768f) - 1f
    }

    private companion object {
        val DEFAULT_RPMS = FloatArray(4) { 0.4f }
    }
}
