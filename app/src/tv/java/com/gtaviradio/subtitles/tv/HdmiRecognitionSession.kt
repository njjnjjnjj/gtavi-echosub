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
        render: (TvCaption, TvCaption) -> Unit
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

    private suspend fun recognize(status: (String) -> Unit, render: (TvCaption, TvCaption) -> Unit) {
        val controller = RecognitionController(
            context,
            HdmiAudioCapture(context, input),
            broadcastCoastSeconds = 3.0,
            enableDebugTelemetry = false,
            separatePoliceChannel = true
        )
        try {
            status("正在加载指纹库")
            withContext(Dispatchers.IO) {
                val manager = ResourcePackManager(context)
                check(context.assets.list("packs").orEmpty().toList().containsAll(ResourcePackManager.BUNDLED_PACK_IDS)) {
                    "此安装包缺少基础指纹库，请安装完整版"
                }
                manager.ensureAllDefaultPacksExtracted()
                val packs = manager.listInstalledPacks()
                controller.loadPacks(packs)
                val loaded = controller.uiState.value
                check(loaded.engineState != EngineState.ERROR) { loaded.statusMessage }
                controller.updateSettings(SubtitleSettings(
                    micGain = 1f,
                    syncOffsetMs = -CaptionAppearance.read(context).offsetMs,
                    enablePolice = packs.any { it.id == "police" },
                    sensitivityLevel = SensitivityLevel.EXTREME
                ))
            }
            controller.start()
            var lastState = ""
            var nextLog = 0L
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
                val main = if (locked) {
                    val station = state.stationName.takeUnless { it == state.trackTitle }.orEmpty()
                    val primary = TvCaption.of(state.zhText, state.srcText).tagged(state.packId, station)
                    val hasBg = state.packId != "police" && state.bgPackId.isNotEmpty() &&
                        (state.bgZhText.isNotBlank() || state.bgSrcText.isNotBlank())
                    if (!hasBg) {
                        primary
                    } else {
                        val bgStation = state.bgStationName.takeUnless { it == state.bgTrackTitle }.orEmpty()
                        val bg = TvCaption.of(state.bgZhText, state.bgSrcText).tagged(state.bgPackId, bgStation)
                        val radioFirst = appearance.multiGroupPriority == CaptionAppearance.MultiGroupPriority.RADIO_FIRST
                        val first = if (radioFirst) bg else primary
                        val second = if (radioFirst) primary else bg
                        if (appearance.multiGroupMode == CaptionAppearance.MultiGroupMode.STACKED &&
                            first.text.isNotBlank() && second.text.isNotBlank()) {
                            first.copy(secondary = second)
                        } else if (first.text.isNotBlank()) {
                            first
                        } else {
                            second
                        }
                    }
                } else TvCaption("")
                val police = if (state.isRunning && (state.policeZhText.isNotBlank() || state.policeSrcText.isNotBlank())) {
                    TvCaption.of(state.policeZhText, state.policeSrcText).tagged("police", "")
                } else TvCaption("")
                main to police
            }.distinctUntilChanged().collect { (main, police) ->
                render(main, police)
                if (main.text.isNotBlank()) Log.d(TAG, "Caption displayed, title=${main.title} bilingual=${main.source.isNotBlank()}")
            }
        } finally {
            try {
                render(TvCaption(""), TvCaption(""))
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
