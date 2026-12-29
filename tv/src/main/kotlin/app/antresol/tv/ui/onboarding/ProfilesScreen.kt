package app.antresol.tv.ui.onboarding

import app.antresol.tv.ui.LocalMediaUrls
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.antresol.core.api.MediaUrls
import app.antresol.core.model.Profile
import app.antresol.core.model.ProfileMember
import app.antresol.core.pairing.PairingApi
import app.antresol.core.pairing.PairingTicket
import app.antresol.core.pairing.pairingApi
import app.antresol.core.session.AuthNotice
import app.antresol.core.session.AuthState
import app.antresol.core.session.ProfileGate
import app.antresol.core.session.SessionManager
import app.antresol.core.session.TvSignInMode
import app.antresol.tv.ui.components.FocusLook
import app.antresol.tv.ui.components.HorizontalRowScrolling
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.ui.LoadState
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.LoadingView
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.tv.ui.components.KeyboardAwarePage
import app.antresol.tv.ui.components.TvTextField
import app.antresol.tv.ui.components.WhileNotTyping
import app.antresol.tv.ui.components.rememberTvKeyboardOpen
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.ui.load
import app.antresol.ui.userMessage
import app.antresol.ui.R
import app.antresol.tv.R as TvR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Sign-in on a known server. The default is the QR sign-in with the phone ([PhoneSignInScreen]);
 * «Sign In with the Remote» there opens "Who's watching?", whose «Sign In with Your Phone» (a code bound to no
 * profile) and Back return to the QR. Picking a profile follows «Вход на ТВ» ([SessionManager.resume], then
 * [SessionManager.gate]): it opens at once, or asks for a confirmation on [ConfirmProfileScreen] (a QR bound to the
 * profile, «Enter Password» when offered: a «Семья» then asks who enters it, [MemberPicker]). A server from before the
 * setting asks for the password at once, as before.
 * [ticket] carries a code the TV already started when the phone set it up.
 */
@Composable
fun ProfilesScreen(
    session: SessionManager,
    state: AuthState.ChooseProfile,
    pairing: () -> PairingApi = { session.requireClient().pairingApi() },
    ticket: PairingTicket? = null,
    now: () -> Long = System::currentTimeMillis,
) {
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var profiles by remember { mutableStateOf<LoadState<List<Profile>>>(LoadState.Loading) }
    var passwordFor by rememberSaveable { mutableStateOf<Long?>(null) }
    // The confirmation open now (a profile id) and whether it offers «Enter Password».
    var confirmFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmOffersPassword by rememberSaveable { mutableStateOf(false) }
    // A «Семья»'s confirmation: the member picker, and the member whose password is typed (ids: they outlive a
    // process restore). Its adult members ([membersOf] is the «Семья» they are of) are asked again after a restore.
    var pickingMember by rememberSaveable { mutableStateOf(false) }
    var memberFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var members by remember { mutableStateOf<List<ProfileMember>>(emptyList()) }
    var membersOf by remember { mutableStateOf<Long?>(null) }
    // «Switch Profile» opened over a live session: the picker starts on the current profile.
    var lastFocused by rememberSaveable { mutableStateOf(state.switchingFrom?.session?.userId) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Signed out the QR comes first; switching from a live session goes straight to the profiles.
    var phoneSignIn by rememberSaveable { mutableStateOf(state.switchingFrom == null) }
    val initial = remember(state.serverId) { ticket?.take(state.serverId) }
    val api = remember(state.serverUrl) { pairing() }

    if (phoneSignIn) {
        PhoneSignInScreen(
            session = session,
            chooser = state,
            pairing = api,
            onUseRemote = { phoneSignIn = false },
            onChangeServer = { scope.launch { session.changeServer() } },
            initial = initial,
            notice = state.notice?.let { stringResource(R.string.error_session_expired) },
        )
        return
    }
    // Back in the picker returns to the QR (the password step closes first); when «Switch Profile»
    // opened it over a live session, Back returns to that session, still signed in.
    BackHandler(enabled = passwordFor == null && confirmFor == null) {
        if (state.switchingFrom != null) scope.launch { session.cancelSwitch() } else phoneSignIn = true
    }

    LaunchedEffect(state.serverUrl, reload) {
        profiles = LoadState.Loading
        profiles = load { session.profiles() }
    }

    fun select(profile: Profile) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                if (session.resume(profile)) return@launch
                // A server from before «Вход на ТВ» (and the phone): the password at once, no QR in its place.
                if (session.signInMode() == TvSignInMode.Legacy) {
                    passwordFor = profile.id
                    return@launch
                }
                when (val need = session.gate(profile)) {
                    // Not reachable by the rules: resume answers false only when a confirmation is needed, which the gate
                    // says too. Were the two ever to differ (a token forgotten in between), no password step is opened for
                    // a profile that asks for none: select again, which decides afresh (it signs in, or stays on the picker).
                    ProfileGate.Need.None -> session.resume(profile)
                    is ProfileGate.Need.Confirm -> {
                        members = if (profile.isFamily) familyMembers(session, profile) else emptyList()
                        membersOf = profile.id
                        confirmOffersPassword = need.password && (
                            !profile.isFamily || profile.hasPassword ||
                                // a passwordless «Семья» opens with a member's password only at home: the server refuses it outside
                                (members.any { it.hasPassword } && !outsideHome(session))
                            )
                        memberFor = null
                        pickingMember = false
                        confirmFor = profile.id
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(resources)
            } finally {
                busy = false
            }
        }
    }

    fun signIn(profile: Profile, password: String, memberId: Long?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                if (memberId != null) session.signInAsMember(profile, memberId, password) else session.signIn(profile, password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage(resources)
            } finally {
                busy = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to AntresolColors.IdentityBackground, 1f to AntresolColors.Background)),
    ) {
        when (val loaded = profiles) {
            LoadState.Loading -> LoadingView()
            is LoadState.Failed -> ErrorView(loaded.error, onRetry = { reload++ })
            is LoadState.Ready -> {
                val confirming = loaded.value.firstOrNull { it.id == confirmFor }
                // After a process restore the members are asked again (the picker, a member's password step).
                LaunchedEffect(confirming?.id) {
                    if (confirming != null && confirming.isFamily && membersOf != confirming.id) {
                        members = familyMembers(session, confirming)
                        membersOf = confirming.id
                    }
                }
                val requested = loaded.value.firstOrNull { it.id == passwordFor }
                val asMember = memberFor?.let { id ->
                    members.takeIf { membersOf == requested?.id }?.firstOrNull { it.id == id && it.hasPassword }
                }
                // A password step that cannot be what was asked (a member no longer known, say after a restore, or the
                // own password of a «Семья» without one) is closed, back to the confirmation: a member's password is
                // never sent as the «Семья»'s own.
                val unresolved = requested != null && (
                    (memberFor != null && asMember == null) ||
                        (requested.isFamily && confirming != null && memberFor == null && !requested.hasPassword)
                    )
                if (unresolved) {
                    LaunchedEffect(Unit) {
                        passwordFor = null
                        memberFor = null
                        pickingMember = false
                        error = null
                    }
                }
                val selected = requested.takeUnless { unresolved }
                fun closePassword() {
                    passwordFor = null
                    memberFor = null
                    error = null
                }
                fun closeConfirm() {
                    confirmFor = null
                    pickingMember = false
                    error = null
                }
                if (selected != null) {
                    BackHandler { closePassword() }
                    PasswordStep(
                        profile = selected,
                        title = when {
                            asMember != null -> stringResource(TvR.string.confirm_password_of, asMember.name)
                            selected.isFamily && confirming != null -> stringResource(TvR.string.confirm_password_of, selected.name)
                            else -> stringResource(R.string.password_title, selected.name)
                        },
                        avatarName = asMember?.name ?: selected.name,
                        avatar = asMember?.avatar ?: selected.avatar,
                        photo = asMember?.photo ?: selected.photo,
                        busy = busy,
                        error = error,
                        onSubmit = { signIn(selected, it, asMember?.id) },
                        onCancel = ::closePassword,
                    )
                } else if (confirming != null && pickingMember) {
                    MemberPicker(
                        family = confirming,
                        members = members.takeIf { membersOf == confirming.id }.orEmpty(),
                        onPick = {
                            memberFor = it.id
                            passwordFor = confirming.id
                        },
                        onFamilyPassword = {
                            memberFor = null
                            passwordFor = confirming.id
                        },
                        onBack = { pickingMember = false },
                    )
                } else if (confirming != null) {
                    ConfirmProfileScreen(
                        session = session,
                        pairing = api,
                        profile = confirming,
                        offersPassword = confirmOffersPassword,
                        onPassword = {
                            // A «Семья» asks who enters the password (a member, or its own when it has one).
                            if (confirming.isFamily) pickingMember = true else passwordFor = confirming.id
                        },
                        onBack = ::closeConfirm,
                        onTargetGone = {
                            // The profile is gone: back to "Who's watching?", which loads the profiles again.
                            closeConfirm()
                            reload++
                        },
                        now = now,
                    )
                } else {
                    ProfilePicker(
                        profiles = loaded.value,
                        serverUrl = state.serverUrl,
                        message = error ?: state.notice?.let { stringResource(R.string.error_session_expired) },
                        isError = error != null || state.notice == AuthNotice.SessionExpired,
                        initialFocus = lastFocused,
                        onFocused = { lastFocused = it },
                        onSelect = ::select,
                        onChangeServer = { scope.launch { session.changeServer() } },
                        onPhoneSignIn = { phoneSignIn = true },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProfilePicker(
    profiles: List<Profile>,
    serverUrl: String,
    message: String?,
    isError: Boolean,
    initialFocus: Long?,
    onFocused: (Long) -> Unit,
    onSelect: (Profile) -> Unit,
    onChangeServer: () -> Unit,
    onPhoneSignIn: () -> Unit,
) {
    val requesters = remember(profiles) { profiles.associate { it.id to FocusRequester() } }
    var focusedTile by remember(profiles) { mutableStateOf<Long?>(null) }
    LaunchedEffect(profiles) {
        val targetId = (initialFocus?.takeIf { it in requesters } ?: profiles.firstOrNull()?.id) ?: return@LaunchedEffect
        // Ask until the tile really holds focus, not only until the ask went through: the first ask can come while the
        // page that was on screen (the shell under a profile switch, which cross-fades away) still owns focus, and is
        // then lost. Bounded: once it holds the tile, or after [INITIAL_FOCUS_ATTEMPTS] frames, the user is in charge.
        repeat(INITIAL_FOCUS_ATTEMPTS) {
            if (focusedTile == targetId) return@LaunchedEffect
            requesters.getValue(targetId).tryRequestFocus()
            withFrameNanos { }
        }
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.profiles_title), style = Antresol.typography.pageTitle)
        Spacer(Modifier.height(40.dp))
        HorizontalRowScrolling {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPaddingH),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
            ) {
                items(profiles, key = { it.id }) { profile ->
                    ProfileTile(
                        profile = profile,
                        onClick = { onSelect(profile) },
                        modifier = Modifier
                            .testTag("profile-${profile.id}")
                            .focusRequester(requesters.getValue(profile.id))
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedTile = profile.id
                                    onFocused(profile.id)
                                }
                            },
                    )
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            text = message.orEmpty(),
            style = Antresol.typography.caption,
            color = if (isError) AntresolColors.Orange else AntresolColors.LabelSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(560.dp),
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.server_connected_to, MediaUrls.hostPort(serverUrl)),
            style = Antresol.typography.caption,
            color = AntresolColors.LabelTertiary,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PillButton(
                text = stringResource(TvR.string.pair_sign_in_with_phone),
                onClick = onPhoneSignIn,
                icon = AntresolIcons.Phone,
            )
            PillButton(text = stringResource(R.string.server_change), onClick = onChangeServer, icon = AntresolIcons.Server)
        }
    }
}

/** A «Семья»'s adult members; none when they cannot be asked (the phone confirms then). */
private suspend fun familyMembers(session: SessionManager, family: Profile): List<ProfileMember> = try {
    session.requireClient().familyMembers(family.id)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}

/** Whether the server sees this TV outside the home network (`remote` of `GET /api/setup`); unknown counts as outside. */
private suspend fun outsideHome(session: SessionManager): Boolean = try {
    session.requireClient().setup().remote
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    true
}

@Composable
private fun ProfileTile(profile: Profile, onClick: () -> Unit, modifier: Modifier = Modifier) =
    ProfileTile(
        name = profile.name,
        avatar = profile.avatar,
        photo = profile.photo,
        locked = profile.hasPassword,
        onClick = onClick,
        modifier = modifier,
    )

/**
 * A round avatar tile with the name under it (a lock after it when [locked]), [width] wide. Not [enabled]: not
 * focusable, dimmed, with [caption] under the name.
 */
@Composable
internal fun ProfileTile(
    name: String,
    avatar: String,
    photo: String,
    locked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    caption: String? = null,
    width: Dp = 132.dp,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.width(width),
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier
                .size(112.dp)
                .onFocusChanged { focused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(CircleShape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                pressedContainerColor = Color.Transparent,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.FOCUS_SCALE),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(FocusLook.AvatarRing, AntresolColors.Label), inset = 4.dp, shape = CircleShape),
            ),
            glow = ClickableSurfaceDefaults.glow(
                focusedGlow = FocusLook.AvatarGlow,
            ),
        ) {
            ProfileAvatar(
                name = name,
                avatar = avatar,
                size = 112.dp,
                photoUrl = LocalMediaUrls.current?.image(photo),
                // dimmed as far as the tertiary label is
                modifier = if (enabled) Modifier else Modifier.alpha(AntresolColors.LabelTertiary.alpha),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = name,
                style = Antresol.typography.title,
                color = when {
                    !enabled -> AntresolColors.LabelTertiary
                    focused -> AntresolColors.Label
                    else -> AntresolColors.LabelSecondary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (locked) {
                Icon(
                    imageVector = AntresolIcons.Lock,
                    contentDescription = stringResource(R.string.profile_password),
                    tint = AntresolColors.LabelTertiary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        if (caption != null) {
            Text(
                text = caption,
                style = Antresol.typography.caption,
                color = AntresolColors.LabelSecondary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PasswordStep(
    profile: Profile,
    title: String,
    avatarName: String,
    avatar: String,
    photo: String,
    busy: Boolean,
    error: String?,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    // Not saveable: a password must not end up in the saved-instance-state Bundle.
    var password by remember(profile.id) { mutableStateOf("") }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(profile.id) { fieldFocus.tryRequestFocus() }
    // While typing the field rides to the top: the TV keyboard covers the middle and bottom.
    val keyboardOpen = rememberTvKeyboardOpen()
    KeyboardAwarePage(keyboardOpen = keyboardOpen, modifier = Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WhileNotTyping(keyboardOpen) { ProfileAvatar(name = avatarName, avatar = avatar, size = 96.dp, photoUrl = LocalMediaUrls.current?.image(photo)) }
            Text(title, style = Antresol.typography.sectionTitle)
            TvTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = stringResource(R.string.profile_password),
                onSubmit = { if (password.isNotEmpty()) onSubmit(password) },
                password = true,
                modifier = Modifier
                    .width(420.dp)
                    .focusRequester(fieldFocus),
            )
            Text(
                text = error ?: stringResource(R.string.password_show_keyboard),
                style = Antresol.typography.caption,
                color = if (error != null) AntresolColors.Red else AntresolColors.LabelTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(420.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PillButton(
                    text = stringResource(R.string.profile_sign_in),
                    onClick = { onSubmit(password) },
                    style = PillStyle.Primary,
                    enabled = !busy && password.isNotEmpty(),
                )
                PillButton(text = stringResource(R.string.action_cancel), onClick = onCancel)
            }
        }
    }
}

/**
 * How many frames the picker keeps asking for focus on its first tile. A count of frames, not a time: about a second at
 * 60 fps, up to about 5 s at the low frame rates a busy box can drop to.
 */
private const val INITIAL_FOCUS_ATTEMPTS = 60
