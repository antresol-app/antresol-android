package app.antresol.mobile.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import app.antresol.core.reading.ReaderFont
import app.antresol.core.reading.ReaderMargin
import app.antresol.core.reading.ReaderPrefs
import app.antresol.core.reading.ReaderSpacing
import app.antresol.core.reading.ReaderTheme
import app.antresol.core.reading.SearchHit
import app.antresol.core.reading.TocEntry
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.EmptyView
import app.antresol.mobile.ui.components.GlassTextField
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.mobile.ui.components.SegmentedPills
import app.antresol.mobile.ui.components.focusClickable
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolSpacing
import app.antresol.ui.theme.ReaderPageColors
import java.text.NumberFormat

/** From this window width the page may set two columns, and there is something to choose. */
private const val TWO_COLUMNS_DP = 700

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderSheetFrame(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.bottomSheet,
        // A tall sheet (search, a long contents list) stops under the status bar.
        modifier = Modifier.statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = AntresolSpacing.l)) {
            Text(
                title,
                style = Antresol.typography.sectionTitle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = AntresolSpacing.xl, vertical = AntresolSpacing.s).semantics { heading() },
            )
            content()
        }
    }
}

/** The book's table of contents; the chapter being read is ticked. */
@Composable
internal fun ContentsSheet(toc: List<TocEntry>, chapter: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ReaderSheetFrame(stringResource(R.string.reader_contents), onDismiss) {
        val current = toc.indexOfFirst { chapter.isNotEmpty() && it.label == chapter }
        val untitled = stringResource(R.string.reader_untitled)
        LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))) {
            itemsIndexed(toc) { index, entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = index == current, role = Role.Button) { onPick(entry.href) }
                        .padding(start = AntresolSpacing.xl + AntresolSpacing.l * entry.depth, end = AntresolSpacing.xl)
                        .padding(vertical = AntresolSpacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.m),
                ) {
                    Text(entry.label.ifEmpty { untitled }, style = Antresol.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (index == current) Icon(MobileIcons.Check, contentDescription = null, tint = AntresolColors.Accent, modifier = Modifier.size(AntresolSpacing.xl))
                }
            }
        }
    }
}

@Composable
internal fun SearchSheet(
    query: String,
    hits: List<SearchHit>,
    searching: Boolean,
    onSearch: (String) -> Unit,
    onPick: (SearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    ReaderSheetFrame(stringResource(R.string.reader_search), onDismiss) {
        var text by rememberSaveable { mutableStateOf(query) }
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        Column(Modifier.fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(AntresolSpacing.s)) {
            GlassTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = stringResource(R.string.reader_search_hint),
                leadingIcon = AntresolIcons.Search,
                trailingIcon = MobileIcons.Close.takeIf { text.isNotEmpty() },
                trailingDescription = stringResource(R.string.search_clear),
                onTrailingClick = {
                    text = ""
                    onSearch("")
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // The results take the keyboard's half of the screen.
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    focus.clearFocus()
                    onSearch(text)
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = AntresolSpacing.xl).testTag("reader-search-field"),
            )
            LazyColumn {
                itemsIndexed(hits) { _, hit ->
                    val excerpt = buildAnnotatedString {
                        append(hit.before)
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = AntresolColors.Label)) { append(hit.match) }
                        append(hit.after)
                    }
                    Text(
                        excerpt,
                        style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusClickable(AntresolShapes.control) { onPick(hit) }
                            .padding(horizontal = AntresolSpacing.xl, vertical = AntresolSpacing.s),
                    )
                }
                if (searching) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(AntresolSpacing.l), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AntresolColors.LabelSecondary, strokeWidth = AntresolSpacing.xs / 2, modifier = Modifier.size(AntresolSpacing.xl))
                        }
                    }
                } else if (hits.isEmpty() && query.isNotEmpty()) {
                    item { EmptyView(stringResource(R.string.reader_search_nothing)) }
                }
            }
        }
    }
}

/** Text size, theme, font, margins and spacing. Applies at once. */
@Composable
internal fun AppearanceSheet(prefs: ReaderPrefs, dark: Boolean, onChange: (ReaderPrefs) -> Unit, onDismiss: () -> Unit) {
    ReaderSheetFrame(stringResource(R.string.reader_appearance), onDismiss) {
        val wide = LocalConfiguration.current.screenWidthDp >= TWO_COLUMNS_DP
        val percent = NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).format(prefs.fontScale)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AntresolSpacing.s)) {
            val size = stringResource(R.string.reader_text_size)
            Row(
                Modifier.padding(horizontal = AntresolSpacing.xl).fillMaxWidth().clip(AntresolShapes.pill).background(AntresolColors.FillTertiary)
                    .semantics {
                        contentDescription = size
                        stateDescription = percent
                    },
            ) {
                SizeButton(stringResource(R.string.reader_aa), stringResource(R.string.reader_text_smaller), large = false, enabled = prefs.canShrink, Modifier.weight(1f)) {
                    onChange(prefs.scaled(-1))
                }
                SizeButton(stringResource(R.string.reader_aa), stringResource(R.string.reader_text_larger), large = true, enabled = prefs.canGrow, Modifier.weight(1f)) {
                    onChange(prefs.scaled(1))
                }
            }
            ReaderTheme.choices.chunked(3).forEach { row ->
                Row(Modifier.padding(horizontal = AntresolSpacing.xl).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.s)) {
                    row.forEach { theme -> ThemeCard(theme, dark, selected = prefs.theme == theme, Modifier.weight(1f)) { onChange(prefs.copy(theme = theme)) } }
                }
            }
            Heading(stringResource(R.string.reader_font))
            val fonts = mapOf(ReaderFont.SYSTEM to stringResource(R.string.reader_font_system), ReaderFont.SERIF to stringResource(R.string.reader_font_serif))
            SegmentedPills(ReaderFont.entries, prefs.font, { fonts.getValue(it) }, { onChange(prefs.copy(font = it)) }, gutter = AntresolSpacing.xl)
            Heading(stringResource(R.string.reader_margins))
            val margins = mapOf(
                ReaderMargin.NARROW to stringResource(R.string.reader_margin_narrow),
                ReaderMargin.NORMAL to stringResource(R.string.reader_margin_normal),
                ReaderMargin.WIDE to stringResource(R.string.reader_margin_wide),
            )
            SegmentedPills(ReaderMargin.entries, prefs.margin, { margins.getValue(it) }, { onChange(prefs.copy(margin = it)) }, gutter = AntresolSpacing.xl)
            Heading(stringResource(R.string.reader_spacing))
            val spacings = mapOf(
                ReaderSpacing.TIGHT to stringResource(R.string.reader_spacing_tight),
                ReaderSpacing.NORMAL to stringResource(R.string.reader_spacing_normal),
                ReaderSpacing.LOOSE to stringResource(R.string.reader_spacing_loose),
            )
            SegmentedPills(ReaderSpacing.entries, prefs.lineSpacing, { spacings.getValue(it) }, { onChange(prefs.copy(lineSpacing = it)) }, gutter = AntresolSpacing.xl)
            if (wide) {
                Heading(stringResource(R.string.reader_columns))
                val columns = mapOf(false to stringResource(R.string.reader_columns_auto), true to stringResource(R.string.reader_columns_one))
                SegmentedPills(listOf(false, true), prefs.oneColumn, { columns.getValue(it) }, { onChange(prefs.copy(oneColumn = it)) }, gutter = AntresolSpacing.xl)
            }
            SwitchRow(stringResource(R.string.reader_bold), checked = prefs.bold || prefs.theme == ReaderTheme.BOLD, enabled = prefs.theme != ReaderTheme.BOLD) {
                onChange(prefs.copy(bold = it))
            }
            // Untouched, the page justifies wide columns and leaves a phone's narrow one ragged.
            SwitchRow(stringResource(R.string.reader_justify), checked = prefs.justify ?: wide, enabled = true) { onChange(prefs.copy(justify = it)) }
        }
    }
}

@Composable
private fun SizeButton(text: String, description: String, large: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val style = if (large) Antresol.typography.sectionTitle else Antresol.typography.caption
    Box(
        modifier
            .focusClickable(AntresolShapes.pill, enabled = enabled, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .heightIn(min = AntresolSpacing.xxxl + AntresolSpacing.l)
            .padding(AntresolSpacing.s),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = style.copy(color = if (enabled) AntresolColors.Label else AntresolColors.LabelTertiary))
    }
}

@Composable
private fun ThemeCard(theme: ReaderTheme, dark: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = ReaderPageColors.of(ReaderPrefs(theme = theme).rendered(dark).theme)
    val name = stringResource(
        when (theme) {
            ReaderTheme.ORIGINAL -> R.string.reader_theme_original
            ReaderTheme.QUIET -> R.string.reader_theme_quiet
            ReaderTheme.PAPER -> R.string.reader_theme_paper
            ReaderTheme.BOLD -> R.string.reader_theme_bold
            ReaderTheme.CALM -> R.string.reader_theme_calm
            ReaderTheme.FOCUS, ReaderTheme.NIGHT -> R.string.reader_theme_focus
        },
    )
    Column(
        modifier
            .clip(AntresolShapes.card)
            .background(colors.background)
            .border(AntresolSpacing.xs / 2, if (selected) AntresolColors.Accent else AntresolColors.Hairline, AntresolShapes.card)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .testTag("reader-theme-${theme.key}")
            .padding(vertical = AntresolSpacing.s, horizontal = AntresolSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val weight = if (theme == ReaderTheme.BOLD) FontWeight.Black else FontWeight.Medium
        Text(stringResource(R.string.reader_aa), style = Antresol.typography.sectionTitle.copy(color = colors.text, fontWeight = weight))
        Text(name, style = Antresol.typography.caption.copy(color = colors.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = Antresol.typography.caption, modifier = Modifier.padding(start = AntresolSpacing.xl, top = AntresolSpacing.s).semantics { heading() })
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = AntresolSpacing.xl, vertical = AntresolSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = Antresol.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.minimumInteractiveComponentSize(),
            colors = SwitchDefaults.colors(checkedTrackColor = AntresolColors.Green, checkedThumbColor = AntresolColors.OnMedia),
        )
    }
}
