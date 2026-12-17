package com.gtaviradio.subtitles.tv

import android.content.Context
import android.util.Log
import com.gtaviradio.subtitles.audio.EngineState
import com.gtaviradio.subtitles.audio.RecognitionController
import com.gtaviradio.subtitles.data.ResourcePackManager
import com.gtaviradio.subtitles.data.SensitivityLevel
import com.gtaviradio.subtitles.data.SubtitleSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal class HdmiRecognitionSession(private val context: Context, private val input: HdmiInput) {
    suspend fun run(
        homeVisible: StateFlow<Boolean>,
        status: (String) -> Unit,
        onAlert: (Boolean) -> Unit,
        render: (TvCaption, TvCaption, TvCaption, Boolean) -> Unit
    ) {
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
            recognize(status, render)
        }
    }

    private suspend fun recognize(status: (String) -> Unit, render: (TvCaption, TvCaption, TvCaption, Boolean) -> Unit) {
        val controller = RecognitionController(
            context,
            HdmiAudioCapture(context, input),
            broadcastCoastSeconds = 3.0,
            enableDebugTelemetry = false,
            separatePoliceChannel = true
        )
        try {
            status("正在加载指纹库")
            val hasPolicePack = withContext(Dispatchers.IO) {
                val manager = ResourcePackManager(context)
                check(context.assets.list("packs").orEmpty().toList().containsAll(ResourcePackManager.BUNDLED_PACK_IDS)) {
                    "此安装包缺少基础指纹库，请安装完整版"
                }
                manager.ensureAllDefaultPacksExtracted()
                val packs = manager.listInstalledPacks()
                controller.loadPacks(packs)
                val loaded = controller.uiState.value
                check(loaded.engineState != EngineState.ERROR) { loaded.statusMessage }
                val initialAppearance = CaptionAppearance.read(context)
                val hasPol = packs.any { it.id == "police" }
                controller.updateSettings(SubtitleSettings(
                    micGain = 1f,
                    syncOffsetMs = -initialAppearance.offsetMs,
                    enablePolice = hasPol && initialAppearance.policeEnabled,
                    policeMinHoldSec = initialAppearance.policeMinHoldSec(),
                    sensitivityLevel = SensitivityLevel.EXTREME
                ))
                hasPol
            }
            controller.start()
            var lastState = ""
            var nextLog = 0L
            var syncedOffsetMs = CaptionAppearance.read(context).offsetMs
            var syncedPoliceEnabled = CaptionAppearance.read(context).policeEnabled
            var syncedPoliceHoldSec = CaptionAppearance.read(context).policeMinHoldSec()
            controller.uiState.map { state ->
                check(state.engineState != EngineState.ERROR) { state.statusMessage }
                val locked = state.isRunning && state.engineState == EngineState.LOCKED
                val summary = if (locked) "已匹配 · ${state.packId} #${state.trackN}" else state.engineState.label
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastState != summary || now >= nextLog) {
                    Log.i(TAG, "state=${state.engineState} pack=${state.packId} track=${state.trackN} votes=${state.votes} level=${state.levelDb.toInt()}dB")
                    status(summary)
                    nextLog = now + 10000
                    lastState = summary
                }
                val appearance = CaptionAppearance.read(context)
                if (appearance.offsetMs != syncedOffsetMs ||
                    appearance.policeEnabled != syncedPoliceEnabled ||
                    appearance.policeMinHoldSec() != syncedPoliceHoldSec
                ) {
                    syncedOffsetMs = appearance.offsetMs
                    syncedPoliceEnabled = appearance.policeEnabled
                    syncedPoliceHoldSec = appearance.policeMinHoldSec()
                    controller.updateSettings(SubtitleSettings(
                        micGain = 1f,
                        syncOffsetMs = -syncedOffsetMs,
                        enablePolice = hasPolicePack && syncedPoliceEnabled,
                        policeMinHoldSec = syncedPoliceHoldSec,
                        sensitivityLevel = SensitivityLevel.EXTREME
                    ))
                }
                var main = TvCaption("")
                var radioStream = TvCaption("")
                if (locked) {
                    val station = state.stationName.takeUnless { it == state.trackTitle }.orEmpty()
                    val primary = TvCaption.of(state.zhText, state.srcText)
                        .tagged(state.packId, station)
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

                    val primaryIsStream = state.packId == "radio" || state.packId == "music"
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
                    controller.release()
                    Log.i(TAG, "HDMI recognition released")
                }
            }
        }
    }

    private companion object {
        const val TAG = "GameSubHdmi"
    }
}
