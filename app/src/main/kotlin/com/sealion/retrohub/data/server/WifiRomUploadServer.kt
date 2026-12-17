package com.sealion.retrohub.data.server

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.data.scanner.RomStoragePaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class WifiServerState(
    val port: Int,
    val urls: List<String>,
)

/**
 * Lightweight zero-dependency local HTTP server for uploading ROMs, boxart images,
 * and BIOS files from a phone browser directly into app-internal storage (no storage permissions needed).
 */
class WifiRomUploadServer(
    private val context: Context,
    private val onFileChanged: (String) -> Unit,
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    fun start(): Result<WifiServerState> {
        stop()
        val socket = bindAvailablePort()
            ?: return Result.failure(IllegalStateException("사용 가능한 Wi-Fi 포트를 열 수 없습니다."))

        serverSocket = socket
        val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = serverScope

        acceptJob = serverScope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleClient(client)
                }
            }
        }

        val port = socket.localPort
        val ips = findLocalIpv4Addresses()
        val urls = if (ips.isNotEmpty()) {
            ips.map { "http://$it:$port" }
        } else {
            listOf("http://127.0.0.1:$port")
        }
        return Result.success(WifiServerState(port = port, urls = urls))
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope?.cancel()
        scope = null
    }

    private fun bindAvailablePort(): ServerSocket? {
        for (port in 8080..8089) {
            val socket = runCatching {
                ServerSocket(port).apply { reuseAddress = true }
            }.getOrNull()
            if (socket != null) return socket
        }
        return runCatching { ServerSocket(0) }.getOrNull()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 60_000
            val input = BufferedInputStream(client.getInputStream(), 32 * 1024)
            val output = client.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colonIdx = line.indexOf(':')
                if (colonIdx > 0) {
                    val key = line.substring(0, colonIdx).trim().lowercase()
                    val value = line.substring(colonIdx + 1).trim()
                    headers[key] = value
                }
            }

            val path = rawTarget.substringBefore('?')
            val query = parseQueryParams(rawTarget.substringAfter('?', ""))

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendResponse(output, 200, "text/html; charset=utf-8", UPLOAD_PAGE_HTML.toByteArray(StandardCharsets.UTF_8))
                }

                method == "GET" && path == "/api/list" -> {
                    val json = buildRomListJson()
                    sendResponse(output, 200, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
                }

                method == "POST" && path == "/upload" -> {
                    handleUpload(input, output, headers, query)
                }

                method == "POST" && path == "/api/delete" -> {
                    handleDelete(output, query)
                }

                method == "OPTIONS" -> {
                    sendResponse(output, 204, "text/plain", ByteArray(0))
                }

                else -> {
                    sendResponse(output, 404, "text/plain; charset=utf-8", "Not Found".toByteArray(StandardCharsets.UTF_8))
                }
            }
        }
    }

    private fun handleUpload(
        input: BufferedInputStream,
        output: OutputStream,
        headers: Map<String, String>,
        query: Map<String, String>,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull()
        if (contentLength == null || contentLength <= 0L) {
            sendJson(output, 400, """{"ok":false,"error":"빈 파일이거나 Content-Length가 없습니다."}""")
            return
        }

        val target = query["target"].orEmpty().uppercase()
        val type = query["type"].orEmpty().lowercase()
        val rawName = query["name"].orEmpty()
        val safeName = sanitizeFileName(rawName)

        if (safeName.isBlank()) {
            sendJson(output, 400, """{"ok":false,"error":"파일 이름이 올바르지 않습니다."}""")
            return
        }

        val destDir = resolveDestinationDir(target, type)
        if (destDir == null) {
            sendJson(output, 400, """{"ok":false,"error":"지원하지 않는 기종/폴더입니다: $target"}""")
            return
        }

        val destFile = File(destDir, safeName)
        val tmpFile = File(destDir, "$safeName.uploading")

        try {
            tmpFile.outputStream().use { fileOut ->
                val buffer = ByteArray(32 * 1024)
                var remaining = contentLength
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) {
                        throw IllegalStateException("업로드 연결이 중간에 끊어졌습니다.")
                    }
                    fileOut.write(buffer, 0, read)
                    remaining -= read
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }

            // If Neo Geo BIOS uploaded to BIOS folder, mirror into ARCADE folder for FBNeo compatibility
            if (target == "BIOS" && safeName.equals("neogeo.zip", ignoreCase = true)) {
                val arcadeCopy = File(RomStoragePaths.consoleDir(context, ConsoleType.ARCADE), safeName)
                runCatching { destFile.copyTo(arcadeCopy, overwrite = true) }
            }

            val label = if (type == "media") "$target 표지 / $safeName" else "$target / $safeName"
            onFileChanged(label)
            sendJson(output, 200, """{"ok":true,"file":${JSONObject.quote(safeName)}}""")
        } catch (e: Exception) {
            tmpFile.delete()
            val msg = e.localizedMessage ?: "저장 실패"
            sendJson(output, 500, """{"ok":false,"error":${JSONObject.quote(msg)}}""")
        }
    }

    private fun handleDelete(output: OutputStream, query: Map<String, String>) {
        val target = query["target"].orEmpty().uppercase()
        val safeName = sanitizeFileName(query["name"].orEmpty())
        val dir = resolveDestinationDir(target, "rom")
        if (dir == null || safeName.isBlank()) {
            sendJson(output, 400, """{"ok":false,"error":"잘못된 요청입니다."}""")
            return
        }
        val file = File(dir, safeName)
        val deleted = file.exists() && file.delete()
        if (deleted) {
            onFileChanged("삭제됨: $target / $safeName")
        }
        sendJson(output, 200, """{"ok":$deleted}""")
    }

    private fun resolveDestinationDir(target: String, type: String): File? {
        if (target == "BIOS") return RomStoragePaths.biosDir(context)
        val console = ConsoleType.entries.firstOrNull { it.folderName.equals(target, ignoreCase = true) }
            ?: return null
        return if (type == "media") {
            RomStoragePaths.mediaDir(context, console)
        } else {
            RomStoragePaths.consoleDir(context, console)
        }
    }

    private fun buildRomListJson(): String {
        val arr = JSONArray()
        ConsoleType.entries.forEach { console ->
            val dir = RomStoragePaths.consoleDir(context, console)
            dir.listFiles().orEmpty()
                .filter { it.isFile && !it.name.endsWith(".uploading") }
                .sortedBy { it.name.lowercase() }
                .forEach { file ->
                    arr.put(
                        JSONObject()
                            .put("target", console.folderName)
                            .put("name", file.name)
                            .put("size", file.length())
                    )
                }
        }
        RomStoragePaths.biosDir(context).listFiles().orEmpty()
            .filter { it.isFile && !it.name.endsWith(".uploading") }
            .forEach { file ->
                arr.put(
                    JSONObject()
                        .put("target", "BIOS")
                        .put("name", file.name)
                        .put("size", file.length())
                )
            }
        return arr.toString()
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        if (base == "." || base == ".." || base.contains("..")) return ""
        return base.replace(Regex("[\\r\\n\\u0000]"), "")
    }

    private fun parseQueryParams(queryString: String): Map<String, String> {
        if (queryString.isBlank()) return emptyMap()
        val map = mutableMapOf<String, String>()
        queryString.split('&').forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                map[k] = v
            }
        }
        return map
    }

    private fun readAsciiLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = out.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
    }

    private fun sendJson(output: OutputStream, status: Int, json: String) {
        sendResponse(output, status, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sendResponse(output: OutputStream, status: Int, contentType: String, body: ByteArray) {
        val statusText = when (status) {
            200 -> "OK"
            204 -> "No Content"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(StandardCharsets.UTF_8))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }

    private fun findLocalIpv4Addresses(): List<String> {
        val ips = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("169.254.")) {
                            ips += ip
                        }
                    }
                }
            }
        }
        return ips.sortedByDescending { it.startsWith("192.168.") || it.startsWith("10.") }
    }

    companion object {
        private const val UPLOAD_PAGE_HTML = """<!doctype html>
<html lang="ko">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>Sealion 7 Retro Hub - Wi-Fi 롬 업로더</title>
<style>
  body { background:#0a0e17; color:#f1f5f9; font-family:-apple-system,BlinkMacSystemFont,sans-serif; margin:0; padding:20px; }
  .wrap { max-width:560px; margin:0 auto; }
  .card { background:#121826; border:1px solid #28344d; border-radius:18px; padding:20px; margin-bottom:16px; }
  h1 { font-size:20px; margin:0 0 6px; color:#22d3ee; }
  p { font-size:14px; color:#94a3b8; margin:0 0 14px; }
  label { display:block; font-size:13px; color:#94a3b8; margin:12px 0 6px; font-weight:600; }
  select, input[type=file] { width:100%; box-sizing:border-box; padding:12px; border-radius:12px; background:#0a0e17; color:#f1f5f9; border:1px solid #28344d; font-size:15px; }
  button { width:100%; margin-top:16px; padding:14px; border:none; border-radius:14px; background:#00e5ff; color:#0a0e17; font-size:16px; font-weight:800; cursor:pointer; }
  button:disabled { opacity:0.5; }
  .bar-bg { width:100%; height:10px; background:#1a2235; border-radius:99px; overflow:hidden; margin-top:14px; display:none; }
  .bar-fill { height:100%; width:0%; background:#00e5ff; transition:width 0.1s; }
  #status { margin-top:10px; font-size:14px; color:#22d3ee; min-height:20px; }
  .item { display:flex; justify-content:space-between; align-items:center; padding:10px 0; border-bottom:1px solid #1f2a40; font-size:14px; }
  .badge { background:#1a2235; color:#22d3ee; padding:3px 8px; border-radius:8px; font-size:12px; margin-right:8px; font-weight:700; }
  .del { width:auto; margin:0; padding:6px 10px; font-size:12px; background:#ff5a5f; color:#fff; border-radius:8px; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <h1>BYD Sealion 7 Retro Hub</h1>
    <p>휴대폰에서 차량 앱 내부 저장소로 롬·표지·바이오스 파일을 무선 전송합니다.</p>
    <label for="target">1. 기종 / 저장 위치 선택</label>
    <select id="target">
      <option value="ARCADE|rom">오락실 (ARCADE - .zip)</option>
      <option value="FC|rom">패미컴 (FC - .nes, .zip)</option>
      <option value="SFC|rom">슈퍼패미컴 (SFC - .sfc, .smc, .zip)</option>
      <option value="GBA|rom">GBA (.gba, .zip)</option>
      <option value="PS1|rom">PS1 (.chd, .cue, .pbp)</option>
      <option value="BIOS|rom">바이오스 (BIOS - neogeo.zip, scph5501.bin 등)</option>
      <option value="ARCADE|media">표지 이미지 - 오락실 (media/.png, .jpg)</option>
      <option value="FC|media">표지 이미지 - 패미컴 (media/.png, .jpg)</option>
      <option value="SFC|media">표지 이미지 - 슈패 (media/.png, .jpg)</option>
      <option value="GBA|media">표지 이미지 - GBA (media/.png, .jpg)</option>
      <option value="PS1|media">표지 이미지 - PS1 (media/.png, .jpg)</option>
    </select>
    <label for="files">2. 전송할 파일 선택 (여러 개 가능)</label>
    <input id="files" type="file" multiple />
    <button id="uploadBtn" onclick="uploadAll()">차량으로 전송하기</button>
    <div class="bar-bg" id="barBg"><div class="bar-fill" id="barFill"></div></div>
    <div id="status"></div>
  </div>
  <div class="card">
    <h1>저장된 롬 / 바이오스 목록</h1>
    <div id="list">불러오는 중...</div>
  </div>
</div>
<script>
async function loadList() {
  const res = await fetch('/api/list');
  const items = await res.json();
  const el = document.getElementById('list');
  if (!items.length) { el.innerHTML = '<p>저장된 파일이 없습니다.</p>'; return; }
  el.innerHTML = items.map(it => {
    const mb = (it.size / (1024*1024)).toFixed(1) + ' MB';
    return '<div class="item"><div><span class="badge">' + it.target + '</span>' + it.name + ' <small style="color:#64748b">(' + mb + ')</small></div>'
      + '<button class="del" onclick="delFile(\'' + it.target + '\',\'' + encodeURIComponent(it.name) + '\')">삭제</button></div>';
  }).join('');
}
async function delFile(target, encName) {
  if (!confirm('삭제할까요?')) return;
  await fetch('/api/delete?target=' + encodeURIComponent(target) + '&name=' + encName, { method:'POST' });
  loadList();
}
function uploadOne(file, target, type, idx, total) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('POST', '/upload?target=' + encodeURIComponent(target) + '&type=' + encodeURIComponent(type) + '&name=' + encodeURIComponent(file.name));
    xhr.upload.onprogress = e => {
      if (e.lengthComputable) {
        const pct = Math.round((e.loaded / e.total) * 100);
        document.getElementById('barFill').style.width = pct + '%';
        document.getElementById('status').textContent = '(' + idx + '/' + total + ') ' + file.name + ' 전송 중... ' + pct + '%';
      }
    };
    xhr.onload = () => xhr.status === 200 ? resolve() : reject(new Error(xhr.responseText || 'HTTP ' + xhr.status));
    xhr.onerror = () => reject(new Error('네트워크 오류'));
    xhr.send(file);
  });
}
async function uploadAll() {
  const files = document.getElementById('files').files;
  if (!files.length) { alert('전송할 파일을 선택해 주세요.'); return; }
  const [target, type] = document.getElementById('target').value.split('|');
  const btn = document.getElementById('uploadBtn');
  btn.disabled = true;
  document.getElementById('barBg').style.display = 'block';
  try {
    for (let i = 0; i < files.length; i++) {
      await uploadOne(files[i], target, type, i + 1, files.length);
    }
    document.getElementById('status').textContent = '전송 완료! 차량 화면에 자동 반영되었습니다.';
    document.getElementById('files').value = '';
    loadList();
  } catch (err) {
    document.getElementById('status').textContent = '전송 실패: ' + err.message;
  } finally {
    btn.disabled = false;
  }
}
loadList();
</script>
</body>
</html>"""
    }
}
