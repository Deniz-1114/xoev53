package com.xoev53.companion.data

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Thin [BroadcastReceiver] that normalises the three Bluetooth broadcasts the
 * companion cares about into typed callbacks:
 *
 *  * [BluetoothDevice.ACTION_ACL_CONNECTED] / [BluetoothDevice.ACTION_ACL_DISCONNECTED]
 *  * [ACTION_BATTERY_LEVEL_CHANGED] (extra [EXTRA_BATTERY_LEVEL])
 *  * [BluetoothAdapter.ACTION_STATE_CHANGED]
 *
 * The receiver itself holds no state and does no filtering; all decisions
 * (is this an "XO EV53"?) live in [BluetoothStateRepository], which makes the
 * filtering logic unit-testable without a device farm.
 *
 * Registered dynamically by [BluetoothStateRepository.register] — see the
 * comment in AndroidManifest.xml for why there is no manifest receiver.
 */
class BluetoothReceiver(
    private val callback: Callback
) : BroadcastReceiver() {

    interface Callback {
        fun onDeviceConnected(device: BluetoothDevice)
        fun onDeviceDisconnected(device: BluetoothDevice)

        /** [level] is 0..100, or -1 when the broadcast carried no usable value. */
        fun onBatteryLevelChanged(device: BluetoothDevice?, levelPercent: Int)

        fun onBluetoothStateChanged(enabled: Boolean)
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                intent.deviceExtra()?.let(callback::onDeviceConnected)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                intent.deviceExtra()?.let(callback::onDeviceDisconnected)
            }
            ACTION_BATTERY_LEVEL_CHANGED -> {
                val level = intent.getIntExtra(
                    EXTRA_BATTERY_LEVEL,
                    /* defaultValue = */ -1
                )
                callback.onBatteryLevelChanged(intent.deviceExtra(), level)
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(
                    BluetoothAdapter.EXTRA_STATE,
                    BluetoothAdapter.STATE_OFF
                )
                callback.onBluetoothStateChanged(state == BluetoothAdapter.STATE_ON)
            }
        }
    }

    /**
     * Extracts the [BluetoothDevice] extra. The typed overload exists only
     * from API 33; [Intent.getParcelableExtra(String)] is deprecated there,
     * hence the version split.
     */
    @Suppress("DEPRECATION")
    private fun Intent.deviceExtra(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice
        }

    companion object {
        /**
         * [BluetoothDevice.ACTION_BATTERY_LEVEL_CHANGED] was added in API 28,
         * above our minSdk (26). Referencing the constant would be an API-level
         * lint error (even though the string is inlined), so the wire value is
         * spelled out here. [EXTRA_BATTERY_LEVEL] is likewise API 28+.
         */
        const val ACTION_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
}
