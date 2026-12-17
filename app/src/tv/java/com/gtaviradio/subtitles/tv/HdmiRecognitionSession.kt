package com.gtaviradio.subtitles.tv

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.gtaviradio.subtitles.audio.EngineState
import com.gtaviradio.subtitles.audio.RecognitionController
import com.gtaviradio.subtitles.data.ResourcePackManager
import com.gtaviradio.subtitles.data.SensitivityLevel
import com.gtaviradio.subtitles.data.SubtitleSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class HdmiRecognitionSession(private val context: Context, private val input: HdmiInput) {
    @Volatile
    private var cachedAppearance: CaptionAppearance = CaptionAppearance.read(context)
    private var basePacksVerified = false

    suspend fun run(
        homeVisible: StateFlow<Boolean>,
        status: (String) -> Unit,
        onAlert: (Boolean) -> Unit,
        render: (TvCaption, TvCaption, TvCaption, Boolean) -> Unit
    ) {
        val appearancePrefs = CaptionAppearance.preferences(context)
        val appearanceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            cachedAppearance = CaptionAppearance.read(context)
        }
        appearancePrefs.registerOnSharedPreferenceChangeListener(appearanceListener)
        cachedAppearance = CaptionAppearance.read(context)

        val controller = RecognitionController(
            HdmiAudioCapture(context, input),
            broadcastCoastSeconds = 3.0,
            separatePoliceChannel = true
        )

        try {
            input.observeSelection(context).combine(homeVisible) { selected, visible ->
                when {
                    visible -> 1 to "返回首页，识别暂停"
                    !selected -> 2 to "等待切换到 ${input.label}"
                    else -> 0 to ""
                }
            }.distinctUntilChanged().collectLatest { (code, waiting) ->
                if (code != 0) {
                    onAlert(code == 2)
                    status(waiting)
                    return@collectLatest
                }
                onAlert(false)
                if (HdmiInput.profile?.port == 3) {
                    status("等待后台窗口就绪")
                    delay(5_000)
                }
                recognize(controller, status, onAlert, render)
            }
        } finally {
            appearancePrefs.unregisterOnSharedPreferenceChangeListener(appearanceListener)
            withContext(NonCancellable + Dispatchers.IO) {
                controller.release()
                Log.i(TAG, "HDMI recognition released")
            }
        }
    }

    private suspend fun recognize(
        controller: RecognitionController,
        status: (String) -> Unit,
        onAlert: (Boolean) -> Unit,
        render: (TvCaption, TvCaption, TvCaption, Boolean) -> Unit
    ) {
        try {
            val hasPolicePack = withContext(Dispatchers.IO) {
                val manager = ResourcePackManager(context)
                if (!basePacksVerified) {
                    status("正在加载指纹库")
                    check(context.assets.list("packs").orEmpty().toList().containsAll(ResourcePackManager.BUNDLED_PACK_IDS)) {
                        "此安装包缺少基础指纹库，请安装完整版"
                    }
                    manager.ensureAllDefaultPacksExtracted()
                    basePacksVerified = true
                }
                val packs = manager.listInstalledPacks()
                // RecognitionController.loadPacks is a no-op when pack signature is unchanged,
                // keeping mapped fingerprint indexes warm across brief home/settings switches.
                controller.loadPacks(packs)
                val loaded = controller.uiState.value
                check(loaded.engineState != EngineState.ERROR) { loaded.statusMessage }
                val initialAppearance = cachedAppearance
                val hasPol = packs.any { it.id == "police" }
                controller.updateSettings(SubtitleSettings(
                    micGain = initialAppearance.hdmiGain(),
                    syncOffsetMs = -initialAppearance.offsetMs,
                    enablePolice = hasPol && initialAppearance.policeEnabled,
                    policeMinHoldSec = initialAppearance.policeMinHoldSec(),
                    sensitivityLevel = sensitivityFromCode(initialAppearance.sensitivityCode())
                ))
                hasPol
            }
            controller.start()
            var lastState = ""
            var lastCaptureAlert = false
            var nextLog = 0L
            val initialSynced = cachedAppearance
            var syncedOffsetMs = initialSynced.offsetMs
            var syncedPoliceEnabled = initialSynced.policeEnabled
            var syncedPoliceHoldSec = initialSynced.policeMinHoldSec()
            var syncedSensitivity = initialSynced.sensitivityCode()
            var syncedGainX10 = initialSynced.hdmiGainX10()
            controller.uiState.map { state ->
                check(state.engineState != EngineState.ERROR) { state.statusMessage }
                TvSubtitleService.liveLevelDb = state.levelDb
                if (state.captureAlert != lastCaptureAlert) {
                    lastCaptureAlert = state.captureAlert
                    onAlert(state.captureAlert)
                }
                val locked = state.isRunning && state.engineState == EngineState.LOCKED && !state.captureAlert
                val summary = when {
                    state.captureAlert -> state.captureAlertMessage.ifBlank { "信号重连中…" }
                    locked -> "已匹配 · ${state.packId} #${state.trackN}"
                    else -> state.engineState.label
                }
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastState != summary || now >= nextLog) {
                    Log.i(TAG, "state=${state.engineState} pack=${state.packId} track=${state.trackN} votes=${state.votes} level=${state.levelDb.toInt()}dB alert=${state.captureAlert}")
                    status(summary)
                    nextLog = now + 10000
                    lastState = summary
                }
                val appearance = cachedAppearance
                if (appearance.offsetMs != syncedOffsetMs ||
                    appearance.policeEnabled != syncedPoliceEnabled ||
                    appearance.policeMinHoldSec() != syncedPoliceHoldSec ||
                    appearance.sensitivityCode() != syncedSensitivity ||
                    appearance.hdmiGainX10() != syncedGainX10
                ) {
                    syncedOffsetMs = appearance.offsetMs
                    syncedPoliceEnabled = appearance.policeEnabled
                    syncedPoliceHoldSec = appearance.policeMinHoldSec()
                    syncedSensitivity = appearance.sensitivityCode()
                    syncedGainX10 = appearance.hdmiGainX10()
                    controller.updateSettings(SubtitleSettings(
                        micGain = appearance.hdmiGain(),
                        syncOffsetMs = -syncedOffsetMs,
                        enablePolice = hasPolicePack && syncedPoliceEnabled,
                        policeMinHoldSec = syncedPoliceHoldSec,
                        sensitivityLevel = sensitivityFromCode(syncedSensitivity)
                    ))
                }
                var main = TvCaption("")
                var radioStream = TvCaption("")
                if (locked) {
                    val primaryIsStream = state.packId == "radio" || state.packId == "music"
                    val station = state.stationName.takeUnless { it == state.trackTitle }.orEmpty()
                    val primaryTag = when {
                        primaryIsStream -> station
                        state.packId != "police" && appearance.showSpeaker && state.speaker.isNotBlank() -> state.speaker.trim()
                        else -> ""
                    }
                    val primary = TvCaption.of(state.zhText, state.srcText)
                        .tagged(state.packId, primaryTag)
                        .withMeta(state.stationZh, state.stationEn, state.trackCategory, state.trackTitle)
                    val hasBg = state.packId != "police" && state.bgPackId.isNotEmpty() &&
                        (state.bgZhText.isNotBlank() || state.bgSrcText.isNotBlank())
                    val bg = if (hasBg) {
                        val bgStation = state.bgStationName.takeUnless { it == state.bgTrackTitle }.orEmpty()
                        TvCaption.of(state.bgZhText, state.bgSrcText)
                            .tagged(state.bgPackId, bgStation)
                            .withMeta(state.bgStationZh, state.bgStationEn, state.bgTrackCategory, state.bgTrackTitle)
                    } else {
                        TvCaption("")
                    }

                    val bgIsStream = state.packId != "police" && (state.bgPackId == "radio" || state.bgPackId == "music")
                    if (appearance.radioEnabled) {
                        val primaryHeaderOnly = if (primaryIsStream) {
                            TvCaption("", pack = state.packId)
                                .withMeta(state.stationZh, state.stationEn, state.trackCategory, state.trackTitle)
                        } else TvCaption("")
                        val bgHeaderOnly = if (bgIsStream) {
                            TvCaption("", pack = state.bgPackId)
                                .withMeta(state.bgStationZh, state.bgStationEn, state.bgTrackCategory, state.bgTrackTitle)
                        } else TvCaption("")
                        radioStream = when {
                            primaryIsStream && primary.text.isNotBlank() -> primary
                            hasBg && bgIsStream && bg.text.isNotBlank() -> bg
                            primaryIsStream -> primaryHeaderOnly
                            bgIsStream -> bgHeaderOnly
                            else -> TvCaption("")
                        }
                    }
                    if (appearance.npcEnabled) {
                        main = when {
                            !primaryIsStream && state.packId != "police" && primary.text.isNotBlank() -> primary
                            hasBg && !bgIsStream && state.bgPackId != "police" && bg.text.isNotBlank() -> bg
                            else -> TvCaption("")
                        }
                    }
                }
                val police = if (appearance.policeEnabled && state.isRunning &&
                    (state.policeZhText.isNotBlank() || state.policeSrcText.isNotBlank())) {
                    TvCaption.of(state.policeZhText, state.policeSrcText).tagged("police", "")
                } else TvCaption("")
                Triple(main, radioStream, police)
            }.distinctUntilChanged().collect { (main, radioStream, police) ->
                render(main, radioStream, police, false)
                if (main.text.isNotBlank()) Log.d(TAG, "Caption displayed, title=${main.title} bilingual=${main.source.isNotBlank()}")
            }
        } finally {
            try {
                render(TvCaption(""), TvCaption(""), TvCaption(""), true)
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    controller.stop()
                    Log.i(TAG, "HDMI recognition paused")
                }
            }
        }
    }

    private fun sensitivityFromCode(code: Int): SensitivityLevel =
        SensitivityLevel.values().firstOrNull { it.code == code } ?: SensitivityLevel.EXTREME

    private companion object {
        const val TAG = "GameSubHdmi"
    }
}
