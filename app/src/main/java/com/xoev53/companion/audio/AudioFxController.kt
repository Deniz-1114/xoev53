package com.xoev53.companion.audio

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import com.xoev53.companion.model.EQ_BAND_COUNT
import com.xoev53.companion.model.EQ_MAX_GAIN_DB
import com.xoev53.companion.model.EQ_MIN_GAIN_DB
import com.xoev53.companion.model.EqSettings
import com.xoev53.companion.model.NOMINAL_BAND_FREQUENCIES_HZ
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * Owns the system [Equalizer] + [BassBoost] effects for the GLOBAL output
 * (audio session 0).
 *
 * Why session 0? The XO EV53 firmware has no writable BLE EQ characteristic,
 * so the companion shapes the audio the phone is already producing. Session
 * 0 is the output-mix session: every media stream routed by Android passes
 * through it, including audio sent to the headphones over A2DP. The trade-off
 * is documented in the UI: the EQ colours ALL device output while attached,
 * not just audio going to the EV53.
 *
 * Lifecycle contract (enforced by the ViewModel):
 *  * [attach] — when the app starts and whenever the XO EV53 connects.
 *  * [release] — when the XO EV53 disconnects and when the ViewModel clears.
 *  * [apply] — instantly on any settings change while attached.
 *
 * Everything is defensive: several OEMs / emulators have no session-0 effect
 * implementation, in which case the constructors throw and this controller
 * simply reports [isSupported] = false so the UI can show a banner instead
 * of crashing.
 *
 * Devices do not all expose exactly 5 bands. When the reported band count
 * differs, each logical UI band is mapped to the nearest device band
 * (see [mapLogicalBandToDeviceBand]); gains are always clamped to the
 * device-reported level range intersected with the UI's ±10 dB.
 */
class AudioFxController {

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null

    private val _isSupported = MutableStateFlow(true)
    /** False once instantiation has failed (emulator / unsupported OEM). */
    val isSupported: StateFlow<Boolean> = _isSupported.asStateFlow()

    private val _isAttached = MutableStateFlow(false)
    val isAttached: StateFlow<Boolean> = _isAttached.asStateFlow()

    private val _bandFrequenciesHz =
        MutableStateFlow(NOMINAL_BAND_FREQUENCIES_HZ)
    /**
     * Actual per-device band centre frequencies in Hz when known (length =
     * device band count), otherwise the nominal 5-band layout. The UI pairs
     * entries with its logical sliders by index when lengths match, and
     * falls back to [NOMINAL_BAND_FREQUENCIES_HZ] when they do not.
     */
    val bandFrequenciesHz: StateFlow<List<Int>> = _bandFrequenciesHz.asStateFlow()

    private val _levelRangeDb = MutableStateFlow(EQ_MIN_GAIN_DB..EQ_MAX_GAIN_DB)
    /** Effective slider range in dB after clamping to the device range. */
    val levelRangeDb: StateFlow<IntRange> = _levelRangeDb.asStateFlow()

    /**
     * Creates the effects if needed. Returns true when an equalizer is ready.
     * Idempotent — calling it while already attached is a no-op.
     */
    @Synchronized
    fun attach(): Boolean {
        if (equalizer != null) return true
        return try {
            val eq = Equalizer(0, GLOBAL_AUDIO_SESSION)
            val bass = runCatching { BassBoost(0, GLOBAL_AUDIO_SESSION) }.getOrNull()
            equalizer = eq
            bassBoost = bass
            readDeviceCapabilities(eq)
            _isSupported.value = true
            _isAttached.value = true
            true
        } catch (e: Exception) {
            // RuntimeException / IllegalArgumentException when no effect
            // implementation exists for session 0 (common on emulators).
            // EquipmentException is an IllegalStateException subclass, also
            // covered. Never propagate: the UI degrades gracefully.
            releaseInternal()
            _isSupported.value = false
            _isAttached.value = false
            false
        }
    }

    /**
     * Pushes [settings] into the live effects. No-op (returns false) when
     * detached — the ViewModel calls [attach] at connect time and re-applies
     * the persisted settings then, so sliders still work (and persist) while
     * the headphones are disconnected.
     */
    @Synchronized
    fun apply(settings: EqSettings): Boolean {
        val eq = equalizer ?: return false
        return try {
            val deviceBandCount = eq.numberOfBands.toInt()
            val (rangeMinDb, rangeMaxDb) = effectiveRangeDb()
            settings.gainsDb.forEachIndexed { logicalBand, gainDb ->
                if (deviceBandCount <= 0) return@forEachIndexed
                val deviceBand = mapLogicalBandToDeviceBand(
                    logicalBand = logicalBand,
                    logicalBandCount = EQ_BAND_COUNT,
                    deviceBandCount = deviceBandCount
                )
                // Equalizer levels are millibels (1 dB = 100 mB).
                val levelMb = gainDb.coerceIn(rangeMinDb, rangeMaxDb) * 100
                eq.setBandLevel(deviceBand.toShort(), levelMb.toShort())
            }
            bassBoost?.let { bass ->
                // BassBoost strength is 0..1000 (per-mille), passed as a Short.
                bass.setStrength(settings.bassStrength.coerceIn(0, 1000).toShort())
                bass.setEnabled(settings.enabled && settings.bassStrength > 0)
            }
            eq.setEnabled(settings.enabled)
            true
        } catch (e: Exception) {
            // A single bad call must never take the app down; mark the
            // controller unusable so the UI can tell the user.
            _isSupported.value = false
            false
        }
    }

    /** Disables and releases both effects. Safe to call repeatedly. */
    @Synchronized
    fun release() {
        releaseInternal()
        _isAttached.value = false
        // isSupported intentionally keeps its last known value: releasing
        // on disconnect is normal operation, not a support failure.
    }

    private fun releaseInternal() {
        // Best-effort disable first so closing the app never leaves a
        // stuck-on effect colouring the whole device's audio.
        runCatching { equalizer?.setEnabled(false) }
        runCatching { bassBoost?.setEnabled(false) }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
    }

    private fun readDeviceCapabilities(eq: Equalizer) {
        runCatching {
            val bandCount = eq.numberOfBands.toInt()
            val (rangeMinDb, rangeMaxDb) = effectiveRangeDb(eq)
            _levelRangeDb.value = rangeMinDb..rangeMaxDb
            if (bandCount > 0) {
                val frequencies = (0 until bandCount).map { band ->
                    // getBandFreqRange returns millihertz; centre = midpoint.
                    val range = eq.getBandFreqRange(band.toShort())
                    if (range.size == 2) {
                        ((range[0] + range[1]) / 2 / 1000).coerceAtLeast(1)
                    } else {
                        NOMINAL_BAND_FREQUENCIES_HZ.getOrElse(band) { 0 }
                    }
                }
                if (frequencies.all { it > 0 }) {
                    _bandFrequenciesHz.value = frequencies
                }
            }
        }
        // Capability read failures keep the nominal defaults; attach() has
        // already succeeded, which is what matters for basic operation.
    }

    private fun effectiveRangeDb(eq: Equalizer? = equalizer): Pair<Int, Int> {
        val deviceRange = runCatching { eq?.bandLevelRange }
            .getOrNull()
            ?.takeIf { it.size == 2 }
        val deviceMinDb = (deviceRange?.get(0)?.toInt() ?: (EQ_MIN_GAIN_DB * 100)) / 100
        val deviceMaxDb = (deviceRange?.get(1)?.toInt() ?: (EQ_MAX_GAIN_DB * 100)) / 100
        // Intersect device capability with the UI contract of ±10 dB. A
        // degenerate intersection (exotic OEM reporting) falls back to the
        // full UI range so slider maths (steps, ranges) stays sane.
        val lo = maxOf(deviceMinDb, EQ_MIN_GAIN_DB)
        val hi = minOf(deviceMaxDb, EQ_MAX_GAIN_DB)
        return if (lo < hi) lo to hi else EQ_MIN_GAIN_DB to EQ_MAX_GAIN_DB
    }

    companion object {
        /** Session 0 is Android's global output-mix session. */
        const val GLOBAL_AUDIO_SESSION = 0

        /**
         * Maps a logical UI band (0-based, [logicalBandCount] bands) to the
         * nearest device band (0-based, [deviceBandCount] bands).
         *
         * Pure and unit-tested: with 5 logical and 5 device bands this is
         * the identity; with 10 device bands the logical bands land on
         * device bands 0, 2, 5, 7, 9 — a spread across the spectrum.
         */
        fun mapLogicalBandToDeviceBand(
            logicalBand: Int,
            logicalBandCount: Int,
            deviceBandCount: Int
        ): Int {
            require(logicalBandCount > 0 && deviceBandCount > 0)
            if (logicalBandCount == 1 || deviceBandCount == 1) return 0
            val ratio = logicalBand.toFloat() / (logicalBandCount - 1).toFloat()
            return (ratio * (deviceBandCount - 1)).roundToInt()
                .coerceIn(0, deviceBandCount - 1)
        }
    }
}
