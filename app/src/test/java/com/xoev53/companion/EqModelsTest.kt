package com.xoev53.companion

import com.xoev53.companion.audio.AudioFxController
import com.xoev53.companion.model.EQ_BAND_COUNT
import com.xoev53.companion.model.EQ_MAX_GAIN_DB
import com.xoev53.companion.model.EQ_MIN_GAIN_DB
import com.xoev53.companion.model.EqPreset
import com.xoev53.companion.model.EqSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-logic tests for the EQ model + AudioFX band mapping. These run on
 * the JVM (`./gradlew test`) — no emulator or headphones required.
 */
class EqModelsTest {

    @Test
    fun `built-in presets define five in-range bands`() {
        EqPreset.entries
            .filter { it != EqPreset.CUSTOM }
            .forEach { preset ->
                assertEquals(preset.label, EQ_BAND_COUNT, preset.gainsDb.size)
                preset.gainsDb.forEach { gain ->
                    assertTrue(
                        "$gain dB out of range for ${preset.label}",
                        gain in EQ_MIN_GAIN_DB..EQ_MAX_GAIN_DB
                    )
                }
                assertTrue(preset.bassStrength in 0..1000)
            }
    }

    @Test
    fun `flat preset is silent`() {
        assertTrue(EqPreset.FLAT.gainsDb.all { it == 0 })
        assertEquals(0, EqPreset.FLAT.bassStrength)
    }

    @Test
    fun `changing a band switches to custom and clamps gain`() {
        val changed = EqSettings.Default.withBandGain(2, 99)
        assertEquals(EqPreset.CUSTOM, changed.preset)
        assertEquals(EQ_MAX_GAIN_DB, changed.gainsDb[2])

        val lowered = EqSettings.Default.withBandGain(0, -99)
        assertEquals(EQ_MIN_GAIN_DB, lowered.gainsDb[0])
    }

    @Test
    fun `bass strength is clamped between 0 and 1000`() {
        assertEquals(1000, EqSettings.Default.withBassStrength(5000).bassStrength)
        assertEquals(0, EqSettings.Default.withBassStrength(-5).bassStrength)
        assertEquals(EqPreset.CUSTOM, EqSettings.Default.withBassStrength(10).preset)
    }

    @Test
    fun `5 logical bands map 1-to-1 onto 5 device bands`() {
        for (band in 0 until 5) {
            assertEquals(
                band,
                AudioFxController.mapLogicalBandToDeviceBand(band, 5, 5)
            )
        }
    }

    @Test
    fun `logical bands spread across a 10-band device`() {
        val mapped = (0 until 5).map { logical ->
            AudioFxController.mapLogicalBandToDeviceBand(logical, 5, 10)
        }
        assertEquals(listOf(0, 2, 5, 7, 9), mapped)
    }

    @Test
    fun `logical bands collapse safely onto a 3-band device`() {
        val mapped = (0 until 5).map { logical ->
            AudioFxController.mapLogicalBandToDeviceBand(logical, 5, 3)
        }
        assertEquals(listOf(0, 1, 1, 2, 2), mapped)
        assertTrue(mapped.all { it in 0..2 })
    }

    @Test
    fun `unknown preset names fall back to flat`() {
        assertEquals(EqPreset.FLAT, EqPreset.fromName("does-not-exist"))
        assertEquals(EqPreset.FLAT, EqPreset.fromName(null))
        assertEquals(EqPreset.VOCAL, EqPreset.fromName("VOCAL"))
    }
}
