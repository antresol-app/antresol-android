package app.antresol.mobile.player

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.ApiException
import app.antresol.core.model.AcceptedOffer
import app.antresol.core.model.Offer
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferSender
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendResult
import app.antresol.core.model.SendTarget
import app.antresol.core.sendto.SendToApi
import app.antresol.mobile.R
import app.antresol.ui.sendto.SendToTvModel
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * «Продолжить на TV» in the phone player's top bar: the button beside the other tools, the picker of two TVs, the toast
 * of a send and of a refusal. Screenshots go to `mobile/build/screenshots/send-to-tv-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w780dp-h360dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SendToTvUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }
    private var pauses = 0

    private class FakeSendTo(val list: List<SendTarget>, val refusal: String? = null) : SendToApi {
        val sent = ArrayList<String>()
        override suspend fun pending(): Offer? = null
        override suspend fun accept(id: Long): AcceptedOffer = error("not here")
        override suspend fun decline(id: Long) = Unit
        override suspend fun targets() = list
        override suspend fun send(body: SendBody): SendResult {
            sent += body.deviceKey
            refusal?.let { throw ApiException(403, it) }
            return SendResult(id = 1, deviceName = list.first { it.deviceKey == body.deviceKey }.name)
        }
    }

    private fun tv(key: String, name: String, profile: String) = SendTarget(deviceKey = key, name = name, profile = OfferSender(id = 1, name = profile))

    private fun show(api: FakeSendTo): SendToTvModel {
        val model = SendToTvModel(
            api = api,
            payload = { key -> SendBody(deviceKey = key, item = OfferItem(7), positionMs = 754_000) },
            isOffline = { false },
            pause = { pauses++ },
        )
        runBlocking { model.load() }
        compose.setContent {
            AntresolTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF2A3440))) {
                    PlayerTopBar(
                        onExit = {},
                        title = { Text("Fixture Two", style = Antresol.typography.title) },
                    ) {
                        SendToTvButton(model, onTouch = {})
                        PlayerTopBarTool(app.antresol.mobile.ui.components.MobileIcons.Pip, "PiP") {}
                    }
                    SendToTvNotice(model)
                }
                SendToTvSheet(model)
            }
        }
        return model
    }

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    @Test
    fun manyTvsOpenThePickerAndTheChoiceIsSent() {
        val api = FakeSendTo(listOf(tv("k2", "Спальня", "Дети"), tv("k1", "Гостиная", "Семья")))
        show(api)
        shot("send-to-tv-button")
        compose.onNodeWithContentDescription(string(R.string.player_send_to_tv)).performClick()
        compose.onNodeWithText(string(R.string.player_send_to_title)).assertExists()
        compose.onNodeWithText("Спальня").assertExists()
        sheetShot("send-to-tv-picker")
        compose.onNodeWithText("Гостиная").performClick()
        compose.waitUntil(5_000) { api.sent.isNotEmpty() }
        assertEquals(listOf("k1"), api.sent)
        compose.onNodeWithText(string(R.string.player_sent_to, "Гостиная")).assertExists()
        assertEquals(1, pauses)
        shot("send-to-tv-sent")
    }

    @Test
    fun oneTvSendsAtOnce() {
        val api = FakeSendTo(listOf(tv("k1", "Гостиная", "Семья")))
        show(api)
        compose.onNodeWithContentDescription(string(R.string.player_send_to_tv)).performClick()
        compose.waitUntil(5_000) { api.sent.isNotEmpty() }
        compose.onNodeWithText(string(R.string.player_send_to_title)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.player_sent_to, "Гостиная")).assertExists()
        assertEquals(1, pauses)
    }

    @Test
    fun aRefusalKeepsPlayingAndSaysTheServersWords() {
        val refusal = "На «Проектор» нельзя: фильм 18+"
        val api = FakeSendTo(listOf(tv("k1", "Проектор", "Дети")), refusal = refusal)
        show(api)
        compose.onNodeWithContentDescription(string(R.string.player_send_to_tv)).performClick()
        compose.waitUntil(5_000) { api.sent.isNotEmpty() }
        compose.onNodeWithText(refusal).assertExists()
        assertEquals(0, pauses)
        shot("send-to-tv-refused")
    }

    @Test
    fun noTvNoButton() {
        show(FakeSendTo(emptyList()))
        compose.onNodeWithContentDescription(string(R.string.player_send_to_tv)).assertDoesNotExist()
    }

    /** The sheet draws in a window of its own: every window of the app, bottom to top, as the screen shows them. */
    private fun sheetShot(name: String) {
        compose.waitForIdle()
        val decor = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val global = Class.forName("android.view.WindowManagerGlobal")
        val wm = global.getMethod("getInstance").invoke(null)
        @Suppress("UNCHECKED_CAST")
        val names = global.getMethod("getViewRootNames").invoke(wm) as Array<String>
        val roots = names.mapNotNull { global.getMethod("getRootView", String::class.java).invoke(wm, it) as? android.view.View }
        compose.runOnUiThread {
            roots.forEach { root ->
                val at = IntArray(2).also(root::getLocationOnScreen)
                canvas.save()
                canvas.translate(at[0].toFloat(), at[1].toFloat())
                root.draw(canvas)
                canvas.restore()
            }
        }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
