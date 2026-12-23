package com.xoev53.companion.model

/**
 * EQ model shared by the UI, the [com.xoev53.companion.audio.AudioFxController]
 * and persistence.
 *
 * The XO EV53 firmware exposes no writable BLE EQ characteristics, so every
 * value here is applied through the Android system audio effects framework
 * (session 0 / global output) instead — see AudioFxController.
 */

/** Number of logical EQ bands presented in the UI. */
const val EQ_BAND_COUNT = 5

/** UI gain limits, in decibels. Individual devices may offer less; the
 *  controller always clamps to the device-reported band level range. */
const val EQ_MIN_GAIN_DB = -10
const val EQ_MAX_GAIN_DB = 10

/** Nominal centre frequencies (Hz) of the 5 logical bands. Used as labels
 *  whenever the device does not report its own band frequencies, or reports
 *  a different band count than the UI. */
val NOMINAL_BAND_FREQUENCIES_HZ: List<Int> = listOf(60, 230, 910, 3_600, 14_000)

/**
 * Built-in presets.
 *
 * @property gainsDb per-band gain in dB, length [EQ_BAND_COUNT]; empty for
 *  [CUSTOM], which means "whatever the user dialled in".
 * @property bassStrength BassBoost strength 0..1000 (0 for presets that
 *  should not add extra bass on top of the band gains).
 */
enum class EqPreset(
    val label: String,
    val gainsDb: List<Int>,
    val bassStrength: Int
) {
    FLAT(
        label = "Flat",
        gainsDb = listOf(0, 0, 0, 0, 0),
        bassStrength = 0
    ),
    BASS_BOOST(
        label = "Bass Boost",
        // +6 dB low bands, gentle lift up top.
        gainsDb = listOf(6, 4, 0, 2, 4),
        bassStrength = 700
    ),
    VOCAL(
        label = "Vocals",
        // Reduced lows, boosted 1–3 kHz presence range.
        gainsDb = listOf(-4, -2, 3, 6, 2),
        bassStrength = 100
    ),
    POP(
        label = "Pop / Electronic",
        // V-shaped curve: boosted lows and highs, scooped mids.
        gainsDb = listOf(5, 2, -1, 3, 6),
        bassStrength = 400
    ),
    CUSTOM(
        label = "Custom",
        gainsDb = emptyList(),
        bassStrength = 0
    );

    companion object {
        fun fromName(name: String?): EqPreset =
            entries.firstOrNull { it.name == name } ?: FLAT
    }
}

/**
 * The complete, persistable EQ state.
 *
 * @property gainsDb current per-band gains in dB. Always length
 *  [EQ_BAND_COUNT] and clamped to [[EQ_MIN_GAIN_DB], [EQ_MAX_GAIN_DB]].
 */
data class EqSettings(
    val preset: EqPreset = EqPreset.FLAT,
    val gainsDb: List<Int> = List(EQ_BAND_COUNT) { 0 },
    val bassStrength: Int = 0,
    val enabled: Boolean = true
) {
    init {
        require(gainsDb.size == EQ_BAND_COUNT) {
            "Expected $EQ_BAND_COUNT band gains, got ${gainsDb.size}"
        }
    }

    /** Returns a copy with one band changed; touching a slider always
     *  switches the active preset to [EqPreset.CUSTOM]. */
    fun withBandGain(index: Int, gainDb: Int): EqSettings {
        require(index in gainsDb.indices) { "Band index out of range: $index" }
        return copy(
            preset = EqPreset.CUSTOM,
            gainsDb = gainsDb.mapIndexed { i, existing ->
                if (i == index) gainDb.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB) else existing
            }
        )
    }

    /** Returns a copy with the bass strength changed (0..1000) and the
     *  preset marked [EqPreset.CUSTOM] — unless it still equals the preset's
     *  own bass value is irrelevant; manual edits are always Custom. */
    fun withBassStrength(strength: Int): EqSettings = copy(
        preset = EqPreset.CUSTOM,
        bassStrength = strength.coerceIn(0, BASS_BOOST_MAX)
    )

    companion object {
        const val BASS_BOOST_MAX = 1000

        val Default = EqSettings()
    }
}
