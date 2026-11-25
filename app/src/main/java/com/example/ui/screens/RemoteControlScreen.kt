package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.network.PcConnectionState
import kotlin.math.abs

private enum class RemoteMode {
    TOUCHPAD,
    KEYBOARD,
    MEDIA
}

@Composable
fun RemoteControlScreen(
    pcConnectionState: PcConnectionState,
    dragLocked: Boolean,
    onGoToConnect: () -> Unit,
    onTouchpadMove: (Float, Float) -> Unit,
    onMouseClick: (String, Int) -> Unit,
    onToggleDragLock: () -> Unit,
    onScroll: (Float) -> Unit,
    onSendTypeText: (String) -> Unit,
    onKeyPress: (String) -> Unit,
    onHotkey: (Array<String>) -> Unit,
    onMediaAction: (String) -> Unit,
    onSystemAction: (String) -> Unit,
    onOpenUrlOnPc: (String) -> Unit,
    onRequestScreenshot: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mode by remember { mutableStateOf(RemoteMode.TOUCHPAD) }
    var pendingPowerAction by remember { mutableStateOf<String?>(null) }
    var showOpenUrlDialog by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection status header
            RemoteConnectionStrip(
                pcConnectionState = pcConnectionState,
                onGoToConnect = onGoToConnect
            )

            // Mode switcher
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = listOf(
                    Triple(RemoteMode.TOUCHPAD, stringResource(R.string.remote_tab_touchpad), Icons.Filled.Mouse),
                    Triple(RemoteMode.KEYBOARD, stringResource(R.string.remote_tab_keyboard), Icons.Filled.Keyboard),
                    Triple(RemoteMode.MEDIA, stringResource(R.string.remote_tab_media), Icons.Filled.MusicNote)
                )
                modes.forEachIndexed { idx, (itemMode, label, icon) ->
                    SegmentedButton(
                        selected = mode == itemMode,
                        onClick = { mode = itemMode },
                        shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("remote_mode_${itemMode.name.lowercase()}")
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            when (mode) {
                RemoteMode.TOUCHPAD -> TouchpadPane(
                    dragLocked = dragLocked,
                    onMove = onTouchpadMove,
                    onClick = onMouseClick,
                    onToggleDragLock = onToggleDragLock,
                    onScroll = onScroll,
                    modifier = Modifier.weight(1f)
                )
                RemoteMode.KEYBOARD -> KeyboardPane(
                    onSendTypeText = onSendTypeText,
                    onKeyPress = onKeyPress,
                    onHotkey = onHotkey,
                    modifier = Modifier.weight(1f)
                )
                RemoteMode.MEDIA -> MediaAndSystemPane(
                    onMediaAction = onMediaAction,
                    onSystemAction = { action ->
                        if (action == "shutdown" || action == "restart") {
                            pendingPowerAction = action
                        } else {
                            onSystemAction(action)
                        }
                    },
                    onOpenUrlClick = { showOpenUrlDialog = true },
                    onRequestScreenshot = onRequestScreenshot,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    pendingPowerAction?.let { action ->
        AlertDialog(
            onDismissRequest = { pendingPowerAction = null },
            title = { Text(stringResource(R.string.confirm_power_title)) },
            text = {
                Text(
                    if (action == "shutdown") stringResource(R.string.confirm_shutdown_msg)
                    else stringResource(R.string.confirm_restart_msg)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSystemAction(action)
                        pendingPowerAction = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPowerAction = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showOpenUrlDialog) {
        var urlText by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { showOpenUrlDialog = false },
            title = { Text(stringResource(R.string.action_open_url_pc)) },
            text = {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    label = { Text("Địa chỉ trang web") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (urlText.isNotBlank()) onOpenUrlOnPc(urlText)
                    showOpenUrlDialog = false
                }) {
                    Text("Mở trên PC")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOpenUrlDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun RemoteConnectionStrip(
    pcConnectionState: PcConnectionState,
    onGoToConnect: () -> Unit
) {
    val isConnected = pcConnectionState is PcConnectionState.Connected
    Surface(
        color = if (isConnected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (isConnected) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    Icons.Filled.DesktopWindows,
                    contentDescription = null,
                    tint = if (isConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = if (pcConnectionState is PcConnectionState.Connected) {
                        "Đang điều khiển ${pcConnectionState.pc.name} (${pcConnectionState.pc.ipAddress})"
                    } else {
                        stringResource(R.string.remote_offline_banner)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (!isConnected) {
                TextButton(
                    onClick = onGoToConnect,
                    modifier = Modifier.testTag("remote_go_connect_button")
                ) {
                    Text(stringResource(R.string.action_go_connect))
                }
            }
        }
    }
}

@Composable
private fun TouchpadPane(
    dragLocked: Boolean,
    onMove: (Float, Float) -> Unit,
    onClick: (String, Int) -> Unit,
    onToggleDragLock: () -> Unit,
    onScroll: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTouchPoint by remember { mutableStateOf<Offset?>(null) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val dotColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Main Obsidian Glass Touchpad
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(
                    width = if (activeTouchPoint != null || dragLocked) 1.5.dp else 1.dp,
                    color = if (activeTouchPoint != null || dragLocked) primaryColor
                    else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .testTag("touchpad_surface")
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            activeTouchPoint = down.position
                            var totalTravel = 0f
                            var maxPointers = 1
                            val startTime = System.currentTimeMillis()

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size > maxPointers) maxPointers = pressed.size
                                if (pressed.isEmpty()) {
                                    activeTouchPoint = null
                                    val elapsed = System.currentTimeMillis() - startTime
                                    if (totalTravel < 18f && elapsed < 260L) {
                                        if (maxPointers >= 2) {
                                            onClick("right", 1)
                                        } else {
                                            onClick("left", 1)
                                        }
                                    }
                                    break
                                }
                                val lead = pressed.first()
                                activeTouchPoint = lead.position
                                val delta = lead.positionChange()
                                if (delta != Offset.Zero) {
                                    totalTravel += abs(delta.x) + abs(delta.y)
                                    if (pressed.size >= 2) {
                                        onScroll(delta.y)
                                    } else {
                                        onMove(delta.x, delta.y)
                                    }
                                    lead.consume()
                                }
                            }
                        }
                    }
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val step = 28.dp.toPx()
                        var x = step
                        while (x < size.width) {
                            var y = step
                            while (y < size.height) {
                                drawCircle(color = dotColor, radius = 1.6.dp.toPx(), center = Offset(x, y))
                                y += step
                            }
                            x += step
                        }
                        activeTouchPoint?.let { pt ->
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.2f),
                                radius = 34.dp.toPx(),
                                center = pt
                            )
                            drawCircle(
                                color = primaryColor,
                                radius = 6.dp.toPx(),
                                center = pt
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (dragLocked) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "ĐANG GIỮ CHUỘT TRÁI (KÉO THẢ)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Text(
                            text = stringResource(R.string.touchpad_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Dedicated Tactile Vertical Scroll Strip
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .width(48.dp)
                    .fillMaxHeight()
                    .testTag("touchpad_scroll_strip")
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { _, dragAmount ->
                            onScroll(dragAmount)
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Cuộn lên",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "CUỘN",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = "Cuộn xuống",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Tactile Mouse Buttons Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { onClick("left", 1) },
                modifier = Modifier
                    .weight(1.3f)
                    .height(54.dp)
                    .testTag("mouse_left_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.btn_left_click), maxLines = 1)
            }
            FilledTonalButton(
                onClick = { onClick("middle", 1) },
                modifier = Modifier
                    .weight(0.8f)
                    .height(54.dp)
                    .testTag("mouse_middle_button"),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 6.dp)
            ) {
                Text(stringResource(R.string.btn_middle_click), maxLines = 1)
            }
            FilledTonalButton(
                onClick = { onClick("right", 1) },
                modifier = Modifier
                    .weight(1.3f)
                    .height(54.dp)
                    .testTag("mouse_right_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.btn_right_click), maxLines = 1)
            }
            FilledTonalIconButton(
                onClick = onToggleDragLock,
                modifier = Modifier
                    .size(54.dp)
                    .testTag("mouse_drag_lock_button"),
                shape = RoundedCornerShape(14.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (dragLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = if (dragLocked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            ) {
                Icon(Icons.Filled.TouchApp, contentDescription = stringResource(R.string.btn_drag_lock))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyboardPane(
    onSendTypeText: (String) -> Unit,
    onKeyPress: (String) -> Unit,
    onHotkey: (Array<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text(stringResource(R.string.keyboard_input_placeholder)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_keyboard_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                onSendTypeText(inputText)
                                inputText = ""
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("remote_send_text_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_send_to_pc))
                    }
                    FilledTonalIconButton(
                        onClick = { onKeyPress("backspace") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace")
                    }
                    FilledTonalIconButton(
                        onClick = { onKeyPress("enter") },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardReturn, contentDescription = "Enter")
                    }
                }
            }
        }

        // Directional D-Pad
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { onKeyPress("up") },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Mũi tên lên")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalIconButton(
                        onClick = { onKeyPress("left") },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Mũi tên trái")
                    }
                    Button(
                        onClick = { onKeyPress("enter") },
                        shape = CircleShape,
                        modifier = Modifier.size(52.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("OK", style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalIconButton(
                        onClick = { onKeyPress("right") },
                        modifier = Modifier.size(52.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Mũi tên phải")
                    }
                }
                FilledTonalIconButton(
                    onClick = { onKeyPress("down") },
                    modifier = Modifier.size(52.dp)
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Mũi tên xuống")
                }
            }
        }

        Text(
            text = stringResource(R.string.shortcuts_section_title),
            style = MaterialTheme.typography.titleMedium
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val shortcuts = listOf(
                "Esc" to { onKeyPress("esc") },
                "Tab" to { onKeyPress("tab") },
                "Space" to { onKeyPress("space") },
                "Copy (Ctrl+C)" to { onHotkey(arrayOf("ctrl", "c")) },
                "Paste (Ctrl+V)" to { onHotkey(arrayOf("ctrl", "v")) },
                "Undo (Ctrl+Z)" to { onHotkey(arrayOf("ctrl", "z")) },
                "Chọn tất cả" to { onHotkey(arrayOf("ctrl", "a")) },
                "Đổi cửa sổ (Alt+Tab)" to { onHotkey(arrayOf("alt", "tab")) },
                "Màn hình chính" to { onHotkey(arrayOf("win", "d")) },
                "Tải lại (F5)" to { onKeyPress("f5") },
                "Toàn màn hình (F11)" to { onKeyPress("f11") },
                "Đóng tab (Ctrl+W)" to { onHotkey(arrayOf("ctrl", "w")) }
            )
            shortcuts.forEach { (label, action) ->
                AssistChip(
                    onClick = action,
                    label = { Text(label) }
                )
            }
        }
    }
}

@Composable
private fun MediaAndSystemPane(
    onMediaAction: (String) -> Unit,
    onSystemAction: (String) -> Unit,
    onOpenUrlClick: () -> Unit,
    onRequestScreenshot: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.media_section_title),
            style = MaterialTheme.typography.titleMedium
        )

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = { onMediaAction("prev") },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(Icons.Filled.SkipPrevious, contentDescription = "Bài trước", modifier = Modifier.size(28.dp))
                    }
                    FilledIconButton(
                        onClick = { onMediaAction("play_pause") },
                        modifier = Modifier
                            .size(72.dp)
                            .testTag("media_play_pause_button"),
                        shape = CircleShape
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "Phát / Tạm dừng", modifier = Modifier.size(36.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { onMediaAction("next") },
                        modifier = Modifier.size(56.dp)
                    ) {
                        Icon(Icons.Filled.SkipNext, contentDescription = "Bài tiếp", modifier = Modifier.size(28.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onMediaAction("mute") },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Tắt tiếng")
                    }
                    FilledTonalButton(
                        onClick = { onMediaAction("vol_down") },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = "Giảm âm lượng")
                        Spacer(Modifier.width(4.dp))
                        Text("Vol -")
                    }
                    FilledTonalButton(
                        onClick = { onMediaAction("vol_up") },
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Tăng âm lượng")
                        Spacer(Modifier.width(4.dp))
                        Text("Vol +")
                    }
                }
            }
        }

        // Quick PC Utilities
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = onRequestScreenshot,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .testTag("screenshot_pc_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.ScreenshotMonitor, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_screenshot_pc), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = onOpenUrlClick,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_open_url_pc), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Text(
            text = stringResource(R.string.system_section_title),
            style = MaterialTheme.typography.titleMedium
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PowerActionTile(
                label = stringResource(R.string.action_lock_pc),
                icon = Icons.Filled.Lock,
                tint = MaterialTheme.colorScheme.primary,
                onClick = { onSystemAction("lock") },
                modifier = Modifier.weight(1f)
            )
            PowerActionTile(
                label = stringResource(R.string.action_sleep_pc),
                icon = Icons.Filled.Bedtime,
                tint = MaterialTheme.colorScheme.tertiary,
                onClick = { onSystemAction("sleep") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PowerActionTile(
                label = stringResource(R.string.action_restart_pc),
                icon = Icons.Filled.RestartAlt,
                tint = MaterialTheme.colorScheme.tertiary,
                onClick = { onSystemAction("restart") },
                modifier = Modifier.weight(1f)
            )
            PowerActionTile(
                label = stringResource(R.string.action_shutdown_pc),
                icon = Icons.Filled.PowerSettingsNew,
                tint = MaterialTheme.colorScheme.error,
                onClick = { onSystemAction("shutdown") },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PowerActionTile(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
        modifier = modifier.height(74.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        }
    }
}
