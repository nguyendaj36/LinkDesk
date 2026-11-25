package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.PairedPcEntity
import com.example.data.preferences.LinkDeskSettings
import com.example.network.ConnectionDiagnosis
import com.example.network.DiscoveredPc
import com.example.network.LocalServerStatus
import com.example.network.NetworkInterfaceInfo
import com.example.network.PcAgentScriptProvider
import com.example.network.PcConnectionState
import com.example.ui.theme.MonoCodeStyle
import com.example.ui.theme.MonoLargeStyle

@Composable
fun ConnectScreen(
    phoneIp: String,
    networkInterfaces: List<NetworkInterfaceInfo>,
    isEmulatorNetwork: Boolean,
    defaultSubnetPrefix: String,
    portalUrl: String,
    serverStatus: LocalServerStatus,
    pcConnectionState: PcConnectionState,
    isScanningLan: Boolean,
    discoveredPcs: List<DiscoveredPc>,
    savedPcs: List<PairedPcEntity>,
    settings: LinkDeskSettings,
    isDiagnosing: Boolean,
    connectionDiagnosis: ConnectionDiagnosis?,
    onRefreshIp: () -> Unit,
    onToggleServer: () -> Unit,
    onScanLan: () -> Unit,
    onRunDiagnosis: (ip: String, port: Int, pin: String) -> Unit,
    onClearDiagnosis: () -> Unit,
    onConnectDiscovered: (DiscoveredPc) -> Unit,
    onConnectManual: (name: String, ip: String, port: Int, pin: String) -> Unit,
    onConnectSaved: (PairedPcEntity) -> Unit,
    onDisconnectPc: () -> Unit,
    onDeleteSavedPc: (PairedPcEntity) -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }
    var showPcGuideDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Hero Bridge Banner
            item {
                ConnectHeroBanner(
                    pcConnectionState = pcConnectionState,
                    onDisconnectPc = onDisconnectPc
                )
            }

            // 1b. Smart Network Warning (No Wi-Fi or Emulator NAT 10.0.2.x)
            if (!phoneIp.contains('.') || isEmulatorNetwork) {
                item {
                    NetworkEnvironmentBanner(
                        phoneIp = phoneIp,
                        isEmulator = isEmulatorNetwork,
                        onOpenGuide = { showPcGuideDialog = true }
                    )
                }
            }

            // 2. Phone Built-in Web Portal Server Card
            item {
                PhoneWebPortalCard(
                    phoneIp = phoneIp,
                    networkInterfaces = networkInterfaces,
                    portalUrl = portalUrl,
                    serverStatus = serverStatus,
                    settings = settings,
                    onRefreshIp = onRefreshIp,
                    onToggleServer = onToggleServer,
                    onCopyUrl = { urlToCopy ->
                        if (urlToCopy.isNotBlank()) {
                            copyToClipboard(context, "LinkDesk Portal", urlToCopy)
                            onShowMessage("Đã sao chép địa chỉ: $urlToCopy")
                        }
                    }
                )
            }

            // 3. Quick Discovery & Setup Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onScanLan,
                            enabled = !isScanningLan,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("scan_lan_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (isScanningLan) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_scanning), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_scan_pc), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        FilledTonalButton(
                            onClick = {
                                onClearDiagnosis()
                                showManualDialog = true
                            },
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("manual_connect_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_manual_connect))
                        }
                    }

                    OutlinedButton(
                        onClick = { showPcGuideDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pc_agent_guide_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    ) {
                        Icon(
                            Icons.Filled.Terminal,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Cài PC Agent, Mở tường lửa Windows & Kết nối cáp USB", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // 4. Actionable Connection Error Card with Troubleshooter trigger
            if (pcConnectionState is PcConnectionState.Error) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = pcConnectionState.message,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (pcConnectionState.hint.isNotBlank()) {
                                Text(
                                    text = pcConnectionState.hint,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        onClearDiagnosis()
                                        showManualDialog = true
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Chẩn đoán kết nối")
                                }
                                TextButton(onClick = { showPcGuideDialog = true }) {
                                    Text("Xem cách sửa lỗi", color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }
                }
            }

            // 5. Discovered LAN PCs
            if (discoveredPcs.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.discovered_pcs_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                items(discoveredPcs, key = { "${it.ipAddress}:${it.port}" }) { pc ->
                    DiscoveredPcCard(pc = pc, onConnect = { onConnectDiscovered(pc) })
                }
            }

            // 6. Saved PCs
            item {
                Text(
                    text = stringResource(R.string.saved_pcs_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (savedPcs.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Filled.Devices,
                                contentDescription = stringResource(R.string.cd_pc_device),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = stringResource(R.string.no_saved_pcs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(savedPcs, key = { it.id }) { pc ->
                    val isCurrent = (pcConnectionState as? PcConnectionState.Connected)?.pc?.ipAddress == pc.ipAddress &&
                        (pcConnectionState as? PcConnectionState.Connected)?.pc?.port == pc.port
                    SavedPcCard(
                        pc = pc,
                        isConnected = isCurrent,
                        onConnect = { onConnectSaved(pc) },
                        onDisconnect = onDisconnectPc,
                        onDelete = { onDeleteSavedPc(pc) }
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showManualDialog) {
        ManualConnectDialog(
            initialIpPrefix = defaultSubnetPrefix,
            isDiagnosing = isDiagnosing,
            diagnosis = connectionDiagnosis,
            onDiagnose = onRunDiagnosis,
            onDismiss = {
                onClearDiagnosis()
                showManualDialog = false
            },
            onConfirm = { name, ip, port, pin ->
                onClearDiagnosis()
                showManualDialog = false
                onConnectManual(name, ip, port, pin)
            }
        )
    }

    if (showPcGuideDialog) {
        PcAgentGuideDialog(
            portalUrl = portalUrl,
            onDismiss = { showPcGuideDialog = false },
            onCopyCommand = { label, cmd ->
                copyToClipboard(context, label, cmd)
                onShowMessage("Đã sao chép $label")
            },
            onCopyScript = {
                copyToClipboard(context, "linkdesk_agent.py", PcAgentScriptProvider.buildAgentScript())
                onShowMessage("Đã sao chép mã nguồn linkdesk_agent.py")
            },
            onShareScript = {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "linkdesk_agent.py")
                    putExtra(Intent.EXTRA_TEXT, PcAgentScriptProvider.buildAgentScript())
                }
                context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ linkdesk_agent.py"))
            }
        )
    }
}

@Composable
private fun NetworkEnvironmentBanner(
    phoneIp: String,
    isEmulator: Boolean,
    onOpenGuide: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(top = 2.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEmulator) {
                        "Đang chạy trên mạng ảo trình giả lập ($phoneIp)"
                    } else {
                        "Điện thoại chưa kết nối Wi-Fi / LAN"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = if (isEmulator) {
                        "Trình giả lập trên đám mây bị cách ly với mạng Wi-Fi nhà bạn nên không thể nhìn thấy PC thật. Hãy xuất file APK cài lên điện thoại thật chung Wi-Fi với PC (hoặc dùng cáp USB + adb reverse)."
                    } else {
                        "Hãy bật Wi-Fi cùng mạng với máy tính (hoặc bật Điểm phát sóng Wi-Fi từ điện thoại cho PC nối vào), rồi bấm làm mới IP."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                TextButton(
                    onClick = onOpenGuide,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("Xem hướng dẫn kết nối Wi-Fi & cáp USB", color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
    }
}

@Composable
private fun ConnectHeroBanner(
    pcConnectionState: PcConnectionState,
    onDisconnectPc: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_bridge_hero_1795431143039),
                contentDescription = stringResource(R.string.cd_hero_banner),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xEE0B101B),
                                Color(0xBB0B101B),
                                Color(0x330B101B)
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isConnected = pcConnectionState is PcConnectionState.Connected
                    val isConnecting = pcConnectionState is PcConnectionState.Connecting
                    val badgeColor = when {
                        isConnected -> MaterialTheme.colorScheme.secondary
                        isConnecting -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.6f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Text(
                                text = when (pcConnectionState) {
                                    is PcConnectionState.Connected ->
                                        "${pcConnectionState.pc.name} • ${pcConnectionState.latencyMs}ms"
                                    is PcConnectionState.Connecting ->
                                        "Đang kết nối ${pcConnectionState.ip}…"
                                    else -> stringResource(R.string.not_connected_pc)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (pcConnectionState is PcConnectionState.Connected) {
                        Surface(
                            onClick = onDisconnectPc,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("disconnect_pc_chip")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.LinkOff,
                                    contentDescription = stringResource(R.string.action_disconnect),
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.action_disconnect),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }

                Column(modifier = Modifier.fillMaxWidth(0.75f)) {
                    Text(
                        text = stringResource(R.string.connect_hero_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.connect_hero_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFD6E2F0),
                        maxLines = 2
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneWebPortalCard(
    phoneIp: String,
    networkInterfaces: List<NetworkInterfaceInfo>,
    portalUrl: String,
    serverStatus: LocalServerStatus,
    settings: LinkDeskSettings,
    onRefreshIp: () -> Unit,
    onToggleServer: () -> Unit,
    onCopyUrl: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (serverStatus.isRunning) MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (serverStatus.isRunning) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Wifi,
                                contentDescription = stringResource(R.string.cd_phone_server),
                                tint = if (serverStatus.isRunning) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                    Column {
                        Text(
                            text = if (serverStatus.isRunning) {
                                stringResource(R.string.server_status_running)
                            } else {
                                stringResource(R.string.server_status_stopped)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "IP chính: $phoneIp",
                            style = MonoCodeStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onRefreshIp,
                    modifier = Modifier.testTag("refresh_ip_button")
                ) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "Làm mới IP",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = stringResource(R.string.server_browser_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.background,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = portalUrl.ifBlank { "Kết nối Wi-Fi để tạo địa chỉ LAN" },
                            style = MonoLargeStyle,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (settings.requirePin) {
                            Text(
                                text = "PIN bảo vệ: ${settings.pinCode}",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    IconButton(
                        onClick = { onCopyUrl(portalUrl) },
                        enabled = portalUrl.isNotBlank(),
                        modifier = Modifier.testTag("copy_portal_url_button")
                    ) {
                        Icon(
                            Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.action_copy_url),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Show alternate interfaces (e.g., Hotspot / USB Tethering) if present
            if (networkInterfaces.size > 1) {
                val port = serverStatus.port.takeIf { it > 0 } ?: settings.serverPort
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Địa chỉ mạng khác trên máy:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    networkInterfaces.drop(1).forEach { iface ->
                        val altUrl = "http://${iface.ipAddress}:$port"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${iface.displayLabel}: $altUrl",
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = { onCopyUrl(altUrl) }) {
                                Text("Chép")
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !serverStatus.errorMessage.isNullOrBlank()) {
                Text(
                    text = serverStatus.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            FilledTonalButton(
                onClick = onToggleServer,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("toggle_server_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = if (serverStatus.isRunning) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (serverStatus.isRunning) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                )
            ) {
                Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (serverStatus.isRunning) stringResource(R.string.action_stop_server)
                    else stringResource(R.string.action_start_server)
                )
            }
        }
    }
}

@Composable
private fun DiscoveredPcCard(
    pc: DiscoveredPc,
    onConnect: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Filled.Computer,
                    contentDescription = stringResource(R.string.cd_pc_device),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(28.dp)
                )
                Column {
                    Text(pc.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${pc.ipAddress}:${pc.port} • ${pc.osType}",
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(
                onClick = onConnect,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text(stringResource(R.string.action_connect))
            }
        }
    }
}

@Composable
private fun SavedPcCard(
    pc: PairedPcEntity,
    isConnected: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(
            1.dp,
            if (isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    color = if (isConnected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Filled.Computer,
                            contentDescription = stringResource(R.string.cd_pc_device),
                            tint = if (isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Column {
                    Text(
                        text = pc.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${pc.ipAddress}:${pc.port} • ${pc.osType}",
                        style = MonoCodeStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isConnected) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Text(stringResource(R.string.action_disconnect))
                    }
                } else {
                    FilledTonalButton(
                        onClick = onConnect,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Text(stringResource(R.string.action_connect))
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "Xóa PC đã lưu",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualConnectDialog(
    initialIpPrefix: String,
    isDiagnosing: Boolean,
    diagnosis: ConnectionDiagnosis?,
    onDiagnose: (ip: String, port: Int, pin: String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, ip: String, port: Int, pin: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var ip by remember { mutableStateOf(initialIpPrefix) }
    var port by remember { mutableStateOf("8767") }
    var pin by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = { ip = initialIpPrefix },
                        label = { Text("Mạng Wi-Fi ($initialIpPrefix)") }
                    )
                    AssistChip(
                        onClick = {
                            ip = "127.0.0.1"
                            if (name.isBlank()) name = "PC qua cáp USB"
                        },
                        label = { Text("Cáp USB (127.0.0.1)") }
                    )
                    AssistChip(
                        onClick = {
                            ip = "10.0.2.2"
                            if (name.isBlank()) name = "PC máy chủ ảo"
                        },
                        label = { Text("Host (10.0.2.2)") }
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.label_pc_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it },
                    label = { Text(stringResource(R.string.label_pc_ip)) },
                    placeholder = { Text("VD: 192.168.1.15 hoặc 192.168.1.15:8767") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("manual_ip_input")
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.label_pc_port)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text(stringResource(R.string.label_pin)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Built-in Live Connection Test button
                OutlinedButton(
                    onClick = { onDiagnose(ip, port.toIntOrNull() ?: 8767, pin) },
                    enabled = !isDiagnosing && ip.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diagnose_connection_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isDiagnosing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Đang kiểm tra mạng & cổng PC…")
                    } else {
                        Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Kiểm tra kết nối (Chẩn đoán lỗi)")
                    }
                }

                // Diagnosis Results Box
                diagnosis?.let { diag ->
                    Surface(
                        color = if (diag.overallSuccess) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = diag.summary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            diag.steps.forEach { step ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (step.passed) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        tint = if (step.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(15.dp)
                                    )
                                    Column {
                                        Text(step.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                        Text(step.detail, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            Text(
                                text = "Gợi ý: ${diag.suggestion}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, ip, port.toIntOrNull() ?: 8767, pin) },
                modifier = Modifier.testTag("confirm_manual_connect_button")
            ) {
                Text(stringResource(R.string.action_save_connect))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun PcAgentGuideDialog(
    portalUrl: String,
    onDismiss: () -> Unit,
    onCopyCommand: (label: String, command: String) -> Unit,
    onCopyScript: () -> Unit,
    onShareScript: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pc_guide_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.pc_guide_web_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = stringResource(R.string.pc_guide_web_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (portalUrl.isNotBlank()) {
                    CommandCopyBox(
                        command = "$portalUrl/agent",
                        caption = "Mở trên trình duyệt PC để tải linkdesk_agent.py",
                        onCopy = { onCopyCommand("link tải Agent", "$portalUrl/agent") }
                    )
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.pc_guide_agent_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                CommandCopyBox(
                    command = PcAgentScriptProvider.INSTALL_COMMAND,
                    caption = "Chạy lệnh trên PC (Windows / macOS / Linux)",
                    onCopy = { onCopyCommand("lệnh chạy Agent", PcAgentScriptProvider.INSTALL_COMMAND) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onCopyScript,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_copy_script), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onShareScript,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.action_share_script), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Nếu vẫn không kết nối được trên Windows (Tường lửa chặn cổng)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = "Mở PowerShell hoặc CMD với quyền Administrator trên PC rồi chạy lệnh sau để mở cổng 8767 & 8766:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CommandCopyBox(
                    command = PcAgentScriptProvider.WINDOWS_FIREWALL_COMMAND,
                    caption = "Mở cổng Windows Firewall",
                    onCopy = { onCopyCommand("lệnh mở tường lửa Windows", PcAgentScriptProvider.WINDOWS_FIREWALL_COMMAND) }
                )

                HorizontalDivider()

                Text(
                    text = "Cách 3: Kết nối qua cáp USB (Không cần chung Wi-Fi)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "Cắm cáp USB (bật Gỡ lỗi USB trên điện thoại), chạy lệnh sau trên PC rồi nhập IP 127.0.0.1 trong app:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CommandCopyBox(
                    command = PcAgentScriptProvider.ADB_USB_COMMAND,
                    caption = "Chuyển tiếp cổng qua cáp USB (ADB)",
                    onCopy = { onCopyCommand("lệnh USB ADB", PcAgentScriptProvider.ADB_USB_COMMAND) }
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        }
    )
}

@Composable
private fun CommandCopyBox(
    command: String,
    caption: String,
    onCopy: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = command,
                    style = MonoCodeStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    Icons.Filled.ContentCopy,
                    contentDescription = "Sao chép $caption",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, value))
}
