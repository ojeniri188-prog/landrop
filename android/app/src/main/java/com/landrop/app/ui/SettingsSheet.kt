package com.landrop.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.landrop.app.core.CoreStatus
import com.landrop.app.core.ThemeMode

/**
 * A pre-composed bottom sheet. Keeping the content off-screen but in the
 * composition means the first open only runs the slide/fade animation instead
 * of constructing a dialog and laying out the whole settings page on tap.
 */
@Composable
fun SettingsSheet(
    visible: Boolean,
    status: CoreStatus,
    receivedDir: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onToggleReceiving: (Boolean) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "—"
    }
    val progress = remember { Animatable(0f) }
    var draftName by remember(status.deviceName) { mutableStateOf(status.deviceName) }
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    // Stays true while the sheet is on screen, including the closing slide.
    val scrimActive by remember(visible) {
        derivedStateOf { visible || progress.value > 0.001f }
    }

    LaunchedEffect(visible) {
        if (visible) {
            draftName = status.deviceName
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            )
            // Hide the keyboard only after the panel has slid away, so the IME
            // resize does not fight the closing animation.
            focusManager.clearFocus()
        }
    }

    BackHandler(enabled = scrimActive) { onDismiss() }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.40f * progress.value }
                .background(Color.Black)
                .then(
                    if (scrimActive) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures { onDismiss() }
                        }
                    } else {
                        Modifier
                    }
                )
        )

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .graphicsLayer {
                    translationY = (1f - progress.value) * size.height
                }
                .clip(sheetShape)
                .background(colors.surface)
                .border(1.dp, colors.outline.copy(alpha = 0.5f), sheetShape)
                .imePadding()
                .pointerInput(Unit) {
                    // Keep taps on empty sheet space from reaching the scrim.
                    detectTapGestures { }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp, bottom = 14.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(colors.onSurfaceVariant.copy(alpha = 0.35f))
                )

                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(18.dp))

                Text(
                    text = "设备名称",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(24) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    placeholder = {
                        Text("例如：我的手机", color = colors.onSurfaceVariant.copy(alpha = 0.5f))
                    },
                    supportingText = {
                        Text(
                            "附近设备会看到这个名称",
                            color = colors.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.outline,
                        focusedTextColor = colors.onSurface,
                        unfocusedTextColor = colors.onSurface,
                        cursorColor = colors.primary,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = {
                            onRename(draftName)
                            focusManager.clearFocus()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.primary)
                    ) {
                        Text("保存名称")
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "外观",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThemeOption(
                        title = "深色",
                        background = Color(0xFF06110F),
                        accent = Color(0xFFF3EEE2),
                        selected = status.themeMode == ThemeMode.DARK,
                        onClick = { onThemeChange(ThemeMode.DARK) },
                        modifier = Modifier.weight(1f)
                    )
                    ThemeOption(
                        title = "浅色",
                        background = Color(0xFFF8F5EE),
                        accent = Color(0xFF262522),
                        selected = status.themeMode == ThemeMode.LIGHT,
                        onClick = { onThemeChange(ThemeMode.LIGHT) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(10.dp))
                SettingRow(
                    title = "允许接收文件",
                    subtitle = "关闭后其他设备发来的文件会被拒绝",
                    checked = status.receivingEnabled,
                    onCheckedChange = onToggleReceiving
                )

                Spacer(Modifier.height(22.dp))
                Text(
                    text = "接收目录",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.onSurface.copy(alpha = 0.06f))
                        .padding(12.dp)
                ) {
                    SelectionContainer {
                        Text(
                            text = receivedDir,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 16.sp
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                InfoRow(label = "传输端口", value = "45889")
                InfoRow(label = "发现端口", value = "45888")
                InfoRow(label = "版本", value = versionName)

                Spacer(Modifier.height(18.dp))
                Text(
                    text = "传输未加密，请仅在可信的局域网（含手机热点）内使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun ThemeOption(
    title: String,
    background: Color,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) colors.primary.copy(alpha = 0.10f)
                else colors.surfaceVariant.copy(alpha = 0.30f)
            )
            .border(
                1.5.dp,
                if (selected) colors.primary.copy(alpha = 0.65f)
                else colors.outline.copy(alpha = 0.7f),
                shape
            )
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(background)
        ) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .height(16.dp)
                    .fillMaxWidth(0.55f)
                    .clip(RoundedCornerShape(5.dp))
                    .background(accent)
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) colors.secondary
                        else colors.onSurfaceVariant.copy(alpha = 0.4f)
                    )
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface
            )
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceVariant.copy(alpha = 0.32f))
            .border(1.dp, colors.outline.copy(alpha = 0.6f), shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface
            )
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary,
                uncheckedThumbColor = colors.onSurfaceVariant,
                uncheckedTrackColor = colors.outline.copy(alpha = 0.55f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurface,
            fontFamily = FontFamily.Monospace
        )
    }
}