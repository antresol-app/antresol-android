package app.antresol.tv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.opticalOffset
import app.antresol.ui.playback.MenuOption
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes

/** Frames an [OptionsPanel] keeps asking for focus until it has it. */
private const val PANEL_FOCUS_FRAMES = 10

/** Between a side panel's rows and its edge away from the screen's. */
private val PANEL_PADDING = 20.dp

/** The narrowest a [MenuOption.column] is. */
private val PANEL_COLUMN = 54.dp

/** True while a closing panel hands the focus back to the page; an [OptionsPanel] keeps it inside otherwise. */
val LocalPanelLetsGo = compositionLocalOf<() -> Boolean> { { false } }

/**
 * An opaque panel on the right, over a dimmed page, with a list of choices; picking one applies it
 * and closes the panel. Focus starts on [focusIndex] (default: the selected choice) and stays in the
 * panel until Back, which closes it without choosing ([onDismiss]); the caller puts focus back on
 * the control that opened it.
 *
 * The panel takes the remote's Back key itself, before anything else sees it. Compose turns an
 * unused Back key into a focus "exit" and counts a cancelled one (this panel's `exit = Cancel`) or
 * a move to a focusable parent (the player's root) as used, so the key never reached the
 * activity and the screen's `BackHandler` never ran: in the player only a choice closed the menu.
 * The [BackHandler] here covers a back that does not come as a key (composed after the screen's,
 * it goes first).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OptionsPanel(
    title: String,
    options: List<MenuOption>,
    onDismiss: () -> Unit,
    note: String? = null,
    width: Dp = 340.dp,
    focusIndex: Int = options.indexOfFirst { it.selected }.coerceAtLeast(0),
    noteLines: Int = 3,
    fromStart: Boolean = false,
    /** A pick closes the panel (the default); a list that leads on to another keeps it open. */
    closeOnSelect: Boolean = true,
    /** What starts the focus again: the title, or another one for a panel that shows one list after another. */
    focusKey: Any = title,
    /** Between the rows and the panel's edge away from the screen's. */
    edgePadding: Dp = PANEL_PADDING,
) {
    // The column before the labels is one width for every row: its longest word's.
    val measurer = rememberTextMeasurer()
    val columnStyle = Antresol.typography.bodyEmphasis
    val widest = options.mapNotNull { it.column }.maxOfOrNull { measurer.measure(it, columnStyle, maxLines = 1).size.width }
    val columnWidth = widest?.let { with(LocalDensity.current) { it.toDp() }.coerceAtLeast(PANEL_COLUMN) }
    val focus = remember(focusKey) { FocusRequester() }
    val panelFocus = remember(focusKey) { FocusRequester() }
    // Scrolled so the row to focus is composed (a lazy row below the fold cannot take focus).
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 2).coerceAtLeast(0))
    // Whether focus is inside the panel: a request on a row that is not laid out yet is ignored
    // without an error, so the request is repeated until focus has really arrived.
    var inPanel by remember(focusKey) { mutableStateOf(false) }
    LaunchedEffect(focusKey) {
        repeat(PANEL_FOCUS_FRAMES) {
            if (inPanel) return@LaunchedEffect
            // Never leave focus behind the scrim: fall back to the panel's first row.
            if (!focus.tryRequestFocus(frames = 1)) panelFocus.tryRequestFocus(frames = 1)
        }
    }
    BackHandler(onBack = onDismiss)
    val letsGo = LocalPanelLetsGo.current
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                // On release, like the system Back; the press is swallowed so nothing else reacts.
                if (event.type == KeyEventType.KeyUp) onDismiss()
                true
            }
            .background(AntresolColors.Scrim.copy(alpha = 0.5f)),
        // On the right, where the settings and the player open their choices; [fromStart] on the left
        // (a list to pick from next to the channel list it filters).
        contentAlignment = if (fromStart) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                // The side at the screen's edge keeps the overscan margin clear.
                .width(width + (ScreenPaddingH - PANEL_PADDING))
                .background(AntresolColors.BackgroundElevated)
                .padding(
                    start = if (fromStart) ScreenPaddingH else edgePadding,
                    end = if (fromStart) edgePadding else ScreenPaddingH,
                    top = 36.dp,
                    bottom = 36.dp,
                )
                .testTag("options-panel")
                .focusRequester(panelFocus)
                .onFocusChanged { inPanel = it.hasFocus }
                .focusProperties { exit = { if (letsGo()) FocusRequester.Default else FocusRequester.Cancel } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = Antresol.typography.sectionTitle, modifier = Modifier.padding(horizontal = 12.dp))
            if (note != null) {
                Text(note, style = Antresol.typography.caption, modifier = Modifier.padding(horizontal = 12.dp), maxLines = noteLines, overflow = TextOverflow.Ellipsis)
            }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(options, key = { index, option -> option.key ?: index }) { index, option ->
                    // A thin line between groups of choices (not focusable either).
                    if (option.divider && index > 0) {
                        Box(
                            Modifier
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(AntresolColors.Hairline),
                        )
                    }
                    // A heading is not focusable: Up and Down walk the choices.
                    option.section?.let { section ->
                        Text(
                            section.uppercase(),
                            style = Antresol.typography.eyebrow,
                            modifier = Modifier.padding(start = 12.dp, top = if (index == 0) 0.dp else 14.dp, bottom = 4.dp),
                        )
                    }
                    MenuRow(
                        option = option,
                        columnWidth = columnWidth,
                        onLongClick = option.onLongSelect?.let { longSelect ->
                            {
                                // The held OK goes on after the panel is gone: its release must not click what opens next.
                                HeldKeyGuard.arm { false }
                                longSelect()
                                if (closeOnSelect) onDismiss()
                            }
                        },
                        onClick = {
                            option.onSelect()
                            if (closeOnSelect) onDismiss()
                        },
                        modifier = if (index == focusIndex) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuRow(
    option: MenuOption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    columnWidth: Dp? = null,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        // The tick has no words: the choice in force is said as selected.
        modifier = modifier.fillMaxWidth().then(if (option.selected) Modifier.semantics { selected = true } else Modifier),
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.control),
        colors = listRowColors(),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.PANEL_FOCUS_SCALE),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val leading = option.leading
            if (leading != null) {
                leading(LocalContentColor.current)
            } else {
                Box(Modifier.size(20.dp)) {
                    if (option.selected) Icon(AntresolIcons.Check, contentDescription = null, tint = LocalContentColor.current)
                }
            }
            option.column?.let { word ->
                Text(
                    word,
                    style = Antresol.typography.bodyEmphasis,
                    color = LocalContentColor.current,
                    maxLines = 1,
                    modifier = Modifier.width(columnWidth ?: PANEL_COLUMN),
                )
            }
            // Beside columns a row's chevron, like a trail, is at the far end.
            Column(Modifier.weight(1f, fill = option.trail != null || (option.more && columnWidth != null))) {
                Text(
                    option.label,
                    style = Antresol.typography.bodyEmphasis,
                    color = LocalContentColor.current,
                    maxLines = if (option.detail != null) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                option.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                    Text(detail, style = Antresol.typography.body, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                // What choosing the row does («Смотреть с 17:00»), in the row's own colour.
                option.action?.let { action ->
                    Text(action, style = Antresol.typography.caption.copy(fontWeight = FontWeight.SemiBold), color = LocalContentColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            option.badge?.let { badge ->
                Text(
                    badge,
                    style = Antresol.typography.badge,
                    color = LocalContentColor.current,
                    maxLines = 1,
                    modifier = Modifier
                        .border(1.dp, LocalContentColor.current.copy(alpha = 0.5f), AntresolShapes.badge)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            option.trail?.let { end ->
                Text(end, style = Antresol.typography.body, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
            }
            if (option.more) {
                Icon(AntresolIcons.ChevronRight, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/**
 * Colours of a pill that is one choice of several (the top tabs, sort, filter and season pills). White means focus
 * and nothing else: only the focused pill is white with black text. The [selected] one is a grey fill with white text
 * wherever focus is (in its own row, in the top navigation, in the content), so a white tab over a white sort pill can
 * never leave the user guessing which of them has focus.
 */
@Composable
fun choicePillColors(selected: Boolean) = ClickableSurfaceDefaults.colors(
    containerColor = if (selected) AntresolColors.FillPrimary else Color.Transparent,
    contentColor = if (selected) AntresolColors.Label else AntresolColors.LabelSecondary,
    focusedContainerColor = AntresolColors.Label,
    focusedContentColor = AntresolColors.LabelInverse,
    pressedContainerColor = AntresolColors.LabelSecondary,
    pressedContentColor = AntresolColors.LabelInverse,
)

/** Colours of focusable list rows: transparent at rest, white with black text when focused. */
@Composable
fun listRowColors() = ClickableSurfaceDefaults.colors(
    containerColor = Color.Transparent,
    contentColor = AntresolColors.Label,
    focusedContainerColor = AntresolColors.Label,
    focusedContentColor = AntresolColors.LabelInverse,
    pressedContainerColor = AntresolColors.LabelSecondary,
    pressedContentColor = AntresolColors.LabelInverse,
)

/**
 * A round transport button. [primary] is the big Play/Pause, of a lighter fill at rest (white is focus alone); [active] marks a toggled
 * mode (shuffle, repeat) with a white dot underneath.
 */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    primary: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            // The dot under a mode that is on has no words.
            modifier = modifier.size(size).then(if (active) Modifier.semantics { selected = true } else Modifier),
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (primary) AntresolColors.FillPrimary else AntresolColors.Glass,
                contentColor = AntresolColors.Label,
                focusedContainerColor = AntresolColors.Label,
                focusedContentColor = AntresolColors.LabelInverse,
                pressedContainerColor = AntresolColors.LabelSecondary,
                pressedContentColor = AntresolColors.LabelInverse,
                disabledContainerColor = AntresolColors.FillTertiary,
                disabledContentColor = AntresolColors.LabelTertiary,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.FOCUS_SCALE),
            glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(AntresolColors.FocusGlow.copy(alpha = 0.35f), 12.dp)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = LocalContentColor.current,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(size * 0.44f)
                    .opticalOffset(icon),
            )
        }
        Box(
            Modifier
                .size(4.dp)
                .background(if (active) AntresolColors.Label else Color.Transparent, CircleShape),
        )
    }
}

/**
 * A text link in the page header (the web app's blue "All Albums" links): accent text at rest,
 * a white pill with black text when focused.
 */
@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AntresolColors.Accent,
            focusedContainerColor = AntresolColors.Label,
            focusedContentColor = AntresolColors.LabelInverse,
            pressedContainerColor = AntresolColors.LabelSecondary,
            pressedContentColor = AntresolColors.LabelInverse,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.SMALL_FOCUS_SCALE),
    ) {
        Text(
            text = text,
            style = Antresol.typography.bodyEmphasis,
            color = LocalContentColor.current,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 14.dp),
        )
    }
}

/**
 * An [OptionsPanel]-like panel with a [TvTextField] (focused first: OK opens the keyboard) and one
 * button, for a name to type (a new «Отдельная история»). The keyboard's action key or the button
 * call [onSubmit] with the text; Back closes the panel ([onDismiss]). The field sits at the top of
 * the panel, so a TV keyboard over the middle and bottom of the screen leaves it visible.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TextFieldPanel(
    title: String,
    placeholder: String,
    submitLabel: String,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
    initial: String = "",
    width: Dp = 420.dp,
) {
    var text by remember(title) { mutableStateOf(initial) }
    val field = remember(title) { FocusRequester() }
    var inPanel by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) {
        repeat(PANEL_FOCUS_FRAMES) {
            if (inPanel) return@LaunchedEffect
            field.tryRequestFocus(frames = 1)
        }
    }
    val submit = { if (text.isNotBlank()) onSubmit(text.trim()) }
    BackHandler(onBack = onDismiss)
    val letsGo = LocalPanelLetsGo.current
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Back) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyUp) onDismiss()
                true
            }
            .background(AntresolColors.Scrim.copy(alpha = 0.5f)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                // The side at the screen's edge keeps the overscan margin clear.
                .width(width + (ScreenPaddingH - PANEL_PADDING))
                .background(AntresolColors.BackgroundElevated)
                .padding(start = PANEL_PADDING, end = ScreenPaddingH, top = 36.dp, bottom = 36.dp)
                .testTag("options-panel")
                .onFocusChanged { inPanel = it.hasFocus }
                .focusProperties { exit = { if (letsGo()) FocusRequester.Default else FocusRequester.Cancel } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, style = Antresol.typography.sectionTitle, modifier = Modifier.padding(horizontal = 12.dp))
            if (note != null) {
                Text(note, style = Antresol.typography.caption, modifier = Modifier.padding(horizontal = 12.dp), maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            TvTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = placeholder,
                onSubmit = submit,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(field),
            )
            PillButton(text = submitLabel, onClick = submit, style = PillStyle.Primary, enabled = text.isNotBlank())
        }
    }
}
