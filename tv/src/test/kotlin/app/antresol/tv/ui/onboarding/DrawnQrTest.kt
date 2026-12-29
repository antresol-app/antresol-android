package app.antresol.tv.ui.onboarding

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.pairing.QrCodes
import app.antresol.tv.AntresolTvTheme
import app.antresol.ui.components.QrCodeImage
import app.antresol.ui.theme.AntresolColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Base64
import java.util.Random

/** [readDrawnQr] reads any setup code of the TV from a screenshot, so a test that shows a random one does not fail by chance. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class DrawnQrTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Setup links whose codes, drawn as the TV draws them, [QrCodes.decode] does not read. */
    private val hard = listOf(
        "http://127.0.0.1:47531/setup?n=PzlfyYjUdOUb7Xa2G3vVSg&v=1",
        "http://127.0.0.1:37833/setup?n=eqmYWbjfLd_n4ttFpaY_DQ&v=1",
        "http://127.0.0.1:40468/setup?n=DaVZ8eJ4rl_jxsyvkBAr9w&v=1",
        "http://127.0.0.1:45751/setup?n=Gdd322YB0f6xQm9I_C32Ww&v=1",
    )

    @Test
    fun everyDrawnCodeIsRead() {
        var text by mutableStateOf("")
        compose.setContent {
            AntresolTvTheme {
                Box(Modifier.fillMaxSize().background(AntresolColors.Background)) {
                    if (text.isNotEmpty()) QrCodeImage(text, TvQrSize, "", Modifier.align(Alignment.Center).testTag("qr"))
                }
            }
        }
        val random = Random(1)
        val others = List(100) {
            val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also(random::nextBytes))
            "http://127.0.0.1:${32_768 + random.nextInt(28_000)}/setup?n=$nonce&v=1"
        }
        for (link in hard + others) {
            text = link
            compose.waitForIdle()
            val view = compose.activity.window.decorView
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            compose.runOnUiThread { view.draw(Canvas(bitmap)) }
            assertEquals(link, readDrawnQr(bitmap, compose.onNodeWithTag("qr").fetchSemanticsNode().boundsInRoot))
        }
    }
}
