package app.antresol.core.session

import app.antresol.core.model.Profile

/**
 * Whether a TV profile switch needs a confirmation (a phone's QR approval, or a password). The rules:
 *
 * - [TvSignInMode.Ask] and [TvSignInMode.Legacy]: a profile with a password is confirmed, a «Семья» with one included;
 *   a passwordless one opens at once.
 * - [TvSignInMode.Remember]: from a kid's profile into one that is not a kid's, always — even a passwordless one, even
 *   with its token kept. Otherwise only a profile with a password whose token this TV does not keep.
 *
 * Only the kid side of «from» is guarded: from a «Семья» (kids among its members or not) into a personal profile
 * nothing is asked.
 */
object ProfileGate {
    sealed interface Need {
        /** Open the profile at once. */
        data object None : Need

        /** Confirm on the phone (QR); [password]: «Enter Password» is offered too. */
        data class Confirm(val password: Boolean) : Need
    }

    /**
     * [hasStoredToken]: this TV keeps a token of [target] (from the token store, not from what the TV remembers about
     * profiles: that may outlive a token). [hasPasswordMembers]: [target] is a «Семья» with an adult member who has a
     * password (false for any other profile).
     */
    fun need(target: Profile, mode: TvSignInMode, fromKid: Boolean, hasStoredToken: Boolean, hasPasswordMembers: Boolean): Need =
        when (mode) {
            TvSignInMode.Legacy, TvSignInMode.Ask -> if (target.hasPassword) Need.Confirm(password = true) else Need.None
            TvSignInMode.Remember -> when {
                fromKid && !target.isKid -> Need.Confirm(password = target.hasPassword || (target.isFamily && hasPasswordMembers))
                target.hasPassword && !hasStoredToken -> Need.Confirm(password = true)
                else -> Need.None
            }
        }

    /**
     * Whether the switch comes from a kid's profile: the live session's kid flag when there is one ([sessionIsKid]),
     * else the flag stored for the last active profile. Never recorded: guarded only when this TV keeps tokens (one
     * extra QR once; nothing remembered profiles before, so nobody loses anything).
     */
    fun fromKid(sessionIsKid: Boolean?, storedLastKid: Boolean?, hasStoredTokens: Boolean): Boolean =
        sessionIsKid ?: storedLastKid ?: hasStoredTokens
}
