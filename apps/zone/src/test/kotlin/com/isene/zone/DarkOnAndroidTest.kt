package com.isene.zone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dark mode has its own colours: a dark page with the bright drill colours.
 *  Writes build/home-dark.png and build/x5-dark.png to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h700dp-night-xxhdpi")
class DarkOnAndroidTest {
    @Test fun the_page_is_dark_with_bright_drills() {
        val act = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val home = snap(act, "home-dark")
        val corner = home.getPixel(home.width - 4, home.height - 4)
        assertTrue("the page is dark: ${Integer.toHexString(corner)}", (corner and 0xFF) < 0x30)
        val x0 = DRILLS[0].dark.toInt()
        assertTrue("X0 has its bright colour", (0 until home.height step 4).any { y -> home.getPixel(home.width / 2, y) == x0 })
        act.coach.screen = Screen.Open(DRILLS[5])
        shadowOf(Looper.getMainLooper()).idle()
        snap(act, "x5-dark")
    }

    private fun snap(act: MainActivity, name: String): Bitmap {
        val root = act.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        File("build/$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bmp
    }
}
