package app.antresol.tv.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.core.model.Profile
import app.antresol.core.model.ProfileMember
import app.antresol.tv.R
import app.antresol.tv.ui.components.HorizontalRowScrolling
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.ui.theme.Antresol

/**
 * «Who is entering the password?» for the «Семья» [family]: its adult [members] (the server never lists kids) as
 * tiles; one without a password stays on screen but cannot be picked, and says to confirm on the phone. «%s's
 * password» opens the «Семья» with its own password when it has one.
 */
@Composable
fun MemberPicker(
    family: Profile,
    members: List<ProfileMember>,
    onPick: (ProfileMember) -> Unit,
    onFamilyPassword: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val first = remember { FocusRequester() }
    val firstMember = members.firstOrNull { it.hasPassword }
    // Again when the members arrive (asked again after a process restore).
    LaunchedEffect(firstMember?.id) { first.tryRequestFocus() }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.confirm_who_enters_password), style = Antresol.typography.pageTitle)
        Spacer(Modifier.height(40.dp))
        HorizontalRowScrolling {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPaddingH),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
            ) {
                items(members, key = { it.id }) { member ->
                    ProfileTile(
                        name = member.name,
                        avatar = member.avatar,
                        photo = member.photo,
                        locked = false,
                        enabled = member.hasPassword,
                        caption = if (member.hasPassword) null else stringResource(R.string.confirm_member_no_password, member.name),
                        onClick = { onPick(member) },
                        // one width for all: the caption of a member without a password needs room
                        width = 200.dp,
                        modifier = Modifier
                            .testTag("member-${member.id}")
                            .then(if (member == firstMember) Modifier.focusRequester(first) else Modifier),
                    )
                }
            }
        }
        Spacer(Modifier.height(40.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (family.hasPassword) {
                PillButton(
                    text = stringResource(R.string.confirm_password_of, family.name),
                    onClick = onFamilyPassword,
                    style = PillStyle.Primary,
                    modifier = if (firstMember == null) Modifier.focusRequester(first) else Modifier,
                )
            }
            PillButton(
                text = stringResource(R.string.confirm_back),
                onClick = onBack,
                modifier = if (firstMember == null && !family.hasPassword) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
}
