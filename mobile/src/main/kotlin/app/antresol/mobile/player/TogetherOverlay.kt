package app.antresol.mobile.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherProtocol
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.ui.components.ProfileAvatar
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.together.FloatingReaction
import app.antresol.ui.together.TogetherCaption
import app.antresol.ui.together.TogetherView
import app.antresol.ui.together.TogetherWaiting

/**
 * What the session says over the picture besides the capsule: the wait («Ждём Папу…», «Начать без них» after 20 s), what
 * somebody else did («Папа ставит паузу»), «Лучше в наушниках» once, who is speaking while the controls (and the capsule with
 * them) are hidden, and the reactions that stand in a column at the left edge for two seconds, fading (as on the web).
 *
 * The notes sit at the top; while the controls are shown they sit under the capsule ([reacting]: and its row of reactions), so
 * they never lie on it.
 */
@Composable
internal fun TogetherOverlay(
    view: TogetherView,
    controlsVisible: Boolean,
    onStartWithout: () -> Unit,
    modifier: Modifier = Modifier,
    /** The capsule's reactions are open (a row under the capsule). */
    reacting: Boolean = false,
) {
    // under the capsule: where it starts, its height, «Нет связи» under it, the reactions' row, and a gap
    val notesTop = if (!controlsVisible) {
        TOP_NOTES
    } else {
        CAPSULE_TOP + CAPSULE_HEIGHT + (if (view.offline) OFFLINE_NOTE else 0.dp) + (if (reacting) REACTIONS_ROW else 0.dp) + 8.dp
    }
    Box(modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).testTag("together-overlay")) {
        view.waiting?.let { WaitingCard(it, view.members, onStartWithout, Modifier.align(Alignment.Center)) }
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = notesTop).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            view.caption?.let { caption -> key(caption.key) { Note(captionText(caption), Modifier.testTag("together-caption")) } }
            // what the server said of a refusal (the next episode that somebody of the session may not watch)
            view.notice?.let { notice -> key(notice.key) { Note(notice.text, Modifier.testTag("together-notice")) } }
            if (view.headphonesHint) Note(stringResource(R.string.together_headphones_hint), Modifier.testTag("together-headphones"))
            val speaker = view.members.firstOrNull { it.id in view.speaking }
            if (!controlsVisible && speaker != null) {
                Note(stringResource(R.string.together_speaking, speaker.name), Modifier.testTag("together-speaker"), who = speaker)
            }
        }
        FloatingReactions(view.reactions, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = REACTIONS_BOTTOM))
    }
}

/** Where the capsule starts under the player's top bar (`VideoPlayerScreen` places it) and how high it is. */
internal val CAPSULE_TOP = 68.dp
private val CAPSULE_HEIGHT = 48.dp
private val OFFLINE_NOTE = 22.dp
private val REACTIONS_ROW = 54.dp
private val TOP_NOTES = 72.dp

/** The column of reactions stands above the bar of controls (the scrubber, the times and the tools: about 100 dp). */
private val REACTIONS_BOTTOM = 116.dp

@Composable
private fun captionText(caption: TogetherCaption): String = stringResource(
    when (caption.kind) {
        TogetherCaption.Kind.Pause -> R.string.together_caption_pause
        TogetherCaption.Kind.Play -> R.string.together_caption_play
        TogetherCaption.Kind.Seek -> R.string.together_caption_seek
        TogetherCaption.Kind.Next -> R.string.together_caption_next
    },
    caption.name,
)

/** A short glass pill: «Папа ставит паузу», «Саша говорит». */
@Composable
private fun Note(text: String, modifier: Modifier = Modifier, who: TogetherMember? = null) {
    val urls = LocalMediaUrls.current
    Row(
        modifier = modifier
            .background(AntresolColors.Glass.copy(alpha = 0.8f), AntresolShapes.pill)
            .padding(start = if (who != null) 6.dp else 18.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (who != null) ProfileAvatar(who.name, who.avatar, size = 26.dp, photoUrl = urls?.image(who.photo.ifEmpty { null }))
        Text(text, style = Antresol.typography.body)
    }
}

/** «Ждём Папу…» over the picture: the film waits for those who have not come or who buffer. */
@Composable
private fun WaitingCard(waiting: TogetherWaiting, members: List<TogetherMember>, onStartWithout: () -> Unit, modifier: Modifier = Modifier) {
    val urls = LocalMediaUrls.current
    Column(
        modifier = modifier
            .background(AntresolColors.Glass, AntresolShapes.card)
            .padding(horizontal = 24.dp, vertical = 16.dp)
            .testTag("together-wait")
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.together_wait, waiting.names.joinToString(", ")),
            style = Antresol.typography.sectionTitle,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((i, name) in waiting.names.withIndex()) {
                val m = members.firstOrNull { it.id == waiting.ids.getOrNull(i) }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ProfileAvatar(name, m?.avatar, size = 44.dp, photoUrl = urls?.image(m?.photo?.ifEmpty { null }))
                    Text(name, style = Antresol.typography.caption)
                }
            }
        }
        if (waiting.canStartWithout) {
            GlassPillButton(
                text = stringResource(R.string.together_start_without),
                onClick = onStartWithout,
                modifier = Modifier.testTag("together-start-without"),
            )
        }
    }
}

/** How many reactions stand at once; the older ones have faded already. */
private const val REACTIONS_SHOWN = 4

/**
 * The reactions at the left edge, as on the web: a column, the newest at the bottom and the older ones fainter above it, each
 * on a line of its own (none lies on another). Each comes in, stands and fades for [TogetherProtocol.REACTION_MS]; nothing in
 * them is touched.
 */
@Composable
private fun FloatingReactions(reactions: List<FloatingReaction>, modifier: Modifier = Modifier) {
    Column(modifier.testTag("together-reactions"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val shown = reactions.takeLast(REACTIONS_SHOWN)
        for ((i, r) in shown.withIndex()) {
            key(r.key) { FloatingReactionView(r, rank = shown.lastIndex - i) }
        }
    }
}

/** [rank] 0 is the newest. */
@Composable
private fun FloatingReactionView(reaction: FloatingReaction, rank: Int) {
    val life = remember { Animatable(0f) }
    LaunchedEffect(Unit) { life.animateTo(1f, tween(TogetherProtocol.REACTION_MS.toInt(), easing = LinearEasing)) }
    val tier = when (rank) {
        0 -> 1f
        1 -> 0.7f
        else -> 0.35f
    }
    Text(
        reaction.emoji,
        style = Antresol.typography.pageTitle,
        modifier = Modifier
            .testTag("together-reaction")
            .graphicsLayer {
                // in over the first tenth, standing to four fifths, out by the end (the web's own keyframes)
                val l = life.value
                val a = when {
                    l < 0.1f -> l / 0.1f
                    l < 0.8f -> 1f
                    else -> (1f - l) / 0.2f
                }
                alpha = a * tier
                val scale = when {
                    l < 0.1f -> 0.8f + 0.2f * (l / 0.1f)
                    l < 0.8f -> 1f
                    else -> 1f - 0.1f * ((l - 0.8f) / 0.2f)
                }
                scaleX = scale
                scaleY = scale
            },
    )
}
