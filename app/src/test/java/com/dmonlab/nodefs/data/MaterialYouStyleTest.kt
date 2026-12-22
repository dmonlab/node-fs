package com.dmonlab.nodefs.data

import com.dmonlab.nodefs.data.model.MaterialYouStyle
import com.dmonlab.nodefs.ui.theme.schemeForSourceColor
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MaterialYouStyleTest {
    private val seed = 0xFF6750A4.toInt()

    @Test
    fun systemStyleUsesPlatformPalette() {
        assertNull(schemeForSourceColor(seed, MaterialYouStyle.SYSTEM, dark = false))
        assertNull(schemeForSourceColor(seed, MaterialYouStyle.SYSTEM, dark = true))
    }

    @Test
    fun dynamicStylesProduceExpressiveSchemesForLightAndDark() {
        MaterialYouStyle.entries.filter { it != MaterialYouStyle.SYSTEM }.forEach { style ->
            val light = schemeForSourceColor(seed, style, dark = false)
            val dark = schemeForSourceColor(seed, style, dark = true)
            assertNotNull(light)
            assertNotNull(dark)
            assertNotEquals(light!!.primary, dark!!.primary)
            assertNotEquals(light.surface, dark.surface)
        }
    }

    @Test
    fun styleChoicesUseDistinctPalettes() {
        val tonal = schemeForSourceColor(seed, MaterialYouStyle.TONAL_SPOT, dark = false)!!
        val vibrant = schemeForSourceColor(seed, MaterialYouStyle.VIBRANT, dark = false)!!
        val expressive = schemeForSourceColor(seed, MaterialYouStyle.EXPRESSIVE, dark = false)!!
        assertNotEquals(tonal.primary, vibrant.primary)
        assertNotEquals(tonal.primary, expressive.primary)
        assertNotEquals(vibrant.primary, expressive.primary)
    }
}
