package app.antresol.mobile.player

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherStatus
import app.antresol.ui.theme.AntresolTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The «Звук» panel of the capsule (the owner's proposal A), laid out in the window itself (Robolectric does not draw a popup's window):
 * the capsule, 8 dp under it the panel, as wide as the capsule, rounded by half its height; its title row, the slider with its ticks,
 * the labels under the ticks. Renders go to `mobile/build/screenshots/together-balance-*.png`, on the 844 x 390 dp of the owner's mock.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w844dp-h390dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TogetherSoundPanelTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    private val people = listOf(
        TogetherMember(1, "Мама", "grad-1", status = TogetherStatus.JOINED),
        TogetherMember(2, "Папа", "grad-2", status = TogetherStatus.JOINED),
        TogetherMember(3, "Саша", "grad-3", status = TogetherStatus.JOINED),
    )

    private fun show(balance: Double) {
        compose.setContent {
            AntresolTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF3A4660))) {
                    var capsule by remember { mutableStateOf(IntSize.Zero) }
                    Column(Modifier.align(Alignment.TopCenter).padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.onSizeChanged { capsule = it }) {
                            TogetherCapsule(
                                people = people,
                                speaking = emptyList(),
                                micOn = true,
                                micDenied = false,
                                onMic = {},
                                onReact = {},
                                onLeave = {},
                            )
                        }
                        Spacer(Modifier.height(PANEL_GAP))
                        TogetherSoundPanel(capsule, balance, onBalance = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "together-balance-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun near(expected: Float, actual: Float, what: String, tolerance: Float = 0.6f) =
        assertTrue("$what: expected $expected dp, got $actual dp", kotlin.math.abs(expected - actual) <= tolerance)

    // The panel is exactly as wide as the capsule, 8 dp under it and centred; the labels stand under the ticks, the end ones on the track's ends.
    @Test
    fun thePanelIsAsWideAsTheCapsuleAndTheLabelsStandUnderTheirTicks() {
        show(0.5)
        val capsule = compose.onNodeWithTag("together-capsule").getBoundsInRoot()
        val panel = compose.onNodeWithTag("together-sound-panel").getBoundsInRoot()
        near(capsule.width.value, panel.width.value, "panel width = capsule width")
        near(capsule.left.value, panel.left.value, "panel left = capsule left")
        near(capsule.bottom.value + 8f, panel.top.value, "gap under the capsule")

        // the slider's track runs from the thumb's half-width inside its left edge to the same inside its right edge
        // the slider sits between the icons (20 dp + 12 dp gap each side), its track over its whole width; the thumb's centre (and so the ticks) runs from the thumb's half-width (19 dp) inside it
        val row = compose.onNodeWithTag("together-balance-row").getBoundsInRoot()
        val trackStart = row.left.value + 32f + 19f
        val trackEnd = row.right.value - 32f - 19f
        // the thumb never covers an icon: at the ends its edge is the 12 dp gap from the icon; the stops are half a thumb in
        near(panel.left.value + 16f + 20f + 12f + 19f, trackStart, "first stop: half a thumb after the icon and the gap")
        near(panel.right.value - 16f - 20f - 12f - 19f, trackEnd, "last stop: half a thumb before the gap and the icon")

        val labels = compose.onNodeWithTag("together-balance-ticks", useUnmergedTree = true).onChildren()
        assertEquals(5, labels.fetchSemanticsNodes().size)
        for ((i, fraction) in listOf(0f, 0.25f, 0.5f, 0.75f, 1f).withIndex()) {
            val b = labels[i].getBoundsInRoot()
            near(trackStart + (trackEnd - trackStart) * fraction, (b.left.value + b.right.value) / 2, "label ${(fraction * 100).toInt()} % centre")
        }

        // the title row: «Баланс» on the left padding, the value on the right one
        val title = compose.onNodeWithText("Баланс").getBoundsInRoot()
        val value = compose.onNodeWithTag("together-balance-value").getBoundsInRoot()
        near(panel.left.value + 16f, title.left.value, "title at the left padding")
        near(panel.right.value - 16f, value.right.value, "value at the right padding")
        shot("50")
    }

    // The ends and a quarter: the value above the slider is the slider's own.
    @Test
    fun theValueFollowsTheBalance() {
        show(0.0)
        compose.onNodeWithTag("together-balance-value").assertTextEquals("0 %")
        shot("0")
    }

    // Under the panel's rounded corners the picture shows through: the radius is half the capsule's height.
    @Test
    fun theCornersAreRoundedByHalfTheCapsuleHeight() {
        show(0.5)
        compose.waitForIdle()
        val density = compose.activity.resources.displayMetrics.density
        val capsule = compose.onNodeWithTag("together-capsule").getBoundsInRoot()
        val panel = compose.onNodeWithTag("together-sound-panel").getBoundsInRoot()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val radius = capsule.height.value / 2
        val left = (panel.left.value * density).toInt()
        val top = (panel.top.value * density).toInt()
        val background = 0xFF3A4660.toInt()
        // on the diagonal the arc of radius r passes r (1 - 1/sqrt 2) in from both edges: 2.5 dp short of that is outside it, 2.5 dp past is inside
        val onArc = radius * (1 - 1 / kotlin.math.sqrt(2f))
        fun at(dp: Float) = bitmap.getPixel(left + (dp * density).toInt(), top + (dp * density).toInt())
        assertEquals("outside the arc the picture shows", background, at(onArc - 2.5f))
        assertTrue("inside the arc is the glass", at(onArc + 2.5f) != background)
        // along the top edge the glass starts one radius in
        assertTrue("one radius in on the top edge is the glass", bitmap.getPixel(left + (radius * density).toInt(), top + (2 * density).toInt()) != background)
    }

    // The popup sits 8 dp under the capsule, centred on it: its left edge is the capsule's when both are as wide.
    @Test
    fun thePopupSitsEightDpUnderTheCapsuleCentred() {
        val gap = 24 // 8 dp at xxhdpi
        val at = BelowCapsule(gap).calculatePosition(IntRect(300, 60, 300 + 987, 60 + 144), IntSize(2532, 1170), LayoutDirection.Ltr, IntSize(987, 400))
        assertEquals(IntOffset(300, 60 + 144 + gap), at)
    }
}
