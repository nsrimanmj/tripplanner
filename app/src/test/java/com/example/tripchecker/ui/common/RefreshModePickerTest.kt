package com.example.tripchecker.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshModePickerTest {
    private fun mode(id: Int, rate: Float, w: Int = 1080, h: Int = 2400, seamless: List<Float>? = null) =
        DisplayModeSpec(id, w, h, rate, seamless)

    /** The owner's vivo: two resolutions, 60/90/120/144 at each, all seamless within a resolution. */
    private val vivo =
        listOf(1260 to 2800, 1080 to 2400).flatMapIndexed { r, (w, h) ->
            listOf(120f, 144f, 90f, 60f).mapIndexed { i, rate ->
                mode(r * 4 + i + 1, rate, w, h, listOf(60f, 90f, 120f, 144f).filter { it != rate })
            }
        }

    @Test
    fun `vivo at 60 Hz picks 120 Hz at the same resolution, not 144 and not the other resolution`() {
        val current = vivo.single { it.width == 1080 && it.refreshRate == 60f }
        val picked = RefreshModePicker.pick(current, vivo, maxRate = 120f)!!
        assertEquals(120f, picked.refreshRate)
        assertEquals(1080, picked.width)
    }

    @Test
    fun `already boosted screen keeps asking for the same mode`() {
        val boosted = vivo.single { it.width == 1080 && it.refreshRate == 120f }
        assertEquals(boosted.id, RefreshModePicker.pick(boosted, vivo, 120f)?.id)
    }

    @Test
    fun `60 Hz only screen requests nothing`() {
        val only = mode(1, 60f)
        assertNull(RefreshModePicker.pick(only, listOf(only), 120f))
    }

    @Test
    fun `pixel emulator with 60 30 and 20 Hz modes keeps 60, a no-op`() {
        val modes = listOf(mode(1, 60f, seamless = listOf(30f, 20f)), mode(2, 30f), mode(3, 20f))
        assertEquals(1, RefreshModePicker.pick(modes[0], modes, 120f)?.id)
    }

    @Test
    fun `90 Hz phone picks 90`() {
        val modes = listOf(mode(1, 60f, seamless = listOf(90f)), mode(2, 90f, seamless = listOf(60f)))
        assertEquals(2, RefreshModePicker.pick(modes[0], modes, 120f)?.id)
    }

    @Test
    fun `modes that would blank the screen are skipped`() {
        val current = mode(1, 60f, seamless = listOf(90f))
        val modes = listOf(current, mode(2, 90f), mode(3, 120f))
        assertEquals(2, RefreshModePicker.pick(current, modes, 120f)?.id)
    }

    @Test
    fun `without seamless info any same resolution mode is allowed`() {
        val current = mode(1, 60f)
        val modes = listOf(current, mode(2, 120f), mode(3, 120f, w = 1440, h = 3200))
        assertEquals(2, RefreshModePicker.pick(current, modes, 120f)?.id)
    }

    @Test
    fun `samsung style 48 to 120 adaptive panel picks 120`() {
        val rates = listOf(48f, 60f, 96f, 120f)
        val modes = rates.mapIndexed { i, r -> mode(i + 1, r, seamless = rates - r) }
        assertEquals(120f, RefreshModePicker.pick(modes[1], modes, 120f)?.refreshRate)
    }
}
