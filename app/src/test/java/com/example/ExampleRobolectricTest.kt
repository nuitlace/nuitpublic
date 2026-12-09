package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.engine.PerceptualHashEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("LensClean", appName)
    }

    @Test
    fun `identical gradient bitmaps produce 100 percent similarity`() {
        val bmp1 = createGradientBitmap(leftToRight = true)
        val bmp2 = createGradientBitmap(leftToRight = true)

        val sig1 = PerceptualHashEngine.computeSignature(bmp1)
        val sig2 = PerceptualHashEngine.computeSignature(bmp2)
        val breakdown = PerceptualHashEngine.compareSignatures(sig1, sig2)

        assertEquals(0, breakdown.hammingDistance)
        assertEquals(100, breakdown.overallPercent)
    }

    @Test
    fun `opposite gradient bitmaps produce low similarity`() {
        val bmpLeft = createGradientBitmap(leftToRight = true)
        val bmpRight = createGradientBitmap(leftToRight = false)

        val sig1 = PerceptualHashEngine.computeSignature(bmpLeft)
        val sig2 = PerceptualHashEngine.computeSignature(bmpRight)
        val breakdown = PerceptualHashEngine.compareSignatures(sig1, sig2)

        assertTrue(breakdown.hammingDistance > 30)
        assertTrue(breakdown.overallPercent < 55)
    }

    private fun createGradientBitmap(leftToRight: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                val intensity = if (leftToRight) (x * 4).coerceAtMost(255) else ((63 - x) * 4).coerceAtMost(255)
                bmp.setPixel(x, y, Color.rgb(intensity, intensity, intensity))
            }
        }
        return bmp
    }
}
