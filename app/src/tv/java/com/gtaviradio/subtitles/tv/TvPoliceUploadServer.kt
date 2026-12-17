package com.gtaviradio.subtitles.tv

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import com.gtaviradio.subtitles.data.ImportProgress
import com.gtaviradio.subtitles.data.PolicePackImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

internal class TvPoliceUploadServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onState: (String) -> Unit,
    private val onDone: (Result<Unit>) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val uploading = AtomicBoolean(false)
    @Volatile
    var port: Int = DEFAULT_PORT
        private set

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    fun start(): String? {
        if (isRunning) return url()
        val ip = findLocalIpv4() ?: return null
        val socket = try {
            ServerSocket(DEFAULT_PORT).apply { reuseAddress = true }
        } catch (_: IOException) {
            ServerSocket(0).apply { reuseAddress = true }
        }
        serverSocket = socket
        port = socket.localPort
        acceptJob = scope.launch(Dispatchers.IO) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch { handleClient(client) }
            }
        }
        return "http://$ip:$port"
    }

    fun url(): String? = findLocalIpv4()?.let { "http://$it:$port" }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 60_000
            val input = BufferedInputStream(sock.getInputStream(), 64 * 1024)
            val output = sock.getOutputStream()
            val headerLines = readHeaderLines(input) ?: return
            val requestLine = headerLines.firstOrNull() ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            when {
                method == "GET" && path == "/" -> {
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", UPLOAD_HTML.toByteArray())
                }
                method == "POST" && path == "/upload" -> {
                    val contentLength = headerLines.firstOrNull {
                        it.startsWith("Content-Length:", ignoreCase = true)
                    }?.substringAfter(':')?.trim()?.toLongOrNull() ?: -1L
                    if (contentLength <= 0L) {
                        writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "缺少有效的 Content-Length".toByteArray())
                        return
                    }
                    if (!uploading.compareAndSet(false, true)) {
                        writeResponse(output, 409, "Conflict", "text/plain; charset=utf-8", "已有上传任务正在进行，请勿重复提交".toByteArray())
                        return
                    }
                    try {
                        onState("正在接收并解压扩展包…")
                        val importer = PolicePackImporter(context)
                        val result = importer.importFromStream(contentLength, { p: ImportProgress ->
                            val mb = p.bytesWritten / (1024 * 1024)
                            val pct = if (p.totalBytes > 0) ((p.bytesWritten * 100) / p.totalBytes).coerceIn(0, 100) else 0
                            onState("正在写入警用库：$pct%（$mb MB · ${p.currentFile}）")
                        }) {
                            BoundedInputStream(input, contentLength)
                        }
                        result.onSuccess {
                            writeResponse(output, 200, "OK", "text/plain; charset=utf-8", "警用电台扩展包导入成功！".toByteArray())
                        }.onFailure { err ->
                            val msg = err.message ?: "导入失败"
                            writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", msg.toByteArray())
                        }
                        onDone(result)
                    } finally {
                        uploading.set(false)
                    }
                }
                else -> {
                    writeResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Not Found".toByteArray())
                }
            }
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
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private class BoundedInputStream(private val upstream: InputStream, private var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = upstream.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = upstream.read(b, off, toRead)
            if (n > 0) remaining -= n
            return n
        }
    }

    companion object {
        const val DEFAULT_PORT = 18767

        fun findLocalIpv4(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()

        fun findUsbPolicePack(context: Context): File? {
            val roots = linkedSetOf<File>()
            runCatching {
                val sm = context.getSystemService(StorageManager::class.java)
                sm?.storageVolumes?.forEach { vol ->
                    if (Build.VERSION.SDK_INT >= 30) {
                        vol.directory?.let { roots.add(it) }
                    } else {
                        vol.uuid?.let { uuid -> roots.add(File("/storage/$uuid")) }
                    }
                }
            }
            File("/storage").listFiles()?.forEach { child ->
                if (child.isDirectory && child.name != "self" && child.name != "emulated") {
                    roots.add(child)
                }
            }
            File("/mnt/media_rw").listFiles()?.forEach { child ->
                if (child.isDirectory) roots.add(child)
            }
            roots.add(Environment.getExternalStorageDirectory())

            // Direct root check first (fast path, also works if directory listing is restricted).
            for (root in roots) {
                val direct = File(root, "police_pack.zip")
                if (direct.isFile && direct.canRead()) return direct
            }

            val queue = ArrayDeque<Pair<File, Int>>()
            roots.filter { it.exists() && it.canRead() }.forEach { queue.add(it to 0) }
            while (queue.isNotEmpty()) {
                val (dir, depth) = queue.removeFirst()
                val files = dir.listFiles() ?: continue
                for (f in files) {
                    if (f.isFile && f.name.equals("police_pack.zip", ignoreCase = true) && f.canRead()) {
                        return f
                    }
                    if (f.isDirectory && depth < 2 && !f.name.startsWith(".") && !f.name.startsWith("$")) {
                        queue.add(f to (depth + 1))
                    }
                }
            }
            return null
        }

        private val UPLOAD_HTML = """
            <!doctype html>
            <html lang="zh-CN">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <title>EchoSub · 上传警用电台扩展包</title>
              <style>
                body{margin:0;background:#1d1224;color:#f4ebf7;font-family:system-ui,-apple-system,sans-serif;display:flex;min-height:100vh;align-items:center;justify-content:center;padding:20px}
                .card{max-width:460px;width:100%;background:#2b1b35;border:1px solid rgba(255,145,177,.35);border-radius:14px;padding:24px;box-shadow:0 16px 40px rgba(0,0,0,.4)}
                h1{margin:0 0 8px;font-size:20px;color:#fff}
                p{margin:0 0 16px;font-size:14px;line-height:1.6;color:#d6c6de}
                input[type=file]{width:100%;margin-bottom:14px;color:#f4ebf7}
                button{width:100%;padding:12px;border:0;border-radius:8px;background:#ff91b1;color:#221329;font-size:15px;font-weight:700;cursor:pointer}
                button:disabled{opacity:.5;cursor:not-allowed}
                .bar{height:8px;background:rgba(255,255,255,.12);border-radius:999px;overflow:hidden;margin-top:16px;display:none}
                .bar>div{height:100%;width:0%;background:#ff91b1;transition:width .15s}
                #msg{margin-top:12px;font-size:13px;color:#ffd0df;white-space:pre-wrap}
              </style>
            </head>
            <body>
              <div class="card">
                <h1>EchoSub · 警用电台扩展包</h1>
                <p>选择电脑或手机中的 <b>police_pack.zip</b>，将直接流式写入电视存储，无需占用双份空间。</p>
                <input id="file" type="file" accept=".zip,application/zip" />
                <button id="btn">开始上传并安装</button>
                <div class="bar" id="bar"><div id="fill"></div></div>
                <div id="msg"></div>
              </div>
              <script>
                const btn = document.getElementById('btn');
                const fileEl = document.getElementById('file');
                const bar = document.getElementById('bar');
                const fill = document.getElementById('fill');
                const msg = document.getElementById('msg');
                btn.onclick = () => {
                  const f = fileEl.files[0];
                  if (!f) { msg.textContent = '请先选择 police_pack.zip'; return; }
                  btn.disabled = true;
                  bar.style.display = 'block';
                  fill.style.width = '0%';
                  msg.textContent = '正在上传，请保持电视界面开启…';
                  const xhr = new XMLHttpRequest();
                  xhr.open('POST', '/upload');
                  xhr.upload.onprogress = e => {
                    if (e.lengthComputable) {
                      const pct = Math.round(e.loaded * 100 / e.total);
                      fill.style.width = pct + '%';
                      msg.textContent = '已上传 ' + pct + '% (' + (e.loaded / 1048576).toFixed(0) + ' / ' + (e.total / 1048576).toFixed(0) + ' MB)';
                    }
                  };
                  xhr.onload = () => {
                    btn.disabled = false;
                    msg.textContent = xhr.responseText || (xhr.status === 200 ? '导入成功！' : '上传失败');
                  };
                  xhr.onerror = () => { btn.disabled = false; msg.textContent = '网络连接中断，请重试。'; };
                  xhr.send(f);
                };
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}
