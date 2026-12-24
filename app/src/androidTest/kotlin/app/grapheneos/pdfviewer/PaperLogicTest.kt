package app.grapheneos.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PaperLogicTest {

    /** Runs [follower] for [seconds] in tenths of a second; returns the page's luminance after each. */
    private fun follow(
        follower: LightFollower,
        seconds: Int,
        evening: Boolean = false,
        lux: (step: Int) -> Float
    ): List<Float> = List(seconds * 10) { step ->
        follower.step(lux(step), evening, 0.1f)
        follower.luminance
    }

    @Test
    fun pageLuminanceFollowsTheTable() {
        val table = mapOf(5f to 10f, 50f to 40f, 100f to 60f, 300f to 105f, 500f to 160f, 1000f to 260f)
        for ((lux, luminance) in table) assertEquals(luminance, pageLuminance(lux, false), 0.01f)
        assertEquals(50f, pageLuminance(75f, false), 0.01f)
        assertEquals(82.5f, pageLuminance(200f, false), 0.01f)
    }

    @Test
    fun pageLuminanceStaysInsideTheTable() {
        assertEquals(10f, pageLuminance(0f, false), 0f)
        assertEquals(260f, pageLuminance(40_000f, false), 0f)
    }

    @Test
    fun eveningIsCapped() {
        assertEquals(50f, pageLuminance(1000f, true), 0f)
        assertEquals(10f, pageLuminance(2f, true), 0f)
        assertEquals(listOf(true, true, false, false, true), listOf(0, 5, 6, 19, 20).map(::isEvening))
    }

    @Test
    fun brightnessFollowsTheSliderInsideItsLimits() {
        val usual = windowBrightness(100f, 0f)
        assertEquals(usual * 2, windowBrightness(100f, 1f), 1e-4f)
        assertEquals(usual / 2, windowBrightness(100f, -1f), 1e-4f)
        assertEquals(1f, windowBrightness(5_000f, 1.5f), 0f)
        // Never as dark as the panel can go, not even in the dark with the slider at its end.
        assertEquals(0.01f, windowBrightness(pageLuminance(0f, true), LIGHT_SHIFT_RANGE.start), 0f)
    }

    @Test
    fun theFirstReadingCountsAtOnce() {
        val follower = LightFollower()
        follower.step(300f, false, 0.1f)
        assertEquals(105f, follower.luminance, 0.01f)
        assertTrue(follower.settled)
    }

    @Test
    fun shadowsFlickerAndSmallChangesDoNothing() {
        val follower = LightFollower()
        follow(follower, 1) { 300f }
        // A hand over the sensor for two seconds.
        val shadow = follow(follower, 12) { if (it < 20) 5f else 300f }
        // A lamp switching between bright and dark ten times a second.
        val flicker = follow(follower, 12) { if (it % 2 == 0) 1000f else 50f }
        val drift = follow(follower, 12) { 300f + it / 4f }
        assertTrue((shadow + flicker + drift).all { it == 105f })
    }

    @Test
    fun glidesToANewLightInStepsTooSmallToSee() {
        val follower = LightFollower()
        follow(follower, 1) { 300f }
        val glide = follow(follower, 40) { 10f }
        assertEquals(pageLuminance(10f, false), glide.last(), 0.5f)
        assertTrue(follower.settled)
        glide.zipWithNext().forEach { (a, b) ->
            assertTrue("the page only gets darker", b <= a)
            assertTrue("no step over 8 %", abs(b / a - 1f) < 0.08f)
        }
    }

    @Test
    fun theEveningDimsAnUnchangedRoom() {
        val follower = LightFollower()
        follow(follower, 1) { 500f }
        assertEquals(50f, follow(follower, 40, evening = true) { 500f }.last(), 1.5f)
    }

    @Test
    fun smallTextIsOfferedAComfortableZoom() {
        // 11 point text on an A4 page that fits a phone's width.
        val zoom = comfortableZoom(5.28f, 0.69f)!!
        assertEquals(6.4f, 5.28f * zoom, 1e-3f)
        assertNull(comfortableZoom(5.28f, zoom))
        assertNull(comfortableZoom(9f, 1f))
        assertNull("a scan has no text", comfortableZoom(0f, 0.5f))
    }

    @Test
    fun textureIsRememberedByItsStrength() {
        for (texture in PaperTexture.entries) assertEquals(texture, PaperTexture.fromStrength(texture.strength))
        assertEquals(PaperTexture.Normal, PaperTexture.fromStrength(7f))
        assertFalse(PaperTexture.entries.any { it.strength > 1.2f })
    }
}
