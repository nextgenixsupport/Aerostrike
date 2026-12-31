package com.aerostrike.sim

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.aerostrike.sim.core.engine.RenderSnapshot
import com.aerostrike.sim.core.engine.SimulationEngine
import com.aerostrike.sim.core.modes.DebriefResult
import com.aerostrike.sim.core.modes.MissionCatalog
import com.aerostrike.sim.core.modes.MissionSpec
import com.aerostrike.sim.core.modes.PlayModeCategory
import com.aerostrike.sim.core.settings.AirframeType
import com.aerostrike.sim.core.settings.BiomeType
import com.aerostrike.sim.core.settings.InputScheme
import com.aerostrike.sim.core.settings.TimeOfDayPreset
import com.aerostrike.sim.core.settings.WeatherType
import com.aerostrike.sim.engine.audio.ProceduralAudioEngine
import com.aerostrike.sim.engine.gl.AerostrikeRenderer
import com.aerostrike.sim.engine.haptics.HapticsEngine
import com.aerostrike.sim.engine.input.GyroInputProvider
import com.aerostrike.sim.engine.storage.SettingsStore
import com.aerostrike.sim.ui.hud.CockpitHud
import com.aerostrike.sim.ui.screens.BriefingScreen
import com.aerostrike.sim.ui.screens.DebriefOverlay
import com.aerostrike.sim.ui.screens.HangarScreen
import com.aerostrike.sim.ui.screens.MainMenuScreen
import com.aerostrike.sim.ui.screens.PauseOverlay
import com.aerostrike.sim.ui.screens.SandboxDrawer
import com.aerostrike.sim.ui.screens.SettingsScreen
import androidx.activity.compose.BackHandler
import com.aerostrike.sim.core.settings.PlatformCategory
import com.aerostrike.sim.ui.theme.AerostrikeTheme
import kotlinx.coroutines.delay

private enum class AppScreen {
    MENU,
    HANGAR,
    MISSIONS_BRIEFING,
    TRAINING_BRIEFING,
    SETTINGS,
    FLIGHT
}

class MainActivity : ComponentActivity() {

    private lateinit var store: SettingsStore
    private lateinit var engine: SimulationEngine
    private lateinit var renderer: AerostrikeRenderer
    private lateinit var audio: ProceduralAudioEngine
    private lateinit var haptics: HapticsEngine
    private lateinit var gyro: GyroInputProvider
    private var glView: GLSurfaceView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        store = SettingsStore(this)
        val initialSettings = store.loadSettings()
        engine = SimulationEngine(initialSettings)
        renderer = AerostrikeRenderer(this, engine)
        audio = ProceduralAudioEngine(this, engine)
        haptics = HapticsEngine(this, engine)
        gyro = GyroInputProvider(this)

        setContent {
            var settings by remember { mutableStateOf(initialSettings) }
            var screen by remember { mutableStateOf(AppScreen.MENU) }
            var prevScreenBeforeSettings by remember { mutableStateOf(AppScreen.MENU) }
            var selectedBiome by remember { mutableStateOf(BiomeType.COAST) }
            var selectedAirframe by remember { mutableStateOf(AirframeType.RECON_QUAD) }
            var selectedWeather by remember { mutableStateOf(WeatherType.CLEAR) }
            var selectedTime by remember { mutableStateOf(TimeOfDayPreset.NOON) }
            var selectedMission by remember { mutableStateOf(MissionCatalog.missions.first()) }
            var selectedTraining by remember { mutableStateOf(MissionCatalog.trainingDrills.first()) }

            var hudSnap by remember { mutableStateOf<RenderSnapshot?>(engine.latestSnapshot) }
            var paused by remember { mutableStateOf(false) }
            var showSandbox by remember { mutableStateOf(false) }
            var debrief by remember { mutableStateOf<DebriefResult?>(null) }
            var starVersion by remember { mutableStateOf(0) }
            var sortieId by remember { mutableStateOf(0) }

            // Poll immutable snapshot (~30 Hz) and drain hardware vibration waveforms
            LaunchedEffect(Unit) {
                while (true) {
                    hudSnap = engine.latestSnapshot
                    haptics.pollEvents()
                    val done = engine.completedDebrief
                    if (done != null && debrief == null && screen == AppScreen.FLIGHT) {
                        debrief = done
                        if (done.victory) {
                            store.saveStarsIfBetter(done.specId, done.stars)
                            starVersion++
                        }
                    }
                    delay(32L)
                }
            }

            fun applySettings(updated: com.aerostrike.sim.core.settings.SimSettings) {
                val c = updated.clamped()
                settings = c
                engine.settings = c
                store.saveSettings(c)
                if (c.inputScheme != InputScheme.VIRTUAL_STICKS && screen == AppScreen.FLIGHT) gyro.start()
                else gyro.stop()
            }

            fun launchSpec(spec: MissionSpec) {
                audio.playUiClick()
                debrief = null
                paused = false
                showSandbox = false
                sortieId++
                // If an incompatible surface vehicle was somehow selected for an air gate drill, use quad safely
                val effectiveAirframe = if (
                    spec.requiresAirPlatform &&
                    (selectedAirframe.category == PlatformCategory.NAVAL_USV || selectedAirframe.category == PlatformCategory.LAND_UGV)
                ) {
                    selectedAirframe = AirframeType.RECON_QUAD
                    AirframeType.RECON_QUAD
                } else selectedAirframe
                engine.loadMission(spec, effectiveAirframe, hangarMode = false)
                if (settings.inputScheme != InputScheme.VIRTUAL_STICKS) gyro.start()
                screen = AppScreen.FLIGHT
            }

            fun returnToMenu() {
                audio.playUiClick()
                gyro.stop()
                paused = false
                showSandbox = false
                debrief = null
                engine.loadMission(
                    MissionCatalog.openWorldSpec(selectedBiome, selectedWeather, selectedTime),
                    selectedAirframe,
                    hangarMode = true
                )
                screen = AppScreen.MENU
            }

            BackHandler(enabled = screen != AppScreen.MENU) {
                when (screen) {
                    AppScreen.HANGAR, AppScreen.MISSIONS_BRIEFING, AppScreen.TRAINING_BRIEFING -> {
                        audio.playUiClick()
                        screen = AppScreen.MENU
                    }
                    AppScreen.SETTINGS -> {
                        audio.playUiClick()
                        screen = prevScreenBeforeSettings
                    }
                    AppScreen.FLIGHT -> {
                        when {
                            showSandbox -> { audio.playUiClick(); showSandbox = false }
                            debrief != null -> returnToMenu()
                            paused -> { audio.playUiClick(); paused = false; engine.paused = false }
                            else -> { audio.playUiClick(); paused = true; engine.paused = true }
                        }
                    }
                    AppScreen.MENU -> {}
                }
            }

            val allSpecs = remember { MissionCatalog.trainingDrills + MissionCatalog.missions }
            val totalStars = remember(starVersion) { allSpecs.sumOf { store.loadStars(it.id) } }

            AerostrikeTheme(hudTheme = settings.hudTheme) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Persistent Live 3D GLES 3.0 Viewport behind Menus & HUD
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            GLSurfaceView(ctx).apply {
                                setEGLContextClientVersion(3)
                                preserveEGLContextOnPause = true
                                setRenderer(renderer)
                                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                                glView = this
                            }
                        }
                    )

                    when (screen) {
                        AppScreen.MENU -> {
                            MainMenuScreen(
                                selectedBiome = selectedBiome,
                                selectedAirframe = selectedAirframe,
                                selectedWeather = selectedWeather,
                                selectedTime = selectedTime,
                                totalStars = totalStars,
                                maxStars = allSpecs.size * 3,
                                onSelectBiome = {
                                    audio.playUiClick()
                                    selectedBiome = it
                                    if (selectedAirframe.category == PlatformCategory.NAVAL_USV && it != BiomeType.COAST) {
                                        selectedAirframe = AirframeType.RECON_QUAD
                                    }
                                    engine.loadMission(MissionCatalog.openWorldSpec(it, selectedWeather, selectedTime), selectedAirframe, hangarMode = true)
                                },
                                onSelectAirframe = {
                                    audio.playUiClick()
                                    selectedAirframe = it
                                    if (it == AirframeType.NAVAL_CORSAIR && selectedBiome != BiomeType.COAST) {
                                        selectedBiome = BiomeType.COAST
                                    }
                                    engine.loadMission(MissionCatalog.openWorldSpec(selectedBiome, selectedWeather, selectedTime), it, hangarMode = true)
                                },
                                onCycleWeather = {
                                    audio.playUiClick()
                                    val all = WeatherType.entries
                                    selectedWeather = all[(selectedWeather.ordinal + 1) % all.size]
                                    engine.weather = selectedWeather
                                },
                                onCycleTime = {
                                    audio.playUiClick()
                                    val all = TimeOfDayPreset.entries
                                    selectedTime = all[(selectedTime.ordinal + 1) % all.size]
                                    engine.timeHour = selectedTime.hour
                                },
                                onOpenMissions = {
                                    audio.playUiClick()
                                    screen = AppScreen.MISSIONS_BRIEFING
                                },
                                onOpenTraining = {
                                    audio.playUiClick()
                                    screen = AppScreen.TRAINING_BRIEFING
                                },
                                onOpenHangar = {
                                    audio.playUiClick()
                                    screen = AppScreen.HANGAR
                                },
                                onLaunchOpenWorld = {
                                    launchSpec(MissionCatalog.openWorldSpec(selectedBiome, selectedWeather, selectedTime))
                                },
                                onOpenSettings = {
                                    audio.playUiClick()
                                    prevScreenBeforeSettings = AppScreen.MENU
                                    screen = AppScreen.SETTINGS
                                }
                            )
                        }

                        AppScreen.HANGAR -> {
                            HangarScreen(
                                selectedBiome = selectedBiome,
                                selectedAirframe = selectedAirframe,
                                selectedWeather = selectedWeather,
                                selectedTime = selectedTime,
                                onSelectBiome = {
                                    audio.playUiClick()
                                    selectedBiome = it
                                    if (selectedAirframe.category == PlatformCategory.NAVAL_USV && it != BiomeType.COAST) {
                                        selectedAirframe = AirframeType.RECON_QUAD
                                    }
                                    engine.loadMission(MissionCatalog.openWorldSpec(it, selectedWeather, selectedTime), selectedAirframe, hangarMode = true)
                                },
                                onSelectAirframe = {
                                    audio.playUiClick()
                                    selectedAirframe = it
                                    if (it == AirframeType.NAVAL_CORSAIR && selectedBiome != BiomeType.COAST) {
                                        selectedBiome = BiomeType.COAST
                                    }
                                    engine.loadMission(MissionCatalog.openWorldSpec(selectedBiome, selectedWeather, selectedTime), it, hangarMode = true)
                                },
                                onCycleWeather = {
                                    audio.playUiClick()
                                    val all = WeatherType.entries
                                    selectedWeather = all[(selectedWeather.ordinal + 1) % all.size]
                                    engine.weather = selectedWeather
                                },
                                onCycleTime = {
                                    audio.playUiClick()
                                    val all = TimeOfDayPreset.entries
                                    selectedTime = all[(selectedTime.ordinal + 1) % all.size]
                                    engine.timeHour = selectedTime.hour
                                },
                                onDeploy = {
                                    launchSpec(MissionCatalog.openWorldSpec(selectedBiome, selectedWeather, selectedTime))
                                },
                                onBack = {
                                    audio.playUiClick()
                                    screen = AppScreen.MENU
                                }
                            )
                        }

                        AppScreen.MISSIONS_BRIEFING -> {
                            BriefingScreen(
                                category = PlayModeCategory.MISSION,
                                selectedMission = selectedMission,
                                selectedAirframe = selectedAirframe,
                                starsLookup = { store.loadStars(it) },
                                onSelectMission = { audio.playUiClick(); selectedMission = it },
                                onSelectAirframe = { audio.playUiClick(); selectedAirframe = it },
                                onLaunch = { launchSpec(it) },
                                onBack = { audio.playUiClick(); screen = AppScreen.MENU }
                            )
                        }

                        AppScreen.TRAINING_BRIEFING -> {
                            BriefingScreen(
                                category = PlayModeCategory.TRAINING,
                                selectedMission = selectedTraining,
                                selectedAirframe = selectedAirframe,
                                starsLookup = { store.loadStars(it) },
                                onSelectMission = { audio.playUiClick(); selectedTraining = it },
                                onSelectAirframe = { audio.playUiClick(); selectedAirframe = it },
                                onLaunch = { launchSpec(it) },
                                onBack = { audio.playUiClick(); screen = AppScreen.MENU }
                            )
                        }

                        AppScreen.SETTINGS -> {
                            SettingsScreen(
                                settings = settings,
                                glRendererString = renderer.glRendererString,
                                fpsMeasured = renderer.fpsMeasured,
                                onUpdateSettings = { applySettings(it) },
                                onExportJson = {
                                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Aerostrike Settings", store.exportJson(settings)))
                                },
                                onImportJson = {
                                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val text = cb.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                                    val imported = if (!text.isNullOrBlank()) store.importJson(text) else null
                                    if (imported != null) {
                                        applySettings(imported)
                                        true
                                    } else false
                                },
                                onClearProgress = {
                                    store.clearAllProgress()
                                    starVersion++
                                },
                                onBack = {
                                    audio.playUiClick()
                                    screen = prevScreenBeforeSettings
                                }
                            )
                        }

                        AppScreen.FLIGHT -> {
                            val snap = hudSnap
                            if (snap != null) {
                                CockpitHud(
                                    sortieId = sortieId,
                                    snap = snap,
                                    settings = settings,
                                    vpMatrix = renderer.lastVpMatrix,
                                    fpsMeasured = renderer.fpsMeasured,
                                    gyroPitch = gyro.tiltPitch,
                                    gyroRoll = gyro.tiltRoll,
                                    onInputChanged = { engine.currentInput = it },
                                    onToggleArm = { engine.toggleArm() },
                                    onCycleFlightMode = { audio.playUiClick(); engine.cycleFlightMode() },
                                    onCycleCamera = { audio.playUiClick(); engine.cycleCameraMode() },
                                    onCycleOptics = { audio.playUiClick(); engine.cycleOpticsMode() },
                                    onCycleBomb = { audio.playUiClick(); engine.cycleBombType() },
                                    onPause = {
                                        audio.playUiClick()
                                        paused = true
                                        engine.paused = true
                                    },
                                    onQuickSandbox = if (engine.activeSpec.category == PlayModeCategory.OPEN_WORLD) {
                                        { audio.playUiClick(); showSandbox = !showSandbox }
                                    } else null,
                                    onDeployFlares = { engine.deployFlares() }
                                )
                            }

                            if (showSandbox && !paused) {
                                SandboxDrawer(
                                    currentBiome = engine.world.biome,
                                    currentAirframe = selectedAirframe,
                                    currentWeather = engine.weather,
                                    timeHour = engine.timeHour,
                                    godMode = engine.godMode,
                                    infAmmo = engine.infiniteAmmoOverride,
                                    enemiesAlive = hudSnap?.units?.count { it.faction == com.aerostrike.sim.core.combat.Faction.ENEMY } ?: 0,
                                    onSelectBiome = {
                                        audio.playUiClick()
                                        selectedBiome = it
                                        if (selectedAirframe.category == PlatformCategory.NAVAL_USV && it != BiomeType.COAST) {
                                            selectedAirframe = AirframeType.RECON_QUAD
                                        }
                                        sortieId++
                                        engine.loadMission(
                                            MissionCatalog.openWorldSpec(it, engine.weather, selectedTime),
                                            selectedAirframe,
                                            hangarMode = false,
                                            preserveSandboxFlags = true
                                        )
                                    },
                                    onSelectAirframe = { af ->
                                        audio.playUiClick()
                                        selectedAirframe = af
                                        if (af.category == PlatformCategory.NAVAL_USV) selectedBiome = BiomeType.COAST
                                        sortieId++
                                        engine.switchAirframeInPlace(af)
                                    },
                                    onSelectWeather = { engine.weather = it; selectedWeather = it },
                                    onChangeTime = { engine.timeHour = it },
                                    onToggleGod = { engine.godMode = it },
                                    onToggleInfAmmo = { engine.infiniteAmmoOverride = it },
                                    onRespawnEnemies = { audio.playUiClick(); engine.respawnOpenWorldEnemies() },
                                    onRepairRearm = { audio.playUiClick(); engine.repairAndRearm() },
                                    onRespawnPad = { audio.playUiClick(); sortieId++; engine.respawnAtPad() },
                                    onClose = { showSandbox = false }
                                )
                            }

                            if (paused) {
                                PauseOverlay(
                                    missionTitle = engine.activeSpec.title,
                                    onResume = {
                                        audio.playUiClick()
                                        paused = false
                                        engine.paused = false
                                    },
                                    onRestart = { launchSpec(engine.activeSpec) },
                                    onOpenSettings = {
                                        audio.playUiClick()
                                        prevScreenBeforeSettings = AppScreen.FLIGHT
                                        screen = AppScreen.SETTINGS
                                    },
                                    onExitToMenu = { returnToMenu() }
                                )
                            }

                            val done = debrief
                            if (done != null) {
                                DebriefOverlay(
                                    result = done,
                                    onRetry = { launchSpec(engine.activeSpec) },
                                    onExitToMenu = { returnToMenu() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        glView?.onResume()
        audio.start()
        if (engine.settings.inputScheme != InputScheme.VIRTUAL_STICKS) gyro.start()
    }

    override fun onPause() {
        super.onPause()
        gyro.stop()
        audio.stop()
        glView?.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                renderer.requestTrimMemory(aggressive = true)
            }
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                renderer.requestTrimMemory(aggressive = false)
            }
        }
    }

    override fun onDestroy() {
        gyro.stop()
        audio.release()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
