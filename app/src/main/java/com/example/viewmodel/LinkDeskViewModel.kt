package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.LinkDeskRepository
import com.example.data.local.AppDatabase
import com.example.data.local.PairedPcEntity
import com.example.data.local.TransferDirection
import com.example.data.local.TransferItemEntity
import com.example.data.local.TransferItemType
import com.example.data.local.TransferStatus
import com.example.data.preferences.LinkDeskSettings
import com.example.data.preferences.SettingsRepository
import com.example.data.storage.FileStorageManager
import com.example.network.ActiveTransferProgress
import com.example.network.ConnectionDiagnosis
import com.example.network.DiscoveredPc
import com.example.network.LanDiscoveryManager
import com.example.network.LocalBridgeServer
import com.example.network.LocalServerStatus
import com.example.network.NetworkInterfaceInfo
import com.example.network.PcConnectionClient
import com.example.network.PcConnectionState
import com.example.network.PcInboundEvent
import com.example.network.ReversePairRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

enum class LinkDeskTab {
    CONNECT,
    REMOTE,
    TRANSFER,
    SETTINGS
}

enum class TransferFilterType {
    ALL,
    IMAGE,
    VIDEO,
    FILE,
    TEXT
}

class LinkDeskViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    private val repository = LinkDeskRepository(database.pairedPcDao(), database.transferItemDao())
    private val settingsRepository = SettingsRepository(application)
    private val fileStorageManager = FileStorageManager(application)
    private val discoveryManager = LanDiscoveryManager(application)
    private val pcClient = PcConnectionClient(application)

    private val _selectedTab = MutableStateFlow(LinkDeskTab.CONNECT)
    val selectedTab: StateFlow<LinkDeskTab> = _selectedTab.asStateFlow()

    val settings: StateFlow<LinkDeskSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, LinkDeskSettings())

    val pairedPcs: StateFlow<List<PairedPcEntity>> = repository.pairedPcs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val transferItems: StateFlow<List<TransferItemEntity>> = repository.transferItems
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pcConnectionState: StateFlow<PcConnectionState> = pcClient.connectionState

    private val _networkInterfaces = MutableStateFlow(discoveryManager.getAllLocalIpAddresses())
    val networkInterfaces: StateFlow<List<NetworkInterfaceInfo>> = _networkInterfaces.asStateFlow()

    private val _phoneIp = MutableStateFlow(discoveryManager.getLocalWifiIpAddress())
    val phoneIp: StateFlow<String> = _phoneIp.asStateFlow()

    private val _isEmulatorNetwork = MutableStateFlow(discoveryManager.isEmulatorNatIp(_phoneIp.value))
    val isEmulatorNetwork: StateFlow<Boolean> = _isEmulatorNetwork.asStateFlow()

    private val _isScanningLan = MutableStateFlow(false)
    val isScanningLan: StateFlow<Boolean> = _isScanningLan.asStateFlow()

    private val _discoveredPcs = MutableStateFlow<List<DiscoveredPc>>(emptyList())
    val discoveredPcs: StateFlow<List<DiscoveredPc>> = _discoveredPcs.asStateFlow()

    private val _isDiagnosing = MutableStateFlow(false)
    val isDiagnosing: StateFlow<Boolean> = _isDiagnosing.asStateFlow()

    private val _connectionDiagnosis = MutableStateFlow<ConnectionDiagnosis?>(null)
    val connectionDiagnosis: StateFlow<ConnectionDiagnosis?> = _connectionDiagnosis.asStateFlow()

    private val _transferFilter = MutableStateFlow(TransferFilterType.ALL)
    val transferFilter: StateFlow<TransferFilterType> = _transferFilter.asStateFlow()

    private val _outgoingProgress = MutableStateFlow<ActiveTransferProgress?>(null)

    private val _dragLocked = MutableStateFlow(false)
    val dragLocked: StateFlow<Boolean> = _dragLocked.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private val localServer = LocalBridgeServer(
        context = application,
        fileStorageManager = fileStorageManager,
        transferItemDao = database.transferItemDao(),
        settingsProvider = { settings.value },
        onIncomingNotification = { msg -> _snackbarMessages.tryEmit(msg) },
        onReversePairRequest = { req -> handleReversePairFromPc(req) }
    )

    val serverStatus: StateFlow<LocalServerStatus> = localServer.status

    val activeTransferProgress: StateFlow<ActiveTransferProgress?> = combine(
        _outgoingProgress,
        localServer.activeIncomingProgress
    ) { outgoing, incoming -> outgoing ?: incoming }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val filteredTransfers: StateFlow<List<TransferItemEntity>> = combine(
        transferItems,
        transferFilter
    ) { items, filter ->
        when (filter) {
            TransferFilterType.ALL -> items
            TransferFilterType.IMAGE -> items.filter { it.itemType == TransferItemType.IMAGE.name }
            TransferFilterType.VIDEO -> items.filter { it.itemType == TransferItemType.VIDEO.name }
            TransferFilterType.FILE -> items.filter { it.itemType == TransferItemType.FILE.name }
            TransferFilterType.TEXT -> items.filter { it.itemType == TransferItemType.TEXT.name }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            val initial = settingsRepository.settingsFlow.first()
            if (initial.autoStartServer) {
                localServer.start(initial.serverPort)
            }
        }

        viewModelScope.launch {
            pcClient.events.collect { event ->
                when (event) {
                    is PcInboundEvent.Info -> _snackbarMessages.emit(event.message)
                    is PcInboundEvent.RemoteSaveDirUpdated -> {
                        settingsRepository.updatePcSavePath(event.path)
                        val connected = pcClient.connectionState.value as? PcConnectionState.Connected
                        if (connected != null) {
                            repository.updatePcSavePath(connected.pc.id, event.path)
                        }
                    }
                    is PcInboundEvent.ScreenshotSent -> _snackbarMessages.emit(event.message)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        localServer.stop()
        pcClient.disconnect()
    }

    fun selectTab(tab: LinkDeskTab) {
        _selectedTab.value = tab
    }

    fun setTransferFilter(filter: TransferFilterType) {
        _transferFilter.value = filter
    }

    fun refreshLocalIp() {
        val interfaces = discoveryManager.getAllLocalIpAddresses()
        _networkInterfaces.value = interfaces
        val bestIp = interfaces.firstOrNull()?.ipAddress ?: "Chưa có Wi-Fi"
        _phoneIp.value = bestIp
        _isEmulatorNetwork.value = discoveryManager.isEmulatorNatIp(bestIp)
    }

    fun getDefaultSubnetPrefix(): String = discoveryManager.getSubnetPrefix(_phoneIp.value)

    fun getPhonePortalUrl(): String {
        val ip = _phoneIp.value
        val port = serverStatus.value.port.takeIf { it > 0 } ?: settings.value.serverPort
        return if (ip.contains('.')) "http://$ip:$port" else ""
    }

    fun toggleLocalServer() {
        if (serverStatus.value.isRunning) {
            localServer.stop()
            _snackbarMessages.tryEmit("Đã tắt máy chủ Web Portal trên điện thoại")
        } else {
            refreshLocalIp()
            localServer.start(settings.value.serverPort)
            _snackbarMessages.tryEmit("Đã bật máy chủ tại cổng ${settings.value.serverPort}")
        }
    }

    fun scanLanPcs() {
        if (_isScanningLan.value) return
        viewModelScope.launch {
            _isScanningLan.value = true
            refreshLocalIp()
            val found = discoveryManager.scanLanForPcs()
            _discoveredPcs.value = found
            _isScanningLan.value = false
            if (found.isEmpty()) {
                val hint = if (_isEmulatorNetwork.value) {
                    "Đang chạy trên mạng ảo trình giả lập (10.0.2.x). Hãy cài APK lên điện thoại thật chung Wi-Fi, hoặc nhập IP thủ công."
                } else {
                    "Không tìm thấy PC Agent (đã quét cả UDP lẫn TCP cổng 8767). Kiểm tra linkdesk_agent.py, tường lửa Windows hoặc nhập IP thủ công."
                }
                _snackbarMessages.emit(hint)
            } else {
                _snackbarMessages.emit("Đã tìm thấy ${found.size} máy tính sẵn sàng kết nối")
            }
        }
    }

    fun runConnectionDiagnosis(rawIp: String, port: Int, pin: String) {
        if (_isDiagnosing.value) return
        val cleaned = rawIp.trim()
        if (cleaned.isEmpty()) {
            _snackbarMessages.tryEmit("Vui lòng nhập địa chỉ IP máy tính cần kiểm tra")
            return
        }
        viewModelScope.launch {
            _isDiagnosing.value = true
            refreshLocalIp()
            _connectionDiagnosis.value = discoveryManager.diagnoseConnection(cleaned, port, pin)
            _isDiagnosing.value = false
        }
    }

    fun clearDiagnosis() {
        _connectionDiagnosis.value = null
    }

    private fun handleReversePairFromPc(req: ReversePairRequest) {
        viewModelScope.launch {
            refreshLocalIp()
            val entity = repository.saveOrUpdatePc(
                PairedPcEntity(
                    name = req.name,
                    ipAddress = req.ipAddress,
                    port = req.port,
                    pin = req.pin,
                    osType = req.osType,
                    pcSavePath = req.saveDir
                )
            )
            _snackbarMessages.emit("PC ${req.name} (${req.ipAddress}) vừa gửi yêu cầu ghép nối — đang kết nối…")
            pcClient.connect(entity, getPhonePortalUrl())
        }
    }

    fun connectToDiscoveredPc(discovered: DiscoveredPc, pin: String = "") {
        viewModelScope.launch {
            refreshLocalIp()
            val entity = repository.saveOrUpdatePc(
                PairedPcEntity(
                    name = discovered.name,
                    ipAddress = discovered.ipAddress,
                    port = discovered.port,
                    pin = pin,
                    osType = discovered.osType,
                    pcSavePath = discovered.saveDir
                )
            )
            pcClient.connect(entity, getPhonePortalUrl())
        }
    }

    fun connectManualPc(name: String, rawIp: String, port: Int, pin: String) {
        val parsed = discoveryManager.parseEndpointInput(rawIp, port)
        if (parsed.host.isBlank()) {
            _snackbarMessages.tryEmit("Vui lòng nhập địa chỉ IP máy tính hợp lệ")
            return
        }
        viewModelScope.launch {
            refreshLocalIp()
            val saved = repository.saveOrUpdatePc(
                PairedPcEntity(
                    name = name.trim().ifBlank { "PC (${parsed.host})" },
                    ipAddress = parsed.host,
                    port = parsed.port.coerceIn(1, 65535),
                    pin = pin.trim()
                )
            )
            pcClient.connect(saved, getPhonePortalUrl())
        }
    }

    fun connectSavedPc(pc: PairedPcEntity) {
        viewModelScope.launch {
            refreshLocalIp()
            val updated = repository.saveOrUpdatePc(pc)
            pcClient.connect(updated, getPhonePortalUrl())
        }
    }

    fun disconnectPc() {
        _dragLocked.value = false
        pcClient.disconnect()
        _snackbarMessages.tryEmit("Đã ngắt kết nối PC")
    }

    fun deleteSavedPc(pc: PairedPcEntity) {
        viewModelScope.launch {
            val current = pcConnectionState.value as? PcConnectionState.Connected
            if (current?.pc?.id == pc.id) {
                pcClient.disconnect()
            }
            repository.deletePc(pc.id)
        }
    }

    // --- Remote Control Actions ---

    fun sendTouchpadMove(rawDx: Float, rawDy: Float) {
        val scale = settings.value.touchpadSensitivity
        pcClient.sendMouseMove(rawDx * scale, rawDy * scale)
    }

    fun sendMouseClick(button: String = "left", clicks: Int = 1) {
        if (!pcClient.sendMouseClick(button, clicks)) {
            _snackbarMessages.tryEmit("Hãy kết nối PC Agent trước khi điều khiển chuột")
        }
    }

    fun toggleMouseDragLock() {
        if (!pcClient.isConnected()) {
            _snackbarMessages.tryEmit("Hãy kết nối PC Agent trước khi điều khiển chuột")
            return
        }
        val next = !_dragLocked.value
        _dragLocked.value = next
        if (next) pcClient.sendMouseDown("left") else pcClient.sendMouseUp("left")
    }

    fun sendScroll(deltaY: Float) {
        val dir = if (settings.value.naturalScrolling) 1 else -1
        val amount = (deltaY * 1.6f * dir).toInt()
        if (amount != 0) {
            pcClient.sendMouseScroll(amount)
        }
    }

    fun sendRemoteTypeText(text: String) {
        if (text.isBlank()) return
        if (!pcClient.sendTypeText(text)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent để gõ văn bản")
        }
    }

    fun sendKeyPress(key: String) {
        if (!pcClient.sendKeyPress(key)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent")
        }
    }

    fun sendHotkey(vararg keys: String) {
        if (!pcClient.sendHotkey(*keys)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent")
        }
    }

    fun sendMediaAction(action: String) {
        if (!pcClient.sendMediaAction(action)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent")
        }
    }

    fun sendSystemAction(action: String) {
        if (!pcClient.sendSystemAction(action)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent")
        } else {
            _snackbarMessages.tryEmit("Đã gửi lệnh hệ thống tới PC")
        }
    }

    fun sendOpenUrlOnPc(url: String) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) {
            url.trim()
        } else {
            "https://${url.trim()}"
        }
        if (!pcClient.sendOpenUrl(normalized)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent")
        } else {
            _snackbarMessages.tryEmit("Đã mở liên kết trên PC")
        }
    }

    fun requestPcScreenshot() {
        val portal = getPhonePortalUrl()
        if (!serverStatus.value.isRunning) {
            localServer.start(settings.value.serverPort)
        }
        if (!pcClient.requestPcScreenshot(portal)) {
            _snackbarMessages.tryEmit("Chưa kết nối PC Agent để chụp màn hình")
        } else {
            _snackbarMessages.tryEmit("Đang yêu cầu PC chụp màn hình…")
        }
    }

    // --- Bidirectional File, Video, Image & Text Transfers ---

    fun sendUrisToPc(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val connected = pcClient.connectionState.value as? PcConnectionState.Connected
            for (uri in uris) {
                runCatching {
                    getApplication<Application>().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val meta = fileStorageManager.inspectUri(uri)
                val uid = UUID.randomUUID().toString()
                val peerLabel = connected?.pc?.name ?: "Web Portal PC"
                val destFolder = connected?.remoteSaveDir ?: "Sẵn sàng tải trên Web Portal"

                repository.recordTransfer(
                    TransferItemEntity(
                        transferUid = uid,
                        direction = TransferDirection.SENT.name,
                        itemType = meta.itemType.name,
                        title = meta.displayName,
                        mimeType = meta.mimeType,
                        fileSizeBytes = meta.sizeBytes,
                        localUri = uri.toString(),
                        savedFolderLabel = destFolder,
                        peerName = peerLabel,
                        status = if (connected != null) TransferStatus.IN_PROGRESS.name else TransferStatus.COMPLETED.name,
                        progress = if (connected != null) 0f else 1f
                    )
                )

                if (connected != null) {
                    _outgoingProgress.value = ActiveTransferProgress(
                        title = meta.displayName,
                        direction = TransferDirection.SENT,
                        progress = 0f,
                        bytesTransferred = 0L,
                        totalBytes = meta.sizeBytes
                    )
                    val result = pcClient.uploadUriToPc(
                        uri = uri,
                        fileName = meta.displayName,
                        mimeType = meta.mimeType,
                        totalBytes = meta.sizeBytes,
                        onProgress = { pct ->
                            _outgoingProgress.value = ActiveTransferProgress(
                                title = meta.displayName,
                                direction = TransferDirection.SENT,
                                progress = pct,
                                bytesTransferred = (meta.sizeBytes * pct).toLong(),
                                totalBytes = meta.sizeBytes
                            )
                        }
                    )
                    _outgoingProgress.value = null
                    result.onSuccess {
                        repository.updateTransferProgress(uid, TransferStatus.COMPLETED.name, 1f)
                        _snackbarMessages.emit("Đã gửi ${meta.displayName} tới ${connected.pc.name}")
                    }.onFailure { err ->
                        repository.updateTransferProgress(uid, TransferStatus.FAILED.name, 0f)
                        _snackbarMessages.emit("Lỗi gửi ${meta.displayName}: ${err.localizedMessage}")
                    }
                } else {
                    _snackbarMessages.emit("Đã đưa ${meta.displayName} lên Web Portal để PC tải về")
                }
            }
        }
    }

    fun sendTextSnippetToPc(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val connected = pcClient.connectionState.value as? PcConnectionState.Connected
            val uid = UUID.randomUUID().toString()
            val preview = if (clean.length > 52) clean.take(52) + "…" else clean
            val status = if (connected != null) {
                val res = pcClient.sendTextToPc(clean)
                if (res.isSuccess) {
                    _snackbarMessages.emit("Đã gửi văn bản tới Clipboard của ${connected.pc.name}")
                    TransferStatus.COMPLETED
                } else {
                    _snackbarMessages.emit("Lỗi gửi văn bản: ${res.exceptionOrNull()?.localizedMessage}")
                    TransferStatus.FAILED
                }
            } else {
                _snackbarMessages.emit("Đã chia sẻ văn bản lên Web Portal để PC xem")
                TransferStatus.COMPLETED
            }

            repository.recordTransfer(
                TransferItemEntity(
                    transferUid = uid,
                    direction = TransferDirection.SENT.name,
                    itemType = TransferItemType.TEXT.name,
                    title = preview,
                    textContent = clean,
                    mimeType = "text/plain",
                    fileSizeBytes = clean.toByteArray().size.toLong(),
                    savedFolderLabel = if (connected != null) "Clipboard PC" else "Web Portal",
                    peerName = connected?.pc?.name ?: "Web Portal PC",
                    status = status.name,
                    progress = if (status == TransferStatus.COMPLETED) 1f else 0f
                )
            )
        }
    }

    fun deleteTransferItem(item: TransferItemEntity) {
        viewModelScope.launch {
            repository.deleteTransfer(item.id)
        }
    }

    fun clearAllTransfers() {
        viewModelScope.launch {
            repository.clearTransfers()
            _snackbarMessages.emit("Đã xóa toàn bộ lịch sử truyền tải")
        }
    }

    // --- Storage Location & Settings ---

    fun onCustomSaveFolderSelected(treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            getApplication<Application>().contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val label = fileStorageManager.formatTreeUriDisplayName(treeUri)
        viewModelScope.launch {
            settingsRepository.updateSaveLocation(treeUri.toString(), label)
            _snackbarMessages.emit("Đã đặt thư mục lưu: $label")
        }
    }

    fun resetDefaultSaveFolder() {
        viewModelScope.launch {
            settingsRepository.resetSaveLocation()
            _snackbarMessages.emit("Đã khôi phục vị trí lưu mặc định Downloads/LinkDesk")
        }
    }

    fun setOrganizeByType(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateOrganizeByType(enabled) }
    }

    fun updateAndSyncPcSavePath(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            settingsRepository.updatePcSavePath(clean)
            if (pcClient.sendSyncPcSaveDir(clean)) {
                _snackbarMessages.emit("Đã đồng bộ thư mục lưu trên PC: $clean")
            } else {
                _snackbarMessages.emit("Đã lưu đường dẫn PC (sẽ áp dụng khi kết nối PC Agent)")
            }
        }
    }

    fun updateDeviceName(name: String) {
        viewModelScope.launch { settingsRepository.updateDeviceName(name) }
    }

    fun updateServerPort(port: Int) {
        viewModelScope.launch {
            settingsRepository.updateServerPort(port)
            if (serverStatus.value.isRunning) {
                localServer.start(port.coerceIn(1024, 65535))
            }
            _snackbarMessages.emit("Đã cập nhật cổng máy chủ: ${port.coerceIn(1024, 65535)}")
        }
    }

    fun setRequirePin(required: Boolean) {
        viewModelScope.launch { settingsRepository.updateRequirePin(required) }
    }

    fun regeneratePin() {
        viewModelScope.launch {
            val newPin = settingsRepository.regeneratePin()
            _snackbarMessages.emit("Mã PIN mới: $newPin")
        }
    }

    fun setTouchpadSensitivity(value: Float) {
        viewModelScope.launch { settingsRepository.updateTouchpadSensitivity(value) }
    }

    fun setNaturalScrolling(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateNaturalScrolling(enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.updateDarkTheme(enabled) }
    }
}
