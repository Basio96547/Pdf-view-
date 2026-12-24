package app.grapheneos.pdfviewer.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.hypot

/** The writing on glass stays at 4.5:1 or better, computed from the numbers the glass is drawn with. */
class GlassContrastTest {
    private fun mix(a: Double, b: Double, t: Double) = a + (b - a) * t
    private fun Color.rgb() = doubleArrayOf(red.toDouble(), green.toDouble(), blue.toDouble())
    private fun light(c: DoubleArray) =
        c.map { if (it <= .04045) it / 12.92 else Math.pow((it + .055) / 1.055, 2.4) }.let { .2126 * it[0] + .7152 * it[1] + .0722 * it[2] }
    private fun contrast(a: DoubleArray, b: DoubleArray): Double {
        val x = light(a)
        val y = light(b)
        return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
    }
    private fun over(top: Color, below: DoubleArray) =
        top.rgb().let { t -> DoubleArray(3) { mix(below[it], t[it], top.alpha.toDouble()) } }

    private val onLight = mapOf("ink" to InkLight, "quiet" to QuietLight, "right" to correctInk(false), "wrong" to Color(0xFF8C1D18))
    private val onDark = mapOf("ink" to InkDark, "quiet" to QuietDark, "right" to correctInk(true), "wrong" to Color(0xFFFFDAD6))

    // Right answers are written on panes only.
    private val onLiveLight = onLight - "right" + ("quiet" to LiveQuietLight)
    private val onLiveDark = onDark - "right" + ("quiet" to LiveQuietDark)

    @Test
    fun writingOnLiveGlassIsReadableOverAnyPage() {
        for (line in listOf(
            "float3 navy = float3(0.078, 0.106, 0.18);",
            "b = clamp(mix(float3(y), b, 1.35), 0.0, 1.0);",
            "float t = mix(mix(0.44, 0.78, smoothstep(0.15, 0.85, y)), mix(0.80, 0.44, y), lite);",
            "v = float4(mix(b, base, mix(t, max(t, 0.82), dens)), 1.0);"
        )) assertTrue("the shader changed, change this test with it: $line", line in GlassShader.AGSL)
        val steps = (0..12).map { it / 12.0 }
        for (lite in listOf(true, false)) for (dense in listOf(0.0, 1.0)) for ((name, ink) in if (lite) onLiveLight else onLiveDark) {
            var worst = 99.0
            for (r in steps) for (g in steps) for (b in steps) {
                val y = .3 * r + .59 * g + .11 * b
                // Light glass lies only over a light page: wantsLightGlass.
                if (lite && y < .5) continue
                val s = ((y - .15) / .7).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
                val t = (if (lite) mix(.80, .44, y) else mix(.44, .78, s)).let { mix(it, maxOf(it, .82), dense) }
                val base = if (lite) doubleArrayOf(1.0, 1.0, 1.0) else doubleArrayOf(.078, .106, .18)
                val page = doubleArrayOf(r, g, b)
                worst = minOf(worst, contrast(ink.rgb(), DoubleArray(3) { mix(mix(y, page[it], 1.35).coerceIn(0.0, 1.0), base[it], t) }))
            }
            assertTrue("$name on ${if (lite) "light" else "dark"} glass, dense $dense: $worst", worst >= 4.5)
        }
    }

    @Test
    fun writingOnPanesIsReadableOverTheWholeBackdrop() {
        val source = File("src/main/java/app/grapheneos/pdfviewer/ui/Glass.kt").readText()
        fun colors(line: String): List<Color> {
            assertTrue("the backdrop changed, change this test with it: $line", line in source)
            return Regex("0xFF([0-9A-F]{6})").findAll(line).map { Color(0xFF000000 or it.groupValues[1].toLong(16)) }.toList()
        }
        assertTrue("val blobAlpha = if (dark) 0.42f else 0.55f" in source)
        val centers = listOf(.25 to .15, .825 to .47, .45 to .89)
        for (dark in listOf(false, true)) {
            val base = colors(if (dark) "listOf(Color(0xFF0D1018), Color(0xFF151A27))" else "listOf(Color(0xFFF7F1E3), Color(0xFFEDEFF7))")
            val blobs = colors(
                if (dark) "listOf(Color(0xFF2C55A8), Color(0xFF6A3FA8), Color(0xFF9A6A2E))"
                else "listOf(Color(0xFFFFD6A5), Color(0xFFA9C8FF), Color(0xFFE2C9FF))"
            )
            val style = if (dark) DarkGlass else LightGlass
            val width = 412.0
            val height = 915.0
            for ((name, ink) in if (dark) onDark else onLight) {
                var worst = 99.0
                for (i in 0..20) for (j in 0..40) {
                    val x = width * i / 20
                    val y = height * j / 40
                    var c = DoubleArray(3) { mix(base[0].rgb()[it], base[1].rgb()[it], y / height) }
                    blobs.forEachIndexed { k, blob ->
                        val d = hypot(x - width * centers[k].first, y - height * centers[k].second) / (height * .55)
                        if (d < 1) c = over(blob.copy(alpha = ((if (dark) .42 else .55) * (1 - d)).toFloat()), c)
                    }
                    for (fill in listOf(null, style.fillTop, style.fillBottom)) {
                        worst = minOf(worst, contrast(ink.rgb(), if (fill == null) c else over(fill, c)))
                    }
                }
                assertTrue("$name on the ${if (dark) "dark" else "light"} backdrop and its panes: $worst", worst >= 4.5)
            }
        }
    }

    @Test
    fun glassAtRestAsksForNoMoreFrames() {
        val glass = GlassDrops(3f, light = true)
        val drop = glass.drop()
        glass.settle()
        assertFalse("glass that nothing has moved", glass.step(1 / 120f, calm = false))
        drop.press.t = 1f
        assertTrue("a pressed drop moves", glass.step(1 / 120f, calm = false))
        var frames = 1
        while (glass.step(1 / 120f, calm = false)) assertTrue("the drop never comes to rest", ++frames < 600)
        assertTrue("it rests where it was sent", drop.press.v == 1f)
        repeat(3) { assertFalse(glass.step(1 / 120f, calm = false)) }
    }

    private fun GlassDrops.settle() {
        repeat(600) { step(1 / 120f, calm = false) }
    }
}
