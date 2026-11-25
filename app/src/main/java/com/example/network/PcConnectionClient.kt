package com.example.network

import android.content.Context
import android.net.Uri
import com.example.data.local.PairedPcEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed class PcConnectionState {
    data object Disconnected : PcConnectionState()
    data class Connecting(val targetName: String, val ip: String) : PcConnectionState()
    data class Connected(
        val pc: PairedPcEntity,
        val osType: String,
        val remoteSaveDir: String,
        val latencyMs: Long = 0L
    ) : PcConnectionState()
    data class Error(val message: String, val hint: String = "") : PcConnectionState()
}

sealed class PcInboundEvent {
    data class Info(val message: String) : PcInboundEvent()
    data class RemoteSaveDirUpdated(val path: String) : PcInboundEvent()
    data class ScreenshotSent(val message: String) : PcInboundEvent()
}

class PcConnectionClient(private val context: Context) {

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val transferHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private var activeWebSocket: WebSocket? = null
    private var activePc: PairedPcEntity? = null
    private var lastPingSentAt: Long = 0L

    private val _connectionState = MutableStateFlow<PcConnectionState>(PcConnectionState.Disconnected)
    val connectionState: StateFlow<PcConnectionState> = _connectionState.asStateFlow()

    private val _events = MutableSharedFlow<PcInboundEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<PcInboundEvent> = _events.asSharedFlow()

    fun connect(pc: PairedPcEntity, phoneServerUrl: String) {
        disconnect()
        activePc = pc
        _connectionState.value = PcConnectionState.Connecting(pc.name, pc.ipAddress)

        val wsUrl = "ws://${pc.ipAddress}:${pc.port}/ws"
        val request = try {
            Request.Builder()
                .url(wsUrl)
                .apply {
                    if (pc.pin.isNotBlank()) addHeader("X-LinkDesk-Pin", pc.pin)
                }
                .build()
        } catch (e: IllegalArgumentException) {
            _connectionState.value = PcConnectionState.Error(
                message = "Địa chỉ IP hoặc cổng không hợp lệ: ${pc.ipAddress}:${pc.port}",
                hint = "Chỉ nhập địa chỉ IP dạng 192.168.1.15 (không kèm khoảng trắng hay ký tự lạ)."
            )
            return
        }

        activeWebSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _connectionState.value = PcConnectionState.Connected(
                    pc = pc,
                    osType = pc.osType,
                    remoteSaveDir = pc.pcSavePath
                )
                if (phoneServerUrl.startsWith("http://")) {
                    sendJson(JSONObject().apply {
                        put("type", "register_phone")
                        put("url", phoneServerUrl)
                    })
                }
                sendPing()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    when (json.optString("type")) {
                        "hello" -> {
                            val current = _connectionState.value
                            val currentPc = activePc ?: pc
                            val updatedPc = currentPc.copy(
                                name = json.optString("pc_name", currentPc.name).ifBlank { currentPc.name },
                                osType = json.optString("os", currentPc.osType),
                                pcSavePath = json.optString("save_dir", currentPc.pcSavePath)
                            )
                            activePc = updatedPc
                            val latency = (current as? PcConnectionState.Connected)?.latencyMs ?: 0L
                            _connectionState.value = PcConnectionState.Connected(
                                pc = updatedPc,
                                osType = updatedPc.osType,
                                remoteSaveDir = updatedPc.pcSavePath,
                                latencyMs = latency
                            )
                            _events.tryEmit(PcInboundEvent.RemoteSaveDirUpdated(updatedPc.pcSavePath))
                        }
                        "pong" -> {
                            val now = System.currentTimeMillis()
                            val rtt = if (lastPingSentAt > 0L) (now - lastPingSentAt).coerceAtLeast(1L) else 0L
                            val current = _connectionState.value
                            if (current is PcConnectionState.Connected) {
                                _connectionState.value = current.copy(latencyMs = rtt)
                            }
                        }
                        "save_dir_updated" -> {
                            val newPath = json.optString("path", "")
                            val current = _connectionState.value
                            if (current is PcConnectionState.Connected && newPath.isNotBlank()) {
                                _connectionState.value = current.copy(remoteSaveDir = newPath)
                                _events.tryEmit(PcInboundEvent.RemoteSaveDirUpdated(newPath))
                            }
                        }
                        "screenshot_sent" -> {
                            _events.tryEmit(PcInboundEvent.ScreenshotSent("Đã chụp màn hình PC và lưu về điện thoại!"))
                        }
                        "error" -> {
                            _events.tryEmit(PcInboundEvent.Info(json.optString("message", "Lỗi từ PC Agent")))
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (activeWebSocket === webSocket) {
                    activeWebSocket = null
                    val (msg, hint) = classifyFailure(pc, t, response)
                    _connectionState.value = PcConnectionState.Error(message = msg, hint = hint)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (activeWebSocket === webSocket) {
                    activeWebSocket = null
                    _connectionState.value = PcConnectionState.Disconnected
                }
            }
        })
    }

    private fun classifyFailure(
        pc: PairedPcEntity,
        t: Throwable,
        response: Response?
    ): Pair<String, String> {
        if (response?.code == 401) {
            return "Mã PIN không đúng cho ${pc.ipAddress}:${pc.port}." to
                "Kiểm tra lại biến LINKDESK_PIN trên PC hoặc nhập đúng mã PIN."
        }
        return when (t) {
            is ConnectException ->
                "PC từ chối kết nối tại ${pc.ipAddress}:${pc.port}." to
                    "Hãy chạy 'python linkdesk_agent.py' trên PC trước, hoặc kiểm tra lại đúng cổng ${pc.port}."
            is SocketTimeoutException ->
                "Hết thời gian chờ khi gọi tới ${pc.ipAddress}:${pc.port}." to
                    "Kiểm tra 3 nguyên nhân phổ biến: (1) Tường lửa Windows đang chặn cổng ${pc.port}, (2) Nhập sai IP PC, hoặc (3) Điện thoại & PC khác mạng Wi-Fi."
            is NoRouteToHostException ->
                "Không tìm thấy đường mạng tới ${pc.ipAddress}." to
                    "Hai thiết bị phải cùng mạng Wi-Fi/LAN và tắt VPN. Hoặc dùng chế độ phát Wi-Fi từ điện thoại / cáp USB."
            is UnknownHostException ->
                "Không thể phân giải địa chỉ '${pc.ipAddress}'." to
                    "Hãy nhập trực tiếp địa chỉ IPv4 của PC (ví dụ 192.168.1.15)."
            else ->
                "Không thể kết nối tới ${pc.ipAddress}:${pc.port} (${t.localizedMessage ?: "Lỗi mạng"})." to
                    "Bấm 'Chẩn đoán kết nối' để kiểm tra nguyên nhân cụ thể, hoặc mở Web Portal trên trình duyệt PC để truyền tệp ngay."
        }
    }

    fun disconnect() {
        activeWebSocket?.close(1000, "User disconnected")
        activeWebSocket = null
        activePc = null
        _connectionState.value = PcConnectionState.Disconnected
    }

    fun isConnected(): Boolean = _connectionState.value is PcConnectionState.Connected

    fun sendPing() {
        lastPingSentAt = System.currentTimeMillis()
        sendJson(JSONObject().apply {
            put("type", "ping")
            put("ts", lastPingSentAt)
        })
    }

    fun sendMouseMove(dx: Float, dy: Float): Boolean = sendJson(JSONObject().apply {
        put("type", "mouse_move")
        put("dx", dx.toDouble())
        put("dy", dy.toDouble())
    })

    fun sendMouseClick(button: String = "left", clicks: Int = 1): Boolean = sendJson(JSONObject().apply {
        put("type", "mouse_click")
        put("button", button)
        put("clicks", clicks)
    })

    fun sendMouseDown(button: String = "left"): Boolean = sendJson(JSONObject().apply {
        put("type", "mouse_down")
        put("button", button)
    })

    fun sendMouseUp(button: String = "left"): Boolean = sendJson(JSONObject().apply {
        put("type", "mouse_up")
        put("button", button)
    })

    fun sendMouseScroll(dy: Int): Boolean = sendJson(JSONObject().apply {
        put("type", "mouse_scroll")
        put("dy", dy)
    })

    fun sendTypeText(text: String): Boolean = sendJson(JSONObject().apply {
        put("type", "type_text")
        put("text", text)
    })

    fun sendKeyPress(key: String): Boolean = sendJson(JSONObject().apply {
        put("type", "key_press")
        put("key", key)
    })

    fun sendHotkey(vararg keys: String): Boolean = sendJson(JSONObject().apply {
        put("type", "hotkey")
        put("keys", JSONArray(keys.toList()))
    })

    fun sendMediaAction(action: String): Boolean = sendJson(JSONObject().apply {
        put("type", "media")
        put("action", action)
    })

    fun sendSystemAction(action: String): Boolean = sendJson(JSONObject().apply {
        put("type", "system")
        put("action", action)
    })

    fun sendOpenUrl(url: String): Boolean = sendJson(JSONObject().apply {
        put("type", "open_url")
        put("url", url)
    })

    fun sendSyncPcSaveDir(path: String): Boolean = sendJson(JSONObject().apply {
        put("type", "set_save_dir")
        put("path", path)
    })

    fun requestPcScreenshot(phoneServerUrl: String): Boolean {
        if (phoneServerUrl.startsWith("http://")) {
            sendJson(JSONObject().apply {
                put("type", "register_phone")
                put("url", phoneServerUrl)
            })
        }
        return sendJson(JSONObject().apply { put("type", "screenshot") })
    }

    suspend fun uploadUriToPc(
        uri: Uri,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val pc = (connectionState.value as? PcConnectionState.Connected)?.pc
            ?: return@withContext Result.failure(IllegalStateException("Chưa kết nối PC Agent"))

        runCatching {
            val encodedName = URLEncoder.encode(fileName, "UTF-8")
            val url = "http://${pc.ipAddress}:${pc.port}/api/upload?filename=$encodedName"
            val mediaType = mimeType.toMediaTypeOrNull() ?: "application/octet-stream".toMediaTypeOrNull()

            val streamingBody = object : RequestBody() {
                override fun contentType(): MediaType? = mediaType
                override fun contentLength(): Long = if (totalBytes > 0L) totalBytes else -1L
                override fun writeTo(sink: BufferedSink) {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Không thể đọc tệp từ bộ nhớ máy")
                    input.use { stream ->
                        val buffer = ByteArray(64 * 1024)
                        var uploaded = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            sink.write(buffer, 0, read)
                            uploaded += read
                            if (totalBytes > 0L) {
                                onProgress((uploaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                        sink.flush()
                    }
                }
            }

            val req = Request.Builder()
                .url(url)
                .apply {
                    if (pc.pin.isNotBlank()) addHeader("X-LinkDesk-Pin", pc.pin)
                }
                .post(streamingBody)
                .build()

            transferHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("PC từ chối nhận tệp (HTTP ${resp.code})")
                }
                val bodyStr = resp.body?.string().orEmpty()
                val savedTo = runCatching { JSONObject(bodyStr).optString("saved_to", "") }.getOrDefault("")
                onProgress(1f)
                savedTo.ifBlank { pc.pcSavePath }
            }
        }
    }

    suspend fun sendTextToPc(text: String): Result<Unit> = withContext(Dispatchers.IO) {
        val pc = (connectionState.value as? PcConnectionState.Connected)?.pc
            ?: return@withContext Result.failure(IllegalStateException("Chưa kết nối PC Agent"))

        runCatching {
            val payload = JSONObject().apply { put("text", text) }.toString()
            val req = Request.Builder()
                .url("http://${pc.ipAddress}:${pc.port}/api/text")
                .apply {
                    if (pc.pin.isNotBlank()) addHeader("X-LinkDesk-Pin", pc.pin)
                }
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
                .build()
            transferHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Gửi văn bản thất bại (HTTP ${resp.code})")
                }
            }
        }
    }

    private fun sendJson(json: JSONObject): Boolean {
        val ws = activeWebSocket ?: return false
        return ws.send(json.toString())
    }
}
