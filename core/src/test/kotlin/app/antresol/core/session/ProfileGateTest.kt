package app.antresol.core.session

import app.antresol.core.model.Profile
import app.antresol.core.session.ProfileGate.Need
import app.antresol.core.session.TvSignInMode.Ask
import app.antresol.core.session.TvSignInMode.Legacy
import app.antresol.core.session.TvSignInMode.Remember
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileGateTest {
    private val pavel = Profile(1, "Pavel", hasPassword = true)
    private val guest = Profile(2, "Guest")
    private val kid = Profile(3, "Kiddo", isKid = true)
    private val kidWithPassword = Profile(4, "Teen", hasPassword = true, isKid = true)
    private val family = Profile(5, "Family", isFamily = true)
    private val familyWithPassword = Profile(6, "Family", hasPassword = true, isFamily = true)

    private fun need(target: Profile, mode: TvSignInMode, fromKid: Boolean = false, stored: Boolean = false, members: Boolean = false) =
        ProfileGate.need(target, mode, fromKid, stored, members)

    @Test
    fun theRequiredRows() {
        // Review Focus 1: a kid watched, then the grown-up whose token is kept is still confirmed.
        assertEquals(Need.Confirm(password = false), need(guest, Remember, fromKid = true))
        assertEquals(Need.Confirm(password = true), need(pavel, Remember, fromKid = true, stored = true))
        // from a «Семья» (kids among its members or not) nothing is asked
        assertEquals(Need.None, need(pavel, Remember, fromKid = false, stored = true))
        assertEquals(Need.None, need(guest, Ask, fromKid = true))
    }

    @Test
    fun askAndLegacyConfirmExactlyThePasswordProfiles() {
        for (mode in listOf(Ask, Legacy)) {
            for (fromKid in listOf(false, true)) {
                for (stored in listOf(false, true)) {
                    for (members in listOf(false, true)) {
                        val row = "$mode fromKid=$fromKid stored=$stored members=$members"
                        assertEquals(row, Need.Confirm(true), need(pavel, mode, fromKid, stored, members))
                        assertEquals(row, Need.Confirm(true), need(kidWithPassword, mode, fromKid, stored, members))
                        assertEquals(row, Need.Confirm(true), need(familyWithPassword, mode, fromKid, stored, members))
                        assertEquals(row, Need.None, need(guest, mode, fromKid, stored, members))
                        assertEquals(row, Need.None, need(kid, mode, fromKid, stored, members))
                        assertEquals(row, Need.None, need(family, mode, fromKid, stored, members))
                    }
                }
            }
        }
    }

    @Test
    fun rememberFromAKidAlwaysConfirmsAGrownUpsProfile() {
        for (stored in listOf(false, true)) {
            assertEquals(Need.Confirm(true), need(pavel, Remember, fromKid = true, stored = stored))
            assertEquals(Need.Confirm(false), need(guest, Remember, fromKid = true, stored = stored))
            assertEquals(Need.Confirm(true), need(familyWithPassword, Remember, fromKid = true, stored = stored))
            // a passwordless «Семья»: «Enter Password» only with a member who has one
            assertEquals(Need.Confirm(false), need(family, Remember, fromKid = true, stored = stored, members = false))
            assertEquals(Need.Confirm(true), need(family, Remember, fromKid = true, stored = stored, members = true))
        }
        // members count for a «Семья» only
        assertEquals(Need.Confirm(false), need(guest, Remember, fromKid = true, members = true))
    }

    @Test
    fun rememberFromAKidIntoAKidIsLikeAnyOtherSwitch() {
        assertEquals(Need.None, need(kid, Remember, fromKid = true))
        assertEquals(Need.None, need(kid, Remember, fromKid = true, stored = true))
        assertEquals(Need.Confirm(true), need(kidWithPassword, Remember, fromKid = true, stored = false))
        assertEquals(Need.None, need(kidWithPassword, Remember, fromKid = true, stored = true))
    }

    @Test
    fun rememberOtherwiseConfirmsOnlyAPasswordProfileWithoutItsToken() {
        for (members in listOf(false, true)) {
            for (target in listOf(pavel, kidWithPassword, familyWithPassword)) {
                assertEquals(Need.Confirm(true), need(target, Remember, stored = false, members = members))
                assertEquals(Need.None, need(target, Remember, stored = true, members = members))
            }
            for (target in listOf(guest, kid, family)) {
                for (stored in listOf(false, true)) assertEquals(Need.None, need(target, Remember, stored = stored, members = members))
            }
        }
    }

    @Test
    fun fromKidTakesTheSessionFirstThenTheStoredFlag() {
        // the live session wins over the stored flag
        assertTrue(ProfileGate.fromKid(sessionIsKid = true, storedLastKid = false, hasStoredTokens = false))
        assertFalse(ProfileGate.fromKid(sessionIsKid = false, storedLastKid = true, hasStoredTokens = true))
        // no session: the stored flag
        assertTrue(ProfileGate.fromKid(sessionIsKid = null, storedLastKid = true, hasStoredTokens = false))
        assertFalse(ProfileGate.fromKid(sessionIsKid = null, storedLastKid = false, hasStoredTokens = true))
        // never recorded: guarded only when tokens are kept
        assertTrue(ProfileGate.fromKid(sessionIsKid = null, storedLastKid = null, hasStoredTokens = true))
        assertFalse(ProfileGate.fromKid(sessionIsKid = null, storedLastKid = null, hasStoredTokens = false))
    }

    @Test
    fun modeKeysRoundTrip() {
        for (mode in TvSignInMode.entries) assertEquals(mode, TvSignInMode.of(mode.key))
        assertEquals(null, TvSignInMode.of(null))
        assertEquals(null, TvSignInMode.of("sometimes"))
    }
}
