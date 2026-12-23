package com.xoev53.companion.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xoev53.companion.data.XoConnectionState
import com.xoev53.companion.model.EQ_BAND_COUNT
import com.xoev53.companion.model.EqPreset
import com.xoev53.companion.model.EqSettings
import com.xoev53.companion.model.NOMINAL_BAND_FREQUENCIES_HZ
import com.xoev53.companion.viewmodel.MainUiState
import com.xoev53.companion.viewmodel.MainViewModel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Stateful root of the dashboard: collects [MainViewModel.uiState], owns
 * the Android 12+ BLUETOOTH_CONNECT permission flow, and delegates pure
 * rendering to [HomeScreenContent] (which is previewable in isolation).
 */
@Composable
fun HomeScreen(viewModel: MainViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    var showRationaleDialog by remember { mutableStateOf(false) }

    val needsBluetoothPermission =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !uiState.hasBluetoothPermission

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionRequested = true
        viewModel.onBluetoothPermissionResult(granted)
    }

    fun requestBluetoothPermission() {
        permissionRequested = true
        permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
    }

    // First launch without the permission: explain *why* before Android's
    // own system prompt appears.
    LaunchedEffect(needsBluetoothPermission, permissionRequested) {
        if (needsBluetoothPermission && !permissionRequested) {
            showRationaleDialog = true
        }
    }

    // Returning from Settings (or the system prompt) may have granted the
    // permission while the app was paused — re-check on every resume.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshBluetooth()
    }

    val activity = context as? Activity
    val permanentlyDenied = needsBluetoothPermission && permissionRequested &&
        activity != null &&
        !ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.BLUETOOTH_CONNECT
        )

    fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
        context.startActivity(intent)
    }

    if (needsBluetoothPermission && showRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showRationaleDialog = false },
            title = { Text(text = "Bluetooth permission needed") },
            text = {
                Text(
                    text = "XO EV53 Companion needs the Bluetooth permission " +
                        "to detect your headphones, show their connection " +
                        "status, and read the battery level Android reports " +
                        "for them. No location is collected and no devices " +
                        "are scanned."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRationaleDialog = false
                        requestBluetoothPermission()
                    }
                ) { Text(text = "Continue") }
            },
            dismissButton = {
                TextButton(onClick = { showRationaleDialog = false }) {
                    Text(text = "Not now")
                }
            }
        )
    }

    HomeScreenContent(
        uiState = uiState,
        onPresetSelected = viewModel::onPresetSelected,
        onBandGainChanged = viewModel::onBandGainChanged,
        onBassChanged = viewModel::onBassStrengthChanged,
        onEqToggled = viewModel::onEqToggled,
        onRefreshConnection = viewModel::onManualReconnectCheck,
        showPermissionBanner = needsBluetoothPermission && !showRationaleDialog,
        isPermissionPermanentlyDenied = permanentlyDenied,
        onGrantPermission = {
            if (permanentlyDenied) openAppSettings() else requestBluetoothPermission()
        },
        onOpenPermissionSettings = { openAppSettings() }
    )
}

/**
 * Pure rendering of the dashboard. Every piece of dynamic data arrives via
 * [uiState]; every user intent leaves via the callbacks. This is what the
 * design previews below render.
 */
@Composable
private fun HomeScreenContent(
    uiState: MainUiState,
    onPresetSelected: (EqPreset) -> Unit,
    onBandGainChanged: (Int, Int) -> Unit,
    onBassChanged: (Int) -> Unit,
    onEqToggled: (Boolean) -> Unit,
    onRefreshConnection: () -> Unit,
    showPermissionBanner: Boolean,
    isPermissionPermanentlyDenied: Boolean,
    onGrantPermission: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "XO EV53  ·  Companion",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 2.sp
        )

        DeviceHeaderCard(
            uiState = uiState,
            onRefreshConnection = onRefreshConnection
        )

        if (showPermissionBanner) {
            if (isPermissionPermanentlyDenied) {
                WarningBanner(
                    title = "Bluetooth permission denied",
                    message = "Android won't ask again. Enable “Nearby devices” " +
                        "for XO EV53 in system Settings to detect your headphones.",
                    actionLabel = "Open Settings",
                    onAction = onOpenPermissionSettings
                )
            } else {
                WarningBanner(
                    title = "Bluetooth permission needed",
                    message = "Grant “Nearby devices” so the app can detect " +
                        "your XO EV53 and read its battery level.",
                    actionLabel = "Grant permission",
                    onAction = onGrantPermission
                )
            }
        }

        if (!uiState.bluetoothEnabled && uiState.hasBluetoothPermission) {
            WarningBanner(
                title = "Bluetooth is off",
                message = "Turn Bluetooth on to connect your XO EV53. " +
                    "Your EQ settings are saved and will apply on reconnect."
            )
        }

        if (!uiState.isAudioFxSupported) {
            WarningBanner(
                title = "Equalizer not supported on this device",
                message = "This phone has no system audio-effect implementation " +
                    "for the global output, so the EQ sliders can't change the " +
                    "sound here. Connection and battery still work."
            )
        }

        MasterToggleCard(
            settings = uiState.eqSettings,
            supported = uiState.isAudioFxSupported,
            attached = uiState.isAudioFxAttached,
            connected = uiState.isConnected,
            onEqToggled = onEqToggled
        )

        PresetSelector(
            selectedPreset = uiState.eqSettings.preset,
            onPresetSelected = onPresetSelected
        )

        EqualizerCard(
            uiState = uiState,
            onBandGainChanged = onBandGainChanged
        )

        BassBoostCard(
            bassStrength = uiState.eqSettings.bassStrength,
            enabled = uiState.eqSettings.enabled && uiState.isAudioFxSupported,
            onBassChanged = onBassChanged
        )

        InfoCard()

        Spacer(modifier = Modifier.height(8.dp))
    }
}

// ----------------------------------------------------------------------
// Device header
// ----------------------------------------------------------------------

@Composable
private fun DeviceHeaderCard(
    uiState: MainUiState,
    onRefreshConnection: () -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Pulsing glow while the initial scan runs.
                val haloAlpha = if (uiState.connection is XoConnectionState.Searching) {
                    val transition = rememberInfiniteTransition(label = "searchHalo")
                    val pulse by transition.animateFloat(
                        initialValue = 0.10f,
                        targetValue = 0.30f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 900),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "searchHaloAlpha"
                    )
                    pulse
                } else {
                    if (uiState.isConnected) 0.22f else 0.06f
                }

                HeadphoneIllustration(
                    connected = uiState.isConnected,
                    haloAlpha = haloAlpha,
                    modifier = Modifier.size(140.dp)
                )

                Text(
                    text = "XO EV53",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                StatusPill(connection = uiState.connection)

                BatteryIndicator(
                    batteryPercent = uiState.batteryPercent,
                    connected = uiState.isConnected
                )

                if (!uiState.isConnected) {
                    Text(
                        text = if (uiState.bluetoothEnabled) {
                            "Power on your headphones and put them near this phone — " +
                                "the app picks them up automatically when they connect."
                        } else {
                            "Bluetooth is currently off."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    TextButton(onClick = onRefreshConnection) {
                        Text(text = "Re-check connection")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(connection: XoConnectionState) {
    val (label, dotColor, backgroundColor, textColor) = when (connection) {
        is XoConnectionState.Connected -> Quad(
            "Connected",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        XoConnectionState.Searching -> Quad(
            "Searching…",
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
            MaterialTheme.colorScheme.tertiary
        )
        XoConnectionState.Disconnected -> Quad(
            "Disconnected",
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(backgroundColor)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
    }
}

/** Small holder so the status pill can describe itself in one `when`. */
private data class Quad(
    val label: String,
    val dot: Color,
    val background: Color,
    val text: Color
)

@Composable
private fun BatteryIndicator(batteryPercent: Int?, connected: Boolean) {
    val fillColor = when {
        batteryPercent == null -> MaterialTheme.colorScheme.onSurfaceVariant
        batteryPercent < 20 -> MaterialTheme.colorScheme.error
        batteryPercent < 50 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        BatteryGlyph(
            fraction = (batteryPercent ?: 0).coerceIn(0, 100) / 100f,
            filled = batteryPercent != null,
            color = fillColor,
            modifier = Modifier.size(width = 36.dp, height = 19.dp)
        )
        Column {
            Text(
                text = if (batteryPercent != null) "🔋 $batteryPercent%" else "Battery —",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (connected) {
                    "Headphone battery"
                } else {
                    "Battery appears when connected"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Hand-drawn battery outline + fill (no icon-font dependency). */
@Composable
private fun BatteryGlyph(
    fraction: Float,
    filled: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val corner = CornerRadius(size.height * 0.28f, size.height * 0.28f)
        val bodyWidth = size.width * 0.86f
        val strokeWidth = size.height * 0.09f
        // Shell
        drawRoundRect(
            color = color.copy(alpha = if (filled) 0.9f else 0.45f),
            topLeft = Offset(0f, 0f),
            size = Size(bodyWidth, size.height),
            cornerRadius = corner,
            style = Stroke(width = strokeWidth)
        )
        // Terminal nub
        drawRoundRect(
            color = color.copy(alpha = if (filled) 0.9f else 0.45f),
            topLeft = Offset(bodyWidth + size.width * 0.02f, size.height * 0.28f),
            size = Size(size.width * 0.10f, size.height * 0.44f),
            cornerRadius = CornerRadius(size.height * 0.12f, size.height * 0.12f)
        )
        // Fill
        if (filled && fraction > 0f) {
            val innerPadding = strokeWidth * 1.6f
            val innerWidth = (bodyWidth - innerPadding * 2) * fraction
            if (innerWidth > 0f) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(innerPadding, innerPadding),
                    size = Size(innerWidth, size.height - innerPadding * 2),
                    cornerRadius = CornerRadius(size.height * 0.16f, size.height * 0.16f)
                )
            }
        }
    }
}

/**
 * Geometric over-ear headphone illustration drawn with Canvas: headband arc,
 * two ear cups with cushions, and a status LED. Accent colour signals the
 * connection state, mirroring the status pill.
 */
@Composable
private fun HeadphoneIllustration(
    connected: Boolean,
    haloAlpha: Float,
    modifier: Modifier = Modifier
) {
    val accent = if (connected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val cupColor = MaterialTheme.colorScheme.surfaceVariant
    val cushionColor = if (connected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.outline
    }
    val haloColor = MaterialTheme.colorScheme.primary

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val center = Offset(w / 2f, h * 0.48f)

        // Soft halo behind the headphones.
        drawCircle(
            color = haloColor.copy(alpha = haloAlpha),
            radius = w * 0.46f,
            center = center
        )

        // Headband: open arc over the top.
        drawArc(
            color = accent,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.10f),
            size = Size(w * 0.60f, h * 0.68f),
            style = Stroke(width = w * 0.045f, cap = StrokeCap.Round)
        )

        // Ear cups with cushions.
        val cupCorner = CornerRadius(w * 0.055f, w * 0.055f)
        val cupTop = h * 0.46f
        val cupHeight = h * 0.42f
        val cupWidth = w * 0.19f
        val leftX = w * 0.115f
        val rightX = w * 1f - leftX - cupWidth

        listOf(leftX, rightX).forEach { x ->
            drawRoundRect(
                color = cupColor,
                topLeft = Offset(x, cupTop),
                size = Size(cupWidth, cupHeight),
                cornerRadius = cupCorner
            )
            drawRoundRect(
                color = accent.copy(alpha = 0.85f),
                topLeft = Offset(x, cupTop),
                size = Size(cupWidth, cupHeight),
                cornerRadius = cupCorner,
                style = Stroke(width = w * 0.016f)
            )
            // Inner cushion.
            drawRoundRect(
                color = cushionColor,
                topLeft = Offset(x + cupWidth * 0.24f, cupTop + cupHeight * 0.16f),
                size = Size(cupWidth * 0.52f, cupHeight * 0.68f),
                cornerRadius = CornerRadius(w * 0.03f, w * 0.03f)
            )
        }

        // Status LED on the right cup.
        drawCircle(
            color = accent,
            radius = w * 0.022f,
            center = Offset(rightX + cupWidth / 2f, cupTop + cupHeight * 0.88f)
        )
    }
}

// ----------------------------------------------------------------------
// Master toggle + presets
// ----------------------------------------------------------------------

@Composable
private fun MasterToggleCard(
    settings: EqSettings,
    supported: Boolean,
    attached: Boolean,
    connected: Boolean,
    onEqToggled: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Equalizer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when {
                        !supported -> "Not supported on this device"
                        !settings.enabled -> "Off — audio plays unprocessed"
                        attached -> "Active — applied to all system output"
                        connected -> "On — will apply on this device's output"
                        else -> "On — applies when XO EV53 connects"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = settings.enabled,
                onCheckedChange = onEqToggled,
                enabled = supported
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetSelector(
    selectedPreset: EqPreset,
    onPresetSelected: (EqPreset) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = "Preset",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp)
        ) {
            items(EqPreset.entries) { preset ->
                FilterChip(
                    selected = preset == selectedPreset,
                    onClick = { onPresetSelected(preset) },
                    label = { Text(text = preset.label) }
                )
            }
        }
    }
}

// ----------------------------------------------------------------------
// Equalizer + bass boost
// ----------------------------------------------------------------------

@Composable
private fun EqualizerCard(
    uiState: MainUiState,
    onBandGainChanged: (Int, Int) -> Unit
) {
    val settings = uiState.eqSettings
    val slidersEnabled = settings.enabled && uiState.isAudioFxSupported
    val minDb = uiState.levelRangeDb.first
    val maxDb = uiState.levelRangeDb.last

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "5-Band Equalizer",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (settings.preset == EqPreset.CUSTOM) {
                        "Custom curve"
                    } else {
                        settings.preset.label
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            EqCurve(
                gainsDb = settings.gainsDb,
                minDb = minDb,
                maxDb = maxDb,
                enabled = slidersEnabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
            )

            for (band in 0 until EQ_BAND_COUNT) {
                val gainDb = settings.gainsDb[band]
                val shownGainDb = gainDb.coerceIn(minDb, maxDb)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = formatFrequencyHz(bandFrequencyHz(uiState, band)),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = formatGainDb(gainDb),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (gainDb == 0) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                    Slider(
                        value = shownGainDb.toFloat(),
                        onValueChange = { changed ->
                            onBandGainChanged(band, changed.roundToInt())
                        },
                        valueRange = minDb.toFloat()..maxDb.toFloat(),
                        steps = (maxDb - minDb - 1).coerceAtLeast(0),
                        enabled = slidersEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    )
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = formatGainDb(minDb),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "0 dB",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatGainDb(maxDb),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.End
                        )
                    }
                }
                if (band < EQ_BAND_COUNT - 1) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun BassBoostCard(
    bassStrength: Int,
    enabled: Boolean,
    onBassChanged: (Int) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Bass Boost",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$bassStrength / 1000",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = bassStrength.toFloat(),
                onValueChange = { changed -> onBassChanged(changed.roundToInt()) },
                valueRange = 0f..1000f,
                steps = 99, // 10-unit detents
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "None",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Maximum",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** Smooth polyline of the current curve — a quick visual sanity check while dragging. */
@Composable
private fun EqCurve(
    gainsDb: List<Int>,
    minDb: Int,
    maxDb: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val lineColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val fillColor = lineColor.copy(alpha = if (enabled) 0.16f else 0.08f)
    val zeroLineColor = MaterialTheme.colorScheme.outline

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val midY = h / 2f
        val span = (maxDb - minDb).coerceAtLeast(1).toFloat()
        val usableHalfHeight = h * 0.38f

        val points = gainsDb.mapIndexed { index, gainDb ->
            val x = if (gainsDb.size == 1) {
                w / 2f
            } else {
                w * index.toFloat() / (gainsDb.size - 1).toFloat()
            }
            val normalised = (gainDb - minDb).toFloat() / span // 0..1
            val y = midY - (normalised - 0.5f) * 2f * usableHalfHeight
            Offset(x, y)
        }

        // Zero line.
        drawLine(
            color = zeroLineColor,
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f))
        )

        if (points.size >= 2) {
            // Filled area under the curve.
            val fillPath = Path().apply {
                moveTo(points.first().x, midY)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, midY)
                close()
            }
            drawPath(fillPath, color = fillColor)

            // Curve itself.
            val linePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(
                    width = 6f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            points.forEach { point ->
                drawCircle(color = lineColor, radius = 9f, center = point)
                drawCircle(color = Color.White, radius = 3.5f, center = point)
            }
        }
    }
}

// ----------------------------------------------------------------------
// Banners + info
// ----------------------------------------------------------------------

@Composable
private fun WarningBanner(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(onClick = onAction) {
                    Text(text = actionLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun InfoCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "How it works",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            InfoLine(
                text = "Software EQ — the EV53 firmware has no custom Bluetooth EQ, " +
                    "so these sliders shape Android's global output (session 0) " +
                    "for every media app while the effect is attached."
            )
            InfoLine(
                text = "ANC & touch controls are handled by the headphone's own " +
                    "buttons and can't be changed from the app."
            )
            InfoLine(
                text = "Battery % uses Android's standard Bluetooth battery " +
                    "reports; it refreshes whenever the headphones broadcast an update."
            )
        }
    }
}

@Composable
private fun InfoLine(text: String) {
    Row {
        Text(
            text = "• ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ----------------------------------------------------------------------
// Formatting helpers
// ----------------------------------------------------------------------

private fun bandFrequencyHz(uiState: MainUiState, bandIndex: Int): Int {
    val reported = uiState.bandFrequenciesHz
    // Only trust the device-reported layout when it lines up 1:1 with the
    // logical sliders; otherwise keep the familiar nominal labels.
    return if (reported.size == EQ_BAND_COUNT) {
        reported.getOrElse(bandIndex) { NOMINAL_BAND_FREQUENCIES_HZ[bandIndex] }
    } else {
        NOMINAL_BAND_FREQUENCIES_HZ[bandIndex]
    }
}

private fun formatFrequencyHz(hz: Int): String =
    if (hz < 1000) {
        "$hz Hz"
    } else {
        String.format(Locale.US, "%.1f kHz", hz / 1000.0)
    }

private fun formatGainDb(gainDb: Int): String =
    if (gainDb >= 0) "+$gainDb dB" else "$gainDb dB"

// ----------------------------------------------------------------------
// Previews (rendered from a hand-built state — no ViewModel needed)
// ----------------------------------------------------------------------

@Preview(showBackground = true, name = "Connected · Bass Boost")
@Composable
private fun HomeScreenPreviewConnected() {
    XOTheme {
        HomeScreenContent(
            uiState = MainUiState(
                connection = XoConnectionState.Connected("XO EV53", "00:11:22:33:44:55"),
                batteryPercent = 85,
                bluetoothEnabled = true,
                hasBluetoothPermission = true,
                eqSettings = EqSettings(
                    preset = EqPreset.BASS_BOOST,
                    gainsDb = EqPreset.BASS_BOOST.gainsDb,
                    bassStrength = EqPreset.BASS_BOOST.bassStrength,
                    enabled = true
                ),
                isAudioFxSupported = true,
                isAudioFxAttached = true
            ),
            onPresetSelected = {},
            onBandGainChanged = { _, _ -> },
            onBassChanged = {},
            onEqToggled = {},
            onRefreshConnection = {},
            showPermissionBanner = false,
            isPermissionPermanentlyDenied = false,
            onGrantPermission = {},
            onOpenPermissionSettings = {}
        )
    }
}

@Preview(showBackground = true, name = "Disconnected · Searching")
@Composable
private fun HomeScreenPreviewDisconnected() {
    XOTheme {
        HomeScreenContent(
            uiState = MainUiState(
                connection = XoConnectionState.Disconnected,
                batteryPercent = null,
                bluetoothEnabled = true,
                hasBluetoothPermission = true,
                eqSettings = EqSettings.Default.copy(enabled = false),
                isAudioFxSupported = true,
                isAudioFxAttached = false
            ),
            onPresetSelected = {},
            onBandGainChanged = { _, _ -> },
            onBassChanged = {},
            onEqToggled = {},
            onRefreshConnection = {},
            showPermissionBanner = false,
            isPermissionPermanentlyDenied = false,
            onGrantPermission = {},
            onOpenPermissionSettings = {}
        )
    }
}
