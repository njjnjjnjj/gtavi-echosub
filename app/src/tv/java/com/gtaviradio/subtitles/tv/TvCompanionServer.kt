package com.gtaviradio.subtitles.tv

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket

internal object TvCompanionServer {
    const val DEFAULT_PORT = 18768
    const val KEY_ENABLED = "companion_server_enabled"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    @Volatile
    var port: Int = DEFAULT_PORT
        private set

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    fun isEnabled(context: Context): Boolean =
        TvMode.preferences(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean): String? {
        TvMode.preferences(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        return if (enabled) start(context.applicationContext) else {
            stop()
            null
        }
    }

    @Synchronized
    fun start(context: Context): String? {
        if (isRunning) return url()
        val ip = TvPoliceUploadServer.findLocalIpv4() ?: return null
        val socket = try {
            ServerSocket(DEFAULT_PORT).apply { reuseAddress = true }
        } catch (_: IOException) {
            ServerSocket(0).apply { reuseAddress = true }
        }
        serverSocket = socket
        port = socket.localPort
        val appCtx = context.applicationContext
        acceptJob = scope.launch {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(appCtx, client) }
            }
        }
        return "http://$ip:$port"
    }

    fun url(): String? = if (isRunning) TvPoliceUploadServer.findLocalIpv4()?.let { "http://$it:$port" } else null

    @Synchronized
    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(context: Context, client: Socket) {
        client.use { sock ->
            sock.soTimeout = 10_000
            val input = BufferedInputStream(sock.getInputStream(), 16 * 1024)
            val output = sock.getOutputStream()
            val headers = readHeaderLines(input) ?: return
            val requestLine = headers.firstOrNull() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            when {
                method == "GET" && path == "/" -> {
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", COMPANION_HTML.toByteArray())
                }
                method == "GET" && path == "/api/state" -> {
                    val payload = buildStateJson(context).toString().toByteArray()
                    writeResponse(output, 200, "OK", "application/json; charset=utf-8", payload)
                }
                method == "POST" && path == "/api/settings" -> {
                    val contentLength = headers.firstOrNull {
                        it.startsWith("Content-Length:", ignoreCase = true)
                    }?.substringAfter(':')?.trim()?.toIntOrNull()?.coerceIn(0, 16 * 1024) ?: 0
                    val bodyBytes = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(bodyBytes, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    runCatching {
                        applySettingsJson(context, JSONObject(String(bodyBytes, 0, read, Charsets.UTF_8)))
                    }
                    val payload = buildStateJson(context).toString().toByteArray()
                    writeResponse(output, 200, "OK", "application/json; charset=utf-8", payload)
                }
                else -> {
                    writeResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
                }
            }
        }
    }

    private fun buildStateJson(context: Context): JSONObject {
        val appearance = CaptionAppearance.read(context)
        val prefs = TvMode.preferences(context)
        val historyArray = JSONArray()
        for (entry in CaptionHistory.snapshot()) {
            historyArray.put(JSONObject().apply {
                put("ts", entry.timestampMs)
                put("pack", entry.pack)
                put("title", entry.title)
                put("text", entry.text)
                put("source", entry.source)
            })
        }
        return JSONObject().apply {
            put("running", TvSubtitleService.running)
            put("hdmiStatus", prefs.getString(TvSubtitleService.KEY_HDMI, "待命中").orEmpty())
            put("offsetMs", appearance.offsetMs)
            put("npcEnabled", appearance.npcEnabled)
            put("radioEnabled", appearance.radioEnabled)
            put("policeEnabled", appearance.policeEnabled)
            put("mode", appearance.mode.ordinal)
            put("sensitivity", appearance.sensitivityCode())
            put("safeMarginPct", appearance.safeMarginPct())
            put("history", historyArray)
        }
    }

    private fun applySettingsJson(context: Context, json: JSONObject) {
        if (json.has("offsetMs")) {
            CaptionAppearance.setOffsetMs(context, json.optInt("offsetMs", 0))
        }
        if (json.has("npcEnabled")) {
            CaptionAppearance.setNpcEnabled(context, json.optBoolean("npcEnabled", true))
        }
        if (json.has("radioEnabled")) {
            CaptionAppearance.setRadioEnabled(context, json.optBoolean("radioEnabled", true))
        }
        if (json.has("policeEnabled")) {
            CaptionAppearance.setPoliceEnabled(context, json.optBoolean("policeEnabled", true))
        }
        if (json.has("mode")) {
            val ord = json.optInt("mode", CaptionMode.CHINESE.ordinal)
            CaptionMode.values().getOrNull(ord)?.let { CaptionAppearance.setMode(context, it) }
        }
        if (json.has("sensitivity")) {
            CaptionAppearance.setOptionValue(context, CaptionAppearance.Option.SENSITIVITY, json.optInt("sensitivity", 2))
        }
        if (json.has("safeMarginPct")) {
            CaptionAppearance.setOptionValue(context, CaptionAppearance.Option.SAFE_MARGIN, json.optInt("safeMarginPct", 0))
        }
    }

    private fun readHeaderLines(input: InputStream): List<String>? {
        val lines = mutableListOf<String>()
        val line = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return null
            if (b == '\n'.code) {
                val text = line.toString().trimEnd('\r')
                line.setLength(0)
                if (text.isEmpty()) break
                lines.add(text)
                if (lines.size > 64) return null
            } else {
                line.append(b.toChar())
                if (line.length > 4096) return null
            }
        }
        return lines
    }

    private fun writeResponse(output: OutputStream, code: Int, status: String, contentType: String, body: ByteArray) {
        val headers = "HTTP/1.1 $code $status\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private val COMPANION_HTML = """
        <!doctype html>
        <html lang="zh-CN">
        <head>
          <meta charset="utf-8" />
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1" />
          <title>EchoSub TV · 手机伴侣</title>
          <style>
            :root{--bg:#160d1c;--card:#24162e;--accent:#ff88b4;--text:#f6eef9;--sub:#b8a5c4}
            body{margin:0;background:var(--bg);color:var(--text);font-family:system-ui,-apple-system,sans-serif;padding:16px}
            .wrap{max-width:520px;margin:0 auto;display:flex;flex-direction:column;gap:14px}
            .card{background:var(--card);border:1px solid rgba(255,136,180,.28);border-radius:14px;padding:16px}
            h1{margin:0 0 6px;font-size:19px}
            h2{margin:0 0 12px;font-size:15px;color:var(--accent)}
            .status{font-size:13px;color:var(--sub)}
            .row{display:flex;align-items:center;justify-content:space-between;gap:10px;padding:8px 0;border-bottom:1px solid rgba(255,255,255,.07)}
            .row:last-child{border-bottom:0}
            .btns{display:flex;gap:8px;flex-wrap:wrap}
            button{border:0;border-radius:8px;padding:8px 12px;background:#3a2448;color:var(--text);font-size:14px;font-weight:600;cursor:pointer}
            button.on{background:var(--accent);color:#201129}
            input[type=range]{width:100%;accent-color:var(--accent)}
            select{background:#3a2448;color:var(--text);border:1px solid rgba(255,136,180,.35);border-radius:8px;padding:6px 10px;font-size:14px}
            .hist{display:flex;flex-direction:column;gap:10px;max-height:360px;overflow-y:auto}
            .item{background:rgba(0,0,0,.22);border-radius:10px;padding:10px 12px}
            .tag{font-size:11px;color:var(--accent);font-weight:700;margin-bottom:4px}
            .zh{font-size:15px;line-height:1.45}
            .src{font-size:12px;color:var(--sub);margin-top:3px;line-height:1.4}
          </style>
        </head>
        <body>
          <div class="wrap">
            <div class="card">
              <h1>EchoSub TV · 手机伴侣</h1>
              <div class="status" id="st">正在连接电视…</div>
            </div>
            <div class="card">
              <h2>实时微调（不打断电视画面）</h2>
              <div class="row">
                <span>HDMI 时间偏移：<b id="offVal">0 ms</b></span>
                <div class="btns">
                  <button onclick="stepOffset(-50)">-50</button>
                  <button onclick="setOffset(0)">归零</button>
                  <button onclick="stepOffset(50)">+50</button>
                </div>
              </div>
              <input id="offRange" type="range" min="-500" max="500" step="25" value="0" onchange="setOffset(Number(this.value))" />
              <div class="row">
                <span>字幕区域开关</span>
                <div class="btns">
                  <button id="bNpc" onclick="toggle('npcEnabled')">NPC</button>
                  <button id="bRadio" onclick="toggle('radioEnabled')">电台/音乐</button>
                  <button id="bPol" onclick="toggle('policeEnabled')">警方</button>
                </div>
              </div>
              <div class="row">
                <span>字幕语言</span>
                <select id="selMode" onchange="patch({mode:Number(this.value)})">
                  <option value="0">双语上下行</option>
                  <option value="1">仅中文</option>
                  <option value="2">仅原文</option>
                  <option value="3">双语同行</option>
                </select>
              </div>
              <div class="row">
                <span>识别性能档位</span>
                <select id="selSens" onchange="patch({sensitivity:Number(this.value)})">
                  <option value="0">省电</option>
                  <option value="1">均衡</option>
                  <option value="2">极限</option>
                </select>
              </div>
              <div class="row">
                <span>画面安全边距</span>
                <select id="selSafe" onchange="patch({safeMarginPct:Number(this.value)})">
                  <option value="0">关闭</option>
                  <option value="1">1%</option>
                  <option value="2">2%</option>
                  <option value="3">3%</option>
                  <option value="4">4%</option>
                  <option value="5">5%</option>
                </select>
              </div>
            </div>
            <div class="card">
              <h2>最近识别台词回看</h2>
              <div class="hist" id="hist"><div class="status">暂无识别记录</div></div>
            </div>
          </div>
          <script>
            let cur = {};
            const packName = {npc:'NPC 对话', radio:'电台', music:'音乐', police:'警方无线电'};
            function render(d) {
              cur = d;
              document.getElementById('st').textContent = (d.running ? '运行中 · ' : '待机 · ') + (d.hdmiStatus || '');
              document.getElementById('offVal').textContent = (d.offsetMs > 0 ? '+' : '') + d.offsetMs + ' ms';
              document.getElementById('offRange').value = d.offsetMs;
              document.getElementById('bNpc').className = d.npcEnabled ? 'on' : '';
              document.getElementById('bRadio').className = d.radioEnabled ? 'on' : '';
              document.getElementById('bPol').className = d.policeEnabled ? 'on' : '';
              document.getElementById('selMode').value = d.mode;
              document.getElementById('selSens').value = d.sensitivity;
              document.getElementById('selSafe').value = d.safeMarginPct;
              const h = document.getElementById('hist');
              if (!d.history || !d.history.length) {
                h.innerHTML = '<div class="status">暂无识别记录</div>';
                return;
              }
              h.innerHTML = d.history.map(it => {
                const label = (packName[it.pack] || it.pack) + (it.title ? ' · ' + esc(it.title) : '');
                return '<div class="item"><div class="tag">' + label + '</div>' +
                  (it.text ? '<div class="zh">' + esc(it.text) + '</div>' : '') +
                  (it.source ? '<div class="src">' + esc(it.source) + '</div>' : '') + '</div>';
              }).join('');
            }
            function esc(s){return (s||'').replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));}
            async function poll(){try{const r=await fetch('/api/state');if(r.ok)render(await r.json());}catch(e){}}
            async function patch(obj){try{const r=await fetch('/api/settings',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(obj)});if(r.ok)render(await r.json());}catch(e){}}
            function toggle(k){const o={};o[k]=!cur[k];patch(o);}
            function setOffset(v){patch({offsetMs:Math.max(-500,Math.min(500,v))});}
            function stepOffset(d){setOffset((cur.offsetMs||0)+d);}
            poll();
            setInterval(poll, 2000);
          </script>
        </body>
        </html>
    """.trimIndent()
}
