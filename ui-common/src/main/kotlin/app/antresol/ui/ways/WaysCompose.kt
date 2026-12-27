package app.antresol.ui.ways

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import app.antresol.core.model.AddonWay
import app.antresol.core.model.WayRun
import app.antresol.core.model.WayState
import app.antresol.core.ways.BestOffer
import app.antresol.core.ways.BestOfferState
import app.antresol.core.ways.OfferRow
import app.antresol.core.ways.WayOffer
import app.antresol.core.ways.addBelow
import app.antresol.core.ways.WayOutcome
import app.antresol.core.ways.WayPicker
import app.antresol.core.ways.WayPlayback
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WaysController
import app.antresol.ui.userMessage

// What the screens read of a [WaysController]. All of them accept null: a page without addons' ways
// draws nothing for them and costs nothing.

/** The ways the title offers. */
@Composable
fun WaysController?.offerState(): WayOffer = this?.offer?.collectAsState()?.value ?: WayOffer()

/** The state of the title's keep ways, by way key. */
@Composable
fun WaysController?.statesState(): Map<String, WayState> = this?.states?.collectAsState()?.value ?: emptyMap()

/** The offers of the title, as the page draws them. */
@Composable
fun BestOffer?.offersState(): BestOfferState = this?.state?.collectAsState()?.value ?: BestOfferState()

/** [rows] while a list of them is open: what is there stays where it is, newer ones are added below. */
@Composable
fun rememberHeldRows(rows: List<OfferRow>): List<OfferRow> {
    val held = remember { mutableListOf<OfferRow>() }
    val merged = held.addBelow(rows)
    held.clear()
    held.addAll(merged)
    return merged
}

/** The quick run that waits for the addon: which way, for which title or episode (see [WayRun.isFor]). */
@Composable
fun WaysController?.busyState(): WayRun? = this?.busy?.collectAsState()?.value

/** The [AddonWay.key] remembered for the title as the way «Play» runs, or null (the first way runs). */
@Composable
fun WaysController?.defaultKeyState(): String? = this?.defaultKey?.collectAsState()?.value

/** The open choice sheet. */
@Composable
fun WaysController?.pickerState(): WayPicker? = this?.picker?.collectAsState()?.value

/**
 * Keeps [target] attached to this controller while the page shows it, and hands what a run came to
 * to the page: [onPlay] opens a player, [onText] shows a sentence (the server's own words for a done
 * way, or why it failed).
 */
@Composable
fun WaysController?.Attach(
    target: WayTarget?,
    resources: Resources,
    onPlay: (WayPlayback) -> Unit,
    onText: (String) -> Unit,
) {
    val controller = this
    val play by rememberUpdatedState(onPlay)
    val text by rememberUpdatedState(onText)
    LaunchedEffect(controller, target) {
        if (controller != null && target != null) controller.attach(target)
    }
    LaunchedEffect(controller) {
        controller?.outcomes?.collect { outcome ->
            when (outcome) {
                is WayOutcome.Play -> play(outcome.playback)
                is WayOutcome.Done -> text(outcome.text)
                is WayOutcome.Failed -> text(outcome.error.userMessage(resources))
            }
        }
    }
}
