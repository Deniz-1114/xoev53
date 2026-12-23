package com.xoev53.companion.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xoev53.companion.audio.AudioFxController
import com.xoev53.companion.data.BluetoothStateRepository
import com.xoev53.companion.data.BluetoothConnectionSnapshot
import com.xoev53.companion.data.EqSettingsRepository
import com.xoev53.companion.data.XoConnectionState
import com.xoev53.companion.model.EQ_MAX_GAIN_DB
import com.xoev53.companion.model.EQ_MIN_GAIN_DB
import com.xoev53.companion.model.EqPreset
import com.xoev53.companion.model.EqSettings
import com.xoev53.companion.model.NOMINAL_BAND_FREQUENCIES_HZ
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Immutable UI state for the single dashboard screen. Everything the
 * composables render comes from here — no Bluetooth or AudioFX types leak
 * into the UI layer.
 */
data class MainUiState(
    val connection: XoConnectionState = XoConnectionState.Searching,
    val batteryPercent: Int? = null,
    val bluetoothEnabled: Boolean = false,
    val hasBluetoothPermission: Boolean = true,

    val eqSettings: EqSettings = EqSettings.Default,
    /** False on emulators / OEMs without a session-0 effect implementation. */
    val isAudioFxSupported: Boolean = true,
    val isAudioFxAttached: Boolean = false,
    /** Device-reported band centres (Hz), nominal layout as fallback. */
    val bandFrequenciesHz: List<Int> = NOMINAL_BAND_FREQUENCIES_HZ,
    /** Effective slider range in dB (device range ∩ ±10 dB). */
    val levelRangeDb: IntRange = EQ_MIN_GAIN_DB..EQ_MAX_GAIN_DB
) {
    val isConnected: Boolean get() = connection is XoConnectionState.Connected
}

/**
 * Wires [BluetoothStateRepository], [AudioFxController] and
 * [EqSettingsRepository] together:
 *
 *  * Bluetooth Connected  → attach effects, apply persisted settings.
 *  * Bluetooth Disconnected (transition out of Connected) → release effects.
 *  * Any user edit → update state immediately, apply to live effects,
 *    persist (debounced while dragging sliders).
 *  * Persisted settings arriving from DataStore → adopt + apply.
 *
 * Constructed via the default AndroidViewModel factory (`viewModel()` in
 * Compose / `by viewModels()` in the Activity), so no DI framework is
 * needed while the graph stays this small.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val bluetoothRepository = BluetoothStateRepository(application)
    private val audioFxController = AudioFxController()
    private val eqSettingsRepository = EqSettingsRepository(application)

    private val _uiState = MutableStateFlow(
        MainUiState(
            bluetoothEnabled = false,
            hasBluetoothPermission =
                BluetoothStateRepository.hasConnectPermission(application)
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var persistJob: Job? = null

    init {
        bluetoothRepository.register()

        // Observe Bluetooth first so refresh() above has already seeded the
        // snapshot; collect() gets the current value immediately.
        viewModelScope.launch {
            var wasConnected = _uiState.value.isConnected
            bluetoothRepository.state.collect { snapshot ->
                applyBluetoothSnapshot(snapshot)
                val nowConnected = snapshot.connection is XoConnectionState.Connected
                if (nowConnected && !wasConnected) {
                    // Headphones (re)connected: attach and re-apply the
                    // persisted EQ exactly as the user left it.
                    if (audioFxController.attach()) {
                        audioFxController.apply(_uiState.value.eqSettings)
                    }
                } else if (!nowConnected && wasConnected) {
                    // Cleanly release so global output is no longer coloured
                    // while the EV53 is away. Settings stay persisted.
                    audioFxController.release()
                }
                wasConnected = nowConnected
                syncAudioFxFlags()
                syncAudioFxCapabilities()
            }
        }

        // Persisted EQ settings.
        viewModelScope.launch {
            eqSettingsRepository.settingsFlow.collect { persisted ->
                if (persisted == _uiState.value.eqSettings) return@collect
                _uiState.update { it.copy(eqSettings = persisted) }
                if (audioFxController.isAttached.value) {
                    audioFxController.apply(persisted)
                }
                syncAudioFxFlags()
            }
        }

        // Try attaching right away (session 0 exists independently of the
        // headphones). If the EV53 is currently disconnected, the collector
        // above releases again on the Connected→other transition; while
        // disconnected, edits are persisted and applied on next connect.
        // Attaching at start also lets on-device emulators report
        // "unsupported" immediately instead of on first connect.
        if (audioFxController.attach()) {
            audioFxController.apply(_uiState.value.eqSettings)
        }
        syncAudioFxFlags()
        syncAudioFxCapabilities()
    }

    // ------------------------------------------------------------------
    // User actions
    // ------------------------------------------------------------------

    fun onPresetSelected(preset: EqPreset) {
        if (preset == EqPreset.CUSTOM) {
            // "Custom" is a label for the user's own settings, not a sound.
            updateSettings(_uiState.value.eqSettings.copy(preset = EqPreset.CUSTOM))
            return
        }
        // Choosing a preset is an explicit "make it sound like this":
        // it also turns the master EQ on.
        updateSettings(
            _uiState.value.eqSettings.copy(
                preset = preset,
                gainsDb = preset.gainsDb,
                bassStrength = preset.bassStrength,
                enabled = true
            ),
            persistImmediately = true
        )
        if (audioFxController.attach()) {
            audioFxController.apply(_uiState.value.eqSettings)
        }
        syncAudioFxFlags()
        syncAudioFxCapabilities()
    }

    fun onBandGainChanged(bandIndex: Int, gainDb: Int) {
        val updated = _uiState.value.eqSettings.withBandGain(bandIndex, gainDb)
        updateSettings(updated, persistImmediately = false)
    }

    fun onBassStrengthChanged(strength: Int) {
        val updated = _uiState.value.eqSettings.withBassStrength(strength)
        updateSettings(updated, persistImmediately = false)
    }

    fun onEqToggled(enabled: Boolean) {
        updateSettings(
            _uiState.value.eqSettings.copy(enabled = enabled),
            persistImmediately = true
        )
        if (enabled && audioFxController.attach()) {
            audioFxController.apply(_uiState.value.eqSettings)
        } else if (!enabled) {
            // Instant bypass without releasing the effect objects, so
            // toggling back on is immediate.
            audioFxController.apply(_uiState.value.eqSettings)
        }
        syncAudioFxFlags()
        syncAudioFxCapabilities()
    }

    fun onBluetoothPermissionResult(granted: Boolean) {
        bluetoothRepository.onPermissionResult(granted)
        _uiState.update { it.copy(hasBluetoothPermission = granted) }
    }

    /** Re-checks permission + connected devices (also used on ON_RESUME). */
    fun refreshBluetooth() {
        val granted = BluetoothStateRepository.hasConnectPermission(getApplication())
        _uiState.update { it.copy(hasBluetoothPermission = granted) }
        bluetoothRepository.refresh()
    }

    fun onManualReconnectCheck() = refreshBluetooth()

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun applyBluetoothSnapshot(snapshot: BluetoothConnectionSnapshot) {
        _uiState.update { state ->
            state.copy(
                connection = snapshot.connection,
                batteryPercent = snapshot.batteryPercent,
                bluetoothEnabled = snapshot.bluetoothEnabled,
                hasBluetoothPermission = snapshot.hasConnectPermission
            )
        }
    }

    private fun updateSettings(settings: EqSettings, persistImmediately: Boolean = false) {
        _uiState.update { it.copy(eqSettings = settings) }
        if (audioFxController.isAttached.value) {
            audioFxController.apply(settings)
        }
        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            if (!persistImmediately) delay(PERSIST_DEBOUNCE_MS)
            // Read the latest state so a burst of slider events persists
            // only the final value.
            eqSettingsRepository.save(_uiState.value.eqSettings)
        }
    }

    private fun syncAudioFxFlags() {
        _uiState.update { state ->
            state.copy(
                isAudioFxSupported = audioFxController.isSupported.value,
                isAudioFxAttached = audioFxController.isAttached.value
            )
        }
    }

    private fun syncAudioFxCapabilities() {
        _uiState.update { state ->
            state.copy(
                bandFrequenciesHz = audioFxController.bandFrequenciesHz.value,
                levelRangeDb = audioFxController.levelRangeDb.value
            )
        }
    }

    override fun onCleared() {
        persistJob?.cancel()
        bluetoothRepository.unregister()
        audioFxController.release()
        super.onCleared()
    }

    private companion object {
        const val PERSIST_DEBOUNCE_MS = 300L
    }
}
