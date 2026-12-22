package app.antresol.mobile

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.annotation.Config

/** A test that ends before its state writes are delivered does not stop the UI tests after it (see restartComposeDelivery). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ComposeDeliveryTest {
    /** Outside the Compose rule: a write made here is the last thing before Robolectric empties the looper. */
    @get:Rule(order = 0)
    val lateWrite = object : ExternalResource() {
        override fun after() {
            text = "never delivered"
        }
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var text by mutableStateOf("before")

    @Test
    fun a_aStateWriteIsLeftUndelivered() = theScreenFollowsTheState()

    @Test
    fun b_theNextTestStillSeesItsOwn() = theScreenFollowsTheState()

    private fun theScreenFollowsTheState() {
        compose.setContent { BasicText(text) }
        compose.waitForIdle()
        text = "after"
        compose.onNodeWithText("after").assertExists()
    }
}
