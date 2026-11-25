package com.example.network

import android.content.Context
import android.net.Uri
import com.example.data.local.TransferDirection
import com.example.data.local.TransferItemDao
import com.example.data.local.TransferItemEntity
import com.example.data.local.TransferItemType
import com.example.data.local.TransferStatus
import com.example.data.preferences.LinkDeskSettings
import com.example.data.storage.FileStorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

data class LocalServerStatus(
    val isRunning: Boolean = false,
    val port: Int = 8765,
    val errorMessage: String? = null
)

data class ActiveTransferProgress(
    val title: String,
    val direction: TransferDirection,
    val progress: Float,
    val bytesTransferred: Long,
    val totalBytes: Long
)

data class ReversePairRequest(
    val name: String,
    val ipAddress: String,
    val port: Int,
    val osType: String,
    val saveDir: String,
    val pin: String
)

class LocalBridgeServer(
    private val context: Context,
    private val fileStorageManager: FileStorageManager,
    private val transferItemDao: TransferItemDao,
    private val settingsProvider: () -> LinkDeskSettings,
    private val onIncomingNotification: (String) -> Unit,
    private val onReversePairRequest: (ReversePairRequest) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    private val _status = MutableStateFlow(LocalServerStatus())
    val status: StateFlow<LocalServerStatus> = _status.asStateFlow()

    private val _activeIncomingProgress = MutableStateFlow<ActiveTransferProgress?>(null)
    val activeIncomingProgress: StateFlow<ActiveTransferProgress?> = _activeIncomingProgress.asStateFlow()

    fun start(port: Int) {
        stop()
        acceptJob = scope.launch {
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByName("0.0.0.0"), port))
                }
                serverSocket = socket
                _status.value = LocalServerStatus(isRunning = true, port = port, errorMessage = null)

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleClient(client) }
                }
            } catch (e: Exception) {
                _status.value = LocalServerStatus(
                    isRunning = false,
                    port = port,
                    errorMessage = "Không thể mở cổng $port: ${e.localizedMessage ?: "Lỗi mạng"}"
                )
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _status.value = _status.value.copy(isRunning = false, errorMessage = null)
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 60_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readAsciiLine(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val rawTarget = parts[1]

            val headers = linkedMapOf<String, String>()
            while (true) {
                val line = readAsciiLine(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    headers[line.substring(0, colon).trim().lowercase()] =
                        line.substring(colon + 1).trim()
                }
            }

            // Support HTTP 100-continue for large uploads from PC browsers / clients
            if (headers["expect"]?.equals("100-continue", ignoreCase = true) == true) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.UTF_8))
                output.flush()
            }

            val path = rawTarget.substringBefore('?')
            val queryParams = parseQuery(rawTarget.substringAfter('?', ""))
            val settings = settingsProvider()

            // CORS preflight
            if (method == "OPTIONS") {
                sendTextResponse(output, 204, "No Content", "text/plain", "")
                return
            }

            // PIN validation for API endpoints if enabled
            val isProtectedApi = path.startsWith("/api/") && path != "/api/status" && path != "/api/ping"
            if (isProtectedApi && settings.requirePin) {
                val providedPin = headers["x-linkdesk-pin"] ?: queryParams["pin"].orEmpty()
                if (providedPin != settings.pinCode) {
                    sendJson(output, 401, JSONObject().apply {
                        put("ok", false)
                        put("error", "Mã PIN không đúng")
                    })
                    return
                }
            }

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    sendTextResponse(output, 200, "OK", "text/html; charset=utf-8", buildWebPortalHtml(settings))
                }
                method == "GET" && (path == "/api/status" || path == "/api/ping") -> {
                    sendJson(output, 200, JSONObject().apply {
                        put("ok", true)
                        put("deviceName", settings.deviceName)
                        put("requirePin", settings.requirePin)
                        put("saveFolder", settings.saveFolderDisplayName)
                    })
                }
                method == "POST" && path == "/api/pair" -> {
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                    val bodyBytes = readFixedBytes(input, contentLength.coerceAtMost(256 * 1024))
                    val json = runCatching { JSONObject(String(bodyBytes, Charsets.UTF_8)) }.getOrNull()
                    val remoteIp = client.inetAddress?.hostAddress ?: ""
                    val pcIp = json?.optString("ip")?.takeIf { it.isNotBlank() } ?: remoteIp
                    val pcPort = json?.optInt("port", LanDiscoveryManager.DEFAULT_AGENT_PORT)
                        ?: LanDiscoveryManager.DEFAULT_AGENT_PORT
                    val pcName = json?.optString("name")?.takeIf { it.isNotBlank() } ?: "PC ($pcIp)"
                    val pcOs = json?.optString("os")?.takeIf { it.isNotBlank() } ?: "Desktop"
                    val pcSaveDir = json?.optString("save_dir")?.takeIf { it.isNotBlank() } ?: "~/Downloads/LinkDesk"
                    val pcPin = json?.optString("pin").orEmpty()

                    if (pcIp.isNotBlank()) {
                        onReversePairRequest(
                            ReversePairRequest(
                                name = pcName,
                                ipAddress = pcIp,
                                port = pcPort,
                                osType = pcOs,
                                saveDir = pcSaveDir,
                                pin = pcPin
                            )
                        )
                        sendJson(output, 200, JSONObject().apply {
                            put("ok", true)
                            put("pairedIp", pcIp)
                            put("pairedPort", pcPort)
                        })
                    } else {
                        sendJson(output, 400, JSONObject().apply {
                            put("ok", false)
                            put("error", "Thiếu địa chỉ IP của PC")
                        })
                    }
                }
                method == "GET" && path == "/agent" -> {
                    val scriptBytes = PcAgentScriptProvider.buildAgentScript().toByteArray(Charsets.UTF_8)
                    val respHeader = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: text/x-python; charset=utf-8\r\n")
                        append("Content-Disposition: attachment; filename=\"linkdesk_agent.py\"\r\n")
                        append("Content-Length: ${scriptBytes.size}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(respHeader.toByteArray(Charsets.UTF_8))
                    output.write(scriptBytes)
                    output.flush()
                }
                method == "GET" && path == "/api/outbox" -> {
                    val items = transferItemDao.getRecentSentItems()
                    val arr = JSONArray()
                    items.forEach { item ->
                        arr.put(JSONObject().apply {
                            put("uid", item.transferUid)
                            put("title", item.title)
                            put("itemType", item.itemType)
                            put("textContent", item.textContent)
                            put("mimeType", item.mimeType)
                            put("sizeBytes", item.fileSizeBytes)
                            put("timestamp", item.timestamp)
                        })
                    }
                    sendJson(output, 200, JSONObject().apply {
                        put("ok", true)
                        put("items", arr)
                    })
                }
                method == "GET" && path.startsWith("/api/download/") -> {
                    val uid = path.removePrefix("/api/download/").trim()
                    handleDownloadOutboxItem(uid, output)
                }
                method == "POST" && path == "/api/text" -> {
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
                    val bodyBytes = readFixedBytes(input, contentLength.coerceAtMost(2 * 1024 * 1024))
                    val bodyText = String(bodyBytes, Charsets.UTF_8)
                    val parsedText = runCatching {
                        JSONObject(bodyText).optString("text", bodyText)
                    }.getOrDefault(bodyText).trim()

                    if (parsedText.isNotEmpty()) {
                        val previewTitle = if (parsedText.length > 48) {
                            parsedText.take(48) + "…"
                        } else {
                            parsedText
                        }
                        transferItemDao.insert(
                            TransferItemEntity(
                                transferUid = UUID.randomUUID().toString(),
                                direction = TransferDirection.RECEIVED.name,
                                itemType = TransferItemType.TEXT.name,
                                title = previewTitle,
                                textContent = parsedText,
                                mimeType = "text/plain",
                                fileSizeBytes = parsedText.toByteArray().size.toLong(),
                                savedFolderLabel = "Lịch sử văn bản",
                                peerName = "PC (${client.inetAddress?.hostAddress ?: "LAN"})",
                                status = TransferStatus.COMPLETED.name,
                                progress = 1f
                            )
                        )
                        onIncomingNotification("Đã nhận văn bản mới từ PC")
                    }
                    sendJson(output, 200, JSONObject().apply { put("ok", true) })
                }
                method == "POST" && path == "/api/upload" -> {
                    val contentLength = headers["content-length"]?.toLongOrNull() ?: -1L
                    val fileName = queryParams["filename"]
                        ?: headers["x-file-name"]?.let { URLDecoder.decode(it, "UTF-8") }
                        ?: "pc_file_${System.currentTimeMillis()}"
                    val mimeType = queryParams["mime"] ?: headers["content-type"]
                    val peerIp = client.inetAddress?.hostAddress ?: "LAN"

                    try {
                        _activeIncomingProgress.value = ActiveTransferProgress(
                            title = fileName,
                            direction = TransferDirection.RECEIVED,
                            progress = 0f,
                            bytesTransferred = 0L,
                            totalBytes = contentLength.coerceAtLeast(0L)
                        )
                        val saved = fileStorageManager.saveIncomingStream(
                            rawFileName = fileName,
                            rawMimeType = mimeType,
                            inputStream = input,
                            expectedBytes = contentLength,
                            settings = settings,
                            onProgress = { readBytes, total ->
                                val pct = if (total > 0L) (readBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                _activeIncomingProgress.value = ActiveTransferProgress(
                                    title = fileName,
                                    direction = TransferDirection.RECEIVED,
                                    progress = pct,
                                    bytesTransferred = readBytes,
                                    totalBytes = total
                                )
                            }
                        )
                        transferItemDao.insert(
                            TransferItemEntity(
                                transferUid = UUID.randomUUID().toString(),
                                direction = TransferDirection.RECEIVED.name,
                                itemType = saved.itemType.name,
                                title = saved.fileName,
                                mimeType = saved.mimeType,
                                fileSizeBytes = saved.sizeBytes,
                                localUri = saved.uriString,
                                savedFolderLabel = saved.savedFolderLabel,
                                peerName = "PC ($peerIp)",
                                status = TransferStatus.COMPLETED.name,
                                progress = 1f
                            )
                        )
                        onIncomingNotification("Đã nhận ${saved.fileName} → ${saved.savedFolderLabel}")
                        sendJson(output, 200, JSONObject().apply {
                            put("ok", true)
                            put("fileName", saved.fileName)
                            put("savedFolder", saved.savedFolderLabel)
                            put("sizeBytes", saved.sizeBytes)
                        })
                    } catch (e: Exception) {
                        sendJson(output, 500, JSONObject().apply {
                            put("ok", false)
                            put("error", e.localizedMessage ?: "Lỗi lưu tệp")
                        })
                    } finally {
                        _activeIncomingProgress.value = null
                    }
                }
                else -> {
                    sendTextResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "404 Not Found")
                }
            }
        }
    }

    private suspend fun handleDownloadOutboxItem(uid: String, output: OutputStream) {
        val item = transferItemDao.findByUid(uid)
        if (item == null || item.localUri.isBlank()) {
            sendTextResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Không tìm thấy tệp")
            return
        }
        val uri = Uri.parse(item.localUri)
        val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        if (input == null) {
            sendTextResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Không thể mở tệp gốc")
            return
        }
        input.use { stream ->
            val encodedName = URLEncoder.encode(item.title, "UTF-8").replace("+", "%20")
            val header = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ${item.mimeType.ifBlank { "application/octet-stream" }}\r\n")
                append("Content-Disposition: attachment; filename*=UTF-8''$encodedName\r\n")
                if (item.fileSizeBytes > 0L) {
                    append("Content-Length: ${item.fileSizeBytes}\r\n")
                }
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            output.write(header.toByteArray(Charsets.UTF_8))
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
            }
            output.flush()
        }
    }

    private fun readAsciiLine(input: InputStream): String? {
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
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            out.write(b)
            prev = b
        }
    }

    private fun readFixedBytes(input: InputStream, length: Long): ByteArray {
        if (length <= 0L) return ByteArray(0)
        val out = ByteArrayOutputStream(length.toInt())
        val buf = ByteArray(8192)
        var rem = length
        while (rem > 0L) {
            val read = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
            if (read <= 0) break
            out.write(buf, 0, read)
            rem -= read
        }
        return out.toByteArray()
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }

    private fun sendJson(output: OutputStream, status: Int, json: JSONObject) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Error"
        }
        sendTextResponse(output, status, reason, "application/json; charset=utf-8", json.toString())
    }

    private fun sendTextResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: String
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Content-Type, X-LinkDesk-Pin, X-File-Name\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    private fun buildWebPortalHtml(settings: LinkDeskSettings): String = """
<!DOCTYPE html>
<html lang="vi">
<head>
<meta charset="UTF-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>LinkDesk Portal — ${settings.deviceName}</title>
<style>
  body { margin:0; font-family: system-ui, -apple-system, sans-serif; background:#0B101B; color:#F1F5F9; padding:24px; }
  .wrap { max-width:820px; margin:0 auto; }
  .card { background:#131B2E; border:1px solid #1E293B; border-radius:18px; padding:20px; margin-bottom:18px; }
  h1 { margin:0 0 6px; font-size:24px; color:#00D4FF; }
  .sub { color:#94A3B8; font-size:14px; margin:0 0 12px; }
  .badge { display:inline-block; background:#0A3D31; color:#22D3A6; padding:4px 10px; border-radius:999px; font-size:12px; font-weight:600; }
  input, textarea { width:100%; box-sizing:border-box; background:#0B101B; border:1px solid #334155; color:#F1F5F9; border-radius:12px; padding:12px; font-size:14px; }
  button, .btn { background:#00D4FF; color:#001F29; border:none; border-radius:12px; padding:11px 18px; font-weight:700; cursor:pointer; text-decoration:none; display:inline-block; }
  .btn-alt { background:#1F2C47; color:#F1F5F9; }
  .btn-em { background:#22D3A6; color:#00291F; }
  .drop { border:2px dashed #334155; border-radius:16px; padding:28px; text-align:center; margin-top:12px; cursor:pointer; transition: border-color .2s, background .2s; }
  .drop.over { border-color:#00D4FF; background:#0E1E33; }
  .row { display:flex; gap:10px; align-items:center; flex-wrap:wrap; margin-top:12px; }
  .item { display:flex; justify-content:space-between; align-items:center; padding:12px; border-radius:12px; background:#182238; margin-top:10px; gap:10px; }
  #log { color:#22D3A6; font-size:13px; margin-top:10px; min-height:20px; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <span class="badge">Đã kết nối trực tiếp tới điện thoại</span>
    <h1>LinkDesk — ${settings.deviceName}</h1>
    <p class="sub">Thư mục lưu trên điện thoại: <b>${settings.saveFolderDisplayName}</b></p>
    ${if (settings.requirePin) "<div class='row'><input id='pin' placeholder='Nhập mã PIN 6 số trên điện thoại' style='max-width:280px'/></div>" else ""}
    <div class="row">
      <a class="btn btn-alt" href="/agent">Tải LinkDesk PC Agent (.py)</a>
      <button class="btn-em" onclick="pairThisPc()">Ghép nối ngược PC này với điện thoại</button>
    </div>
  </div>

  <div class="card">
    <h3>Gửi ảnh, video, tệp tin từ PC → Điện thoại</h3>
    <div id="dropZone" class="drop" onclick="document.getElementById('fileInput').click()">
      Chọn hoặc kéo thả nhiều tệp (Video, Ảnh, PDF, ZIP...) vào đây
      <input id="fileInput" type="file" multiple style="display:none" />
    </div>
    <div id="log"></div>
  </div>

  <div class="card">
    <h3>Gửi văn bản / liên kết từ PC → Điện thoại</h3>
    <textarea id="txt" rows="3" placeholder="Dán văn bản hoặc đường dẫn cần gửi sang điện thoại..."></textarea>
    <div class="row"><button onclick="sendText()">Gửi văn bản</button></div>
  </div>

  <div class="card">
    <h3>Dữ liệu đã gửi từ Điện thoại → PC</h3>
    <div id="outbox">Đang tải...</div>
  </div>
</div>
<script>
const headers = () => {
  const pinEl = document.getElementById('pin');
  return pinEl && pinEl.value ? {'X-LinkDesk-Pin': pinEl.value.trim()} : {};
};
async function uploadFiles(files) {
  const log = document.getElementById('log');
  for (const f of files) {
    log.textContent = 'Đang gửi ' + f.name + ' (' + (f.size / 1048576).toFixed(1) + ' MB)...';
    try {
      const res = await fetch('/api/upload?filename=' + encodeURIComponent(f.name) + '&mime=' + encodeURIComponent(f.type || 'application/octet-stream'), {
        method: 'POST', headers: headers(), body: f
      });
      const j = await res.json();
      log.textContent = j.ok ? ('Đã lưu ' + j.fileName + ' vào ' + j.savedFolder) : ('Lỗi: ' + (j.error || res.status));
    } catch (e) {
      log.textContent = 'Lỗi tải lên: ' + e;
    }
  }
}
document.getElementById('fileInput').addEventListener('change', e => uploadFiles(e.target.files));
const dz = document.getElementById('dropZone');
dz.addEventListener('dragover', e => { e.preventDefault(); dz.classList.add('over'); });
dz.addEventListener('dragleave', () => dz.classList.remove('over'));
dz.addEventListener('drop', e => { e.preventDefault(); dz.classList.remove('over'); if (e.dataTransfer.files.length) uploadFiles(e.dataTransfer.files); });

async function pairThisPc() {
  const log = document.getElementById('log');
  const res = await fetch('/api/pair', {
    method: 'POST',
    headers: Object.assign({'Content-Type': 'application/json'}, headers()),
    body: JSON.stringify({ name: 'PC của tôi', port: 8767, os: navigator.platform || 'Desktop' })
  });
  const j = await res.json();
  log.textContent = j.ok ? ('Đã gửi tín hiệu ghép nối tới điện thoại cho PC ' + j.pairedIp + ':' + j.pairedPort + '!') : ('Lỗi ghép nối: ' + (j.error || res.status));
}

async function sendText() {
  const el = document.getElementById('txt');
  if (!el.value.trim()) return;
  const res = await fetch('/api/text', {
    method: 'POST',
    headers: Object.assign({'Content-Type': 'application/json'}, headers()),
    body: JSON.stringify({text: el.value})
  });
  const j = await res.json();
  document.getElementById('log').textContent = j.ok ? 'Đã gửi văn bản sang điện thoại!' : ('Lỗi: ' + j.error);
  if (j.ok) el.value = '';
}
async function loadOutbox() {
  const box = document.getElementById('outbox');
  try {
    const res = await fetch('/api/outbox', {headers: headers()});
    const j = await res.json();
    if (!j.ok || !j.items || !j.items.length) {
      box.innerHTML = '<p class="sub">Chưa có tệp hoặc văn bản nào gửi từ điện thoại.</p>';
      return;
    }
    const pinQ = (document.getElementById('pin')?.value || '') ? '?pin=' + encodeURIComponent(document.getElementById('pin').value) : '';
    box.innerHTML = j.items.map(it => it.itemType === 'TEXT'
      ? '<div class="item"><div><b>Văn bản:</b> ' + it.textContent.replace(/</g,'&lt;') + '</div></div>'
      : '<div class="item"><div><b>' + it.title + '</b></div><a class="btn" href="/api/download/' + it.uid + pinQ + '">Tải về PC</a></div>'
    ).join('');
  } catch(e) { box.textContent = 'Nhập PIN hoặc tải lại để xem.'; }
}
loadOutbox();
setInterval(loadOutbox, 4000);
</script>
</body>
</html>
""".trimIndent()
}
