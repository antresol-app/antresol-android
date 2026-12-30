package app.antresol.mobile.ui.settings

import app.antresol.mobile.ui.LocalMediaUrls
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.MediaUrls
import app.antresol.core.model.DeviceSession
import app.antresol.core.model.Health
import app.antresol.core.model.Me
import app.antresol.core.model.Quality
import app.antresol.core.playback.DataSaver
import app.antresol.core.session.StoredSession
import app.antresol.mobile.BuildConfig
import app.antresol.mobile.R
import app.antresol.ui.playback.DolbyVision
import app.antresol.ui.playback.qualityLabel
import app.antresol.ui.language.UiLanguageModel
import app.antresol.ui.channels.ChannelPrefsModel
import app.antresol.ui.language.UiLanguages
import app.antresol.mobile.settings.AppSettings
import app.antresol.ui.LoadState
import app.antresol.ui.cache.CacheModel
import app.antresol.ui.cache.cacheSizeText
import app.antresol.ui.LoadViewModel
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.components.BackBar
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.mobile.ui.components.SegmentedPills
import app.antresol.mobile.ui.components.focusClickable
import app.antresol.mobile.ui.detail.NoticeSnackbar
import app.antresol.ui.R as UiR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the settings page loads from the server: its version and this profile's signed-in devices. */
data class ServerInfo(val health: Health?, val devices: List<DeviceSession>)

class SettingsViewModel(private val client: AntresolClient) : LoadViewModel<ServerInfo>(fetch = { fetchInfo(client) }) {
    /** A string resource to show once (a revoke failed); the screen calls [consumeNotice]. */
    var notice: Int? by mutableStateOf(null)
        private set

    fun consumeNotice() {
        notice = null
    }

    /** Signs another device out of this profile, then refreshes the list. */
    fun revoke(device: DeviceSession) {
        viewModelScope.launch {
            try {
                client.revokeDevice(device.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = UiR.string.settings_revoke_failed
            }
            refresh(force = true)
        }
    }

    private companion object {
        /** The server's health (optional) and the devices: two independent requests, asked for together. */
        suspend fun fetchInfo(client: AntresolClient): ServerInfo = coroutineScope {
            val health = async {
                try {
                    client.health()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            val devices = client.devices().items.sortedByDescending { it.current }
            ServerInfo(health.await(), devices)
        }
    }
}

/** The content width of the settings: a group of rows is never wider. */
internal val ContentWidth = 720.dp

/**
 * Settings: the profile (switch, sign out), the server (address, version, change), playback
 * preferences (video quality, autoplay), the app language, this profile's devices and the version.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    settings: AppSettings,
    session: StoredSession,
    user: Me?,
    onBack: () -> Unit,
    onSwitchProfile: () -> Unit,
    onSignOut: () -> Unit,
    onChangeServer: () -> Unit,
    onPairTv: () -> Unit,
    language: UiLanguageModel,
    channelPrefs: ChannelPrefsModel? = null,
    /** «Кэш» and «Очистить кэш»; null: no such rows. */
    cache: CacheModel? = null,
    onLicenses: () -> Unit = {},
) {
    LaunchedEffect(language) { language.refresh() }
    LaunchedEffect(channelPrefs) { channelPrefs?.refresh() }
    LaunchedEffect(cache) { cache?.refresh() }
    var qualitySheet by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf<DeviceSession?>(null) }
    var clearingCache by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // null: no row (this device or its screen has no Dolby Vision)
    var dolbyVision by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        if (withContext(Dispatchers.Default) { DolbyVision.available(context) }) dolbyVision = DolbyVision.enabled(context)
    }
    val snackbar = remember { SnackbarHostState() }
    NoticeSnackbar(viewModel.notice, snackbar, viewModel::consumeNotice)
    val bottom = LocalBottomBarPadding.current
    // A tablet's page is one column in the middle of the window (the margins scroll it too); a phone's fills it.
    val tablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    BoxWithConstraints(Modifier.fillMaxSize().background(AntresolColors.Background)) {
        val side = if (tablet) ((maxWidth - ContentWidth - PageGutter * 2) / 2).coerceAtLeast(0.dp) else 0.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("settings"),
            contentPadding = PaddingValues(start = side, end = side, bottom = bottom.calculateBottomPadding() + 24.dp),
        ) {
            item("top") {
                BackBar(onBack)
                Text(
                    stringResource(UiR.string.nav_settings),
                    style = Antresol.typography.pageTitle,
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 8.dp),
                )
            }
            item("profile") {
                Row(
                    modifier = Modifier.padding(horizontal = PageGutter, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val name = user?.name ?: session.userName
                    ProfileAvatar(name = name, avatar = user?.avatar ?: session.avatar, size = 56.dp, photoUrl = LocalMediaUrls.current?.image(user?.photo ?: session.photo))
                    Column(Modifier.weight(1f)) {
                        Text(name, style = Antresol.typography.sectionTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val role = when {
                            user?.isAdmin == true -> stringResource(UiR.string.account_admin)
                            user?.isKid == true -> stringResource(R.string.account_kid)
                            else -> stringResource(R.string.account_profile)
                        }
                        Text(role, style = Antresol.typography.caption)
                    }
                }
            }
            group {
                ActionRow(AntresolIcons.SwitchProfile, stringResource(UiR.string.profile_switch), onSwitchProfile, "settings-switch")
                Divider()
                ActionRow(AntresolIcons.SignOut, stringResource(UiR.string.profile_sign_out), onSignOut, "settings-sign-out", AntresolColors.Red)
            }

            header(R.string.settings_server)
            group {
                val info = (viewModel.state as? LoadState.Ready)?.value
                val host = MediaUrls.hostPort(session.serverUrl)
                ValueRow(stringResource(R.string.settings_server_address), host)
                Divider()
                ValueRow(stringResource(R.string.settings_server_version), info?.health?.version?.ifBlank { null } ?: "—", tag = "settings-server-version")
                Divider()
                ActionRow(AntresolIcons.QrCode, stringResource(R.string.pair_settings_row), onPairTv, "settings-pair-tv")
                Divider()
                ActionRow(AntresolIcons.Server, stringResource(UiR.string.server_change), onChangeServer, "settings-change-server")
            }

            header(UiR.string.settings_playback)
            group {
                // «Экономия трафика» on: what plays is 480p, the saved quality comes back when it is off
                val shownQuality = if (settings.dataSaver) {
                    stringResource(UiR.string.settings_quality_data_saver, qualityLabel(DataSaver.QUALITY))
                } else {
                    qualityLabel(settings.videoQuality)
                }
                ValueRow(stringResource(R.string.settings_video_quality), shownQuality, onClick = { qualitySheet = true }, tag = "settings-quality")
                Divider()
                SwitchRow(
                    stringResource(UiR.string.settings_data_saver),
                    settings.dataSaver,
                    settings::updateDataSaver,
                    "settings-data-saver",
                )
                Divider()
                SwitchRow(stringResource(R.string.settings_autoplay), settings.autoplayNext, settings::updateAutoplayNext, "settings-autoplay")
                // This device's, where its decoder and screen take Dolby Vision.
                dolbyVision?.let { on ->
                    Divider()
                    SwitchRow(
                        stringResource(UiR.string.settings_dolby_vision),
                        on,
                        {
                            DolbyVision.setEnabled(context, it)
                            dolbyVision = it
                        },
                        "settings-dolby-vision",
                    )
                }
                // The profile's, on the server (absent on an older server that has no such choice).
                channelPrefs?.favoritesFirst?.let { on ->
                    Divider()
                    SwitchRow(
                        stringResource(UiR.string.settings_favorites_first),
                        on,
                        channelPrefs::setFavoritesFirst,
                        "settings-favorites-first",
                    )
                }
            }

            header(UiR.string.ui_language)
            item("language") {
                // The profile's interface language, on the server: it follows the profile to every device.
                SegmentedPills(
                    options = UiLanguages.CHOICES,
                    selected = language.choice ?: UiLanguages.PROFILE,
                    label = { languageLabel(it) },
                    onSelect = language::choose,
                    modifier = Modifier.padding(vertical = 4.dp).testTag("settings-language"),
                )
            }

            header(UiR.string.settings_devices)
            when (val state = viewModel.state) {
                LoadState.Loading -> item("devices-loading") { Text(stringResource(UiR.string.state_loading), style = Antresol.typography.caption, modifier = Modifier.padding(horizontal = PageGutter)) }
                is LoadState.Failed -> item("devices-failed") { ErrorView(state.error, onRetry = viewModel::reload) }
                is LoadState.Ready -> group {
                    state.value.devices.forEachIndexed { index, device ->
                        if (index > 0) Divider()
                        DeviceRow(device, onRevoke = { revoking = device })
                    }
                }
            }

            header(R.string.settings_about)
            group {
                if (cache != null) {
                    // The kept pages and pictures together; «—» until measured.
                    val size = cache.bytes?.let { cacheSizeText(it, LocalContext.current.resources) } ?: "—"
                    ValueRow(stringResource(UiR.string.settings_cache), size, tag = "settings-cache")
                    Divider()
                    ActionRow(null, stringResource(UiR.string.settings_cache_clear), { clearingCache = true }, "settings-cache-clear", AntresolColors.Accent)
                    Divider()
                }
                ValueRow(stringResource(R.string.settings_app_version), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                Divider()
                ValueRow(stringResource(R.string.settings_licenses), "", onClick = onLicenses, tag = "settings-licenses")
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom))
    }
    if (qualitySheet) {
        QualityDialog(settings.videoQuality, onSelect = { settings.updateVideoQuality(it); qualitySheet = false }, onDismiss = { qualitySheet = false })
    }
    revoking?.let { device ->
        AlertDialog(
            onDismissRequest = { revoking = null },
            containerColor = AntresolColors.BackgroundElevated,
            title = { Text(stringResource(UiR.string.settings_revoke_title, device.name.ifBlank { device.model })) },
            text = { Text(stringResource(UiR.string.settings_revoke_body)) },
            confirmButton = {
                TextButton(onClick = { viewModel.revoke(device); revoking = null }) {
                    Text(stringResource(UiR.string.settings_revoke), color = AntresolColors.Red)
                }
            },
            dismissButton = { TextButton(onClick = { revoking = null }) { Text(stringResource(UiR.string.action_cancel)) } },
        )
    }
    if (clearingCache && cache != null) {
        AlertDialog(
            onDismissRequest = { clearingCache = false },
            containerColor = AntresolColors.BackgroundElevated,
            title = { Text(stringResource(UiR.string.settings_cache_clear_title)) },
            text = { Text(stringResource(UiR.string.settings_cache_clear_body)) },
            confirmButton = {
                TextButton(onClick = { cache.clear(); clearingCache = false }, modifier = Modifier.testTag("settings-cache-confirm")) {
                    Text(stringResource(UiR.string.settings_cache_clear), color = AntresolColors.Red)
                }
            },
            dismissButton = { TextButton(onClick = { clearingCache = false }) { Text(stringResource(UiR.string.action_cancel)) } },
        )
    }
}

@Composable
private fun languageLabel(language: String): String = when (language) {
    // Each language is named in itself so it can be found whatever the current one is.
    UiLanguages.ENGLISH -> stringResource(UiR.string.language_english)
    UiLanguages.RUSSIAN -> stringResource(UiR.string.language_russian)
    else -> stringResource(UiR.string.ui_language_profile)
}

private fun LazyListScope.header(title: Int) {
    item("header-$title") {
        Text(
            stringResource(title).uppercase(),
            style = Antresol.typography.eyebrow,
            modifier = Modifier.padding(start = PageGutter, end = PageGutter, top = 24.dp, bottom = 8.dp).semantics { heading() },
        )
    }
}

/** A rounded elevated block of rows, like iOS grouped settings. */
private fun LazyListScope.group(content: @Composable () -> Unit) {
    item {
        Column(
            Modifier
                .padding(horizontal = PageGutter)
                .widthIn(max = ContentWidth)
                .fillMaxWidth()
                .background(AntresolColors.BackgroundElevated, AntresolShapes.card),
        ) { content() }
    }
}

@Composable
private fun Divider() = HorizontalDivider(color = AntresolColors.Hairline, modifier = Modifier.padding(start = 16.dp))

@Composable
private fun ActionRow(icon: ImageVector?, label: String, onClick: () -> Unit, tag: String, color: Color = AntresolColors.Label) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusClickable(AntresolShapes.control, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Without an icon the label lines up with the value rows' labels around it.
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        Text(label, style = Antresol.typography.body.copy(color = color))
    }
}

/** A label and its value on one line while they fit; when they do not, the value goes under the label (they never overlap). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ValueRow(label: String, value: String, onClick: (() -> Unit)? = null, tag: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.focusClickable(AntresolShapes.control, onClick = onClick) else Modifier)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, style = Antresol.typography.body)
            Text(value, style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onClick != null) Icon(AntresolIcons.ChevronRight, contentDescription = null, tint = AntresolColors.LabelTertiary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, tag: String, detail: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusClickable(AntresolShapes.control, role = Role.Switch) { onChange(!checked) }
            // The row is the switch for TalkBack: it says on or off, and the drawn switch is not a second stop.
            .semantics { toggleableState = ToggleableState(checked) }
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (detail == null) {
            Text(label, style = Antresol.typography.body, modifier = Modifier.weight(1f))
        } else {
            // A line under the label says what the switch does.
            Column(Modifier.weight(1f)) {
                Text(label, style = Antresol.typography.body)
                Text(detail, style = Antresol.typography.caption)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize(),
            colors = SwitchDefaults.colors(checkedTrackColor = AntresolColors.Green, checkedThumbColor = AntresolColors.OnMedia),
        )
    }
}

@Composable
private fun DeviceRow(device: DeviceSession, onRevoke: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(device.name.ifBlank { device.model }, style = Antresol.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lastSeenDate(LocalContext.current, device.lastSeen)?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (device.current) {
            Text(stringResource(UiR.string.settings_this_device), style = Antresol.typography.caption.copy(color = AntresolColors.Green))
        } else {
            // The word, not a bare ✕: what it does is on the button, and the touch target is a full 48 dp.
            Text(
                stringResource(UiR.string.settings_revoke),
                style = Antresol.typography.body.copy(color = AntresolColors.Red),
                modifier = Modifier
                    .focusClickable(AntresolShapes.control, role = Role.Button, onClick = onRevoke)
                    .testTag("revoke-${device.id}")
                    .padding(horizontal = 8.dp, vertical = 12.dp),
            )
        }
    }
}

/** The day of an ISO [lastSeen] in the device's date format; the bare day as sent when it cannot be read. */
private fun lastSeenDate(context: Context, lastSeen: String): String? {
    if (lastSeen.length < 10) return null
    val at = runCatching { Instant.parse(lastSeen) }.getOrNull() ?: return lastSeen.take(10)
    return DateFormat.getMediumDateFormat(context).format(Date(at.toEpochMilli()))
}

@Composable
private fun QualityDialog(selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AntresolColors.BackgroundElevated,
        title = { Text(stringResource(R.string.settings_video_quality)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Quality.ALL.forEach { value ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusClickable(AntresolShapes.control, role = Role.RadioButton) { onSelect(value) }
                            .semantics { this.selected = value == selected }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(22.dp)) {
                            if (value == selected) Icon(AntresolIcons.Check, contentDescription = null, tint = AntresolColors.Accent)
                        }
                        Text(qualityLabel(value), style = Antresol.typography.body)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}
