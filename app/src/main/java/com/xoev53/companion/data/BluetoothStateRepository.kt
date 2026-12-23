package com.xoev53.companion.data

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Connection lifecycle of the XO EV53 from the app's point of view. */
sealed interface XoConnectionState {
    /** Initial scan has not completed yet (also the state before the
     *  Bluetooth permission is granted, since we cannot look at devices). */
    data object Searching : XoConnectionState

    data class Connected(
        val deviceName: String,
        val deviceAddress: String?
    ) : XoConnectionState

    data object Disconnected : XoConnectionState
}

/**
 * Everything the UI needs to render the device header, in one immutable
 * snapshot emitted via [BluetoothStateRepository.state].
 */
data class BluetoothConnectionSnapshot(
    val connection: XoConnectionState = XoConnectionState.Searching,
    /** Last reported battery level 0..100, or null when not reported yet. */
    val batteryPercent: Int? = null,
    val bluetoothEnabled: Boolean = false,
    /** False on API 31+ until BLUETOOTH_CONNECT is granted. */
    val hasConnectPermission: Boolean = true
)

/**
 * Tracks the XO EV53's Bluetooth connection status and battery level.
 *
 * Sources of truth, in order:
 *  1. [refresh] — an immediate query of the A2DP/Headset profiles for an
 *     already-connected device (used on start, on permission grant, on
 *     Bluetooth being switched back on, and from a manual "re-check").
 *  2. [BluetoothReceiver] broadcasts for live changes:
 *     ACL_CONNECTED / ACL_DISCONNECTED, ACTION_BATTERY_LEVEL_CHANGED and
 *     adapter STATE_CHANGED.
 *
 * Every device lookup is filtered to names containing "XO EV53"
 * (case-insensitive substring) and is guarded against SecurityException:
 * on Android 12+ [BluetoothDevice.getName] requires BLUETOOTH_CONNECT, and
 * we would rather show "Searching…" than crash.
 */
class BluetoothStateRepository(context: Context) : BluetoothReceiver.Callback {

    private val appContext: Context = context.applicationContext

    private val bluetoothManager: BluetoothManager? =
        appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    // API 26+ safe: on devices without a Bluetooth radio this may be null.
    private val bluetoothAdapter: BluetoothAdapter? =
        bluetoothManager?.adapter

    private val _state = MutableStateFlow(
        BluetoothConnectionSnapshot(
            bluetoothEnabled = bluetoothAdapter?.isEnabled == true,
            hasConnectPermission = hasConnectPermission(appContext)
        )
    )

    /** Hot stream of connection/battery snapshots for the ViewModel/UI. */
    val state: StateFlow<BluetoothConnectionSnapshot> = _state.asStateFlow()

    private val receiver = BluetoothReceiver(this)

    @Volatile
    private var registered = false

    /**
     * Registers the dynamic receiver and performs an initial [refresh].
     * Idempotent; safe to call more than once.
     */
    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothReceiver.ACTION_BATTERY_LEVEL_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        // RECEIVER_NOT_EXPORTED still receives protected system broadcasts
        // (all four actions above are system broadcasts), and satisfies the
        // Android 13+ requirement to declare an export flag explicitly.
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        registered = true
        refresh()
    }

    fun unregister() {
        if (!registered) return
        runCatching { appContext.unregisterReceiver(receiver) }
        registered = false
    }

    /**
     * Re-queries the current state. Call after the permission result comes
     * back, after Bluetooth is toggled on, or from a manual retry button.
     */
    fun refresh() {
        val granted = hasConnectPermission(appContext)
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _state.update {
                it.copy(
                    connection = XoConnectionState.Disconnected,
                    batteryPercent = null,
                    bluetoothEnabled = false,
                    hasConnectPermission = granted
                )
            }
            return
        }
        if (!granted) {
            // Without BLUETOOTH_CONNECT we cannot read names or connected
            // devices at all — stay in Searching and let the UI ask.
            _state.update { it.copy(bluetoothEnabled = true, hasConnectPermission = false) }
            return
        }

        val xoDevice = findConnectedXoDevice()
        _state.update { snapshot ->
            if (xoDevice != null) {
                val keepBattery =
                    (snapshot.connection as? XoConnectionState.Connected)
                        ?.deviceAddress == xoDevice.address
                snapshot.copy(
                    connection = XoConnectionState.Connected(
                        deviceName = xoDevice.safeName() ?: TARGET_DEVICE_NAME,
                        deviceAddress = xoDevice.address
                    ),
                    batteryPercent = if (keepBattery) snapshot.batteryPercent else null,
                    bluetoothEnabled = true,
                    hasConnectPermission = true
                )
            } else {
                snapshot.copy(
                    connection = XoConnectionState.Disconnected,
                    batteryPercent = null,
                    bluetoothEnabled = true,
                    hasConnectPermission = true
                )
            }
        }
    }

    /** Called by the ViewModel after a runtime-permission result. */
    fun onPermissionResult(granted: Boolean) {
        if (granted) {
            refresh()
        } else {
            _state.update { it.copy(hasConnectPermission = false) }
        }
    }

    // ------------------------------------------------------------------
    // BluetoothReceiver.Callback
    // ------------------------------------------------------------------

    override fun onDeviceConnected(device: BluetoothDevice) {
        if (!isTargetDevice(device)) return
        _state.update { snapshot ->
            val isSameDevice =
                (snapshot.connection as? XoConnectionState.Connected)
                    ?.deviceAddress == device.address
            snapshot.copy(
                connection = XoConnectionState.Connected(
                    deviceName = device.safeName() ?: TARGET_DEVICE_NAME,
                    deviceAddress = device.address
                ),
                // A fresh connection invalidates any stale battery reading;
                // the stack normally follows up with a battery broadcast.
                batteryPercent = if (isSameDevice) snapshot.batteryPercent else null,
                bluetoothEnabled = true
            )
        }
    }

    override fun onDeviceDisconnected(device: BluetoothDevice) {
        val currentAddress =
            (_state.value.connection as? XoConnectionState.Connected)?.deviceAddress
        val isCurrentDevice =
            currentAddress == null || currentAddress == device.address || isTargetDevice(device)
        if (!isCurrentDevice) return
        _state.update {
            it.copy(connection = XoConnectionState.Disconnected, batteryPercent = null)
        }
    }

    override fun onBatteryLevelChanged(device: BluetoothDevice?, levelPercent: Int) {
        if (levelPercent !in 0..100) return
        val current =
            _state.value.connection as? XoConnectionState.Connected
        val addressMatches = device == null ||
            current?.deviceAddress == null ||
            current.deviceAddress == device.address
        val deviceIsTarget = device == null || isTargetDevice(device)
        // Accept the reading when it is for our connected XO EV53, or when
        // it is the first sign (battery broadcast) of that device.
        val accept = when {
            current != null -> addressMatches && deviceIsTarget
            device != null -> isTargetDevice(device)
            else -> false
        }
        if (!accept) return

        _state.update { snapshot ->
            val connection = snapshot.connection as? XoConnectionState.Connected
                ?: XoConnectionState.Connected(
                    deviceName = device?.safeName() ?: TARGET_DEVICE_NAME,
                    deviceAddress = device?.address
                )
            snapshot.copy(
                connection = connection,
                batteryPercent = levelPercent.coerceIn(0, 100),
                bluetoothEnabled = true
            )
        }
    }

    override fun onBluetoothStateChanged(enabled: Boolean) {
        if (enabled) {
            refresh()
        } else {
            _state.update {
                it.copy(
                    connection = XoConnectionState.Disconnected,
                    batteryPercent = null,
                    bluetoothEnabled = false
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // Device lookup helpers (all SecurityException-safe)
    // ------------------------------------------------------------------

    private fun findConnectedXoDevice(): BluetoothDevice? {
        val manager = bluetoothManager ?: return null
        // A2DP (media) first, then the classic Headset profile — the EV53
        // reports battery over these profiles on most stacks.
        val profiles = intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
        for (profile in profiles) {
            val devices = runCatching { manager.getConnectedDevices(profile) }
                .getOrDefault(emptyList())
            devices.firstOrNull { isTargetDevice(it) }?.let { return it }
        }
        return null
    }

    private fun isTargetDevice(device: BluetoothDevice): Boolean {
        val name = device.safeName() ?: return false
        return name.contains(TARGET_DEVICE_NAME, ignoreCase = true)
    }

    /**
     * Device names require BLUETOOTH_CONNECT on API 31+ and may legitimately
     * be null (unknown / not yet resolved). Never let that crash the app.
     */
    @Suppress("DEPRECATION")
    private fun BluetoothDevice.safeName(): String? = runCatching {
        name
    }.getOrNull()?.takeIf { it.isNotBlank() }

    companion object {
        const val TARGET_DEVICE_NAME = "XO EV53"

        /** True when no runtime permission is required or it has been granted. */
        fun hasConnectPermission(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}
