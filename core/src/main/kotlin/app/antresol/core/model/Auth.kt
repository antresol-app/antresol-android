package app.antresol.core.model

import kotlinx.serialization.Serializable

/** `GET /api/health` (no auth). */
@Serializable
data class Health(
    val ok: Boolean = false,
    val serverId: String = "",
    val version: String = "",
)

/**
 * `GET /api/about` (no auth), what the apps read of it: the lowest client protocol level of each platform
 * ([app.antresol.core.api.ClientProtocol]) and the Android apps' latest release (null while the server knows none, and on
 * servers before both).
 */
@Serializable
data class About(
    val version: String = "",
    val minClientProto: Map<String, Int> = emptyMap(),
    val androidApp: AndroidAppRelease? = null,
)

/** The Android apps' latest public release: the phone's and the TV's version code, and its GitHub page. */
@Serializable
data class AndroidAppRelease(
    val version: String = "",
    val versionCode: Int = 0,
    val tvVersionCode: Int = 0,
    val page: String = "",
)

/** `GET /api/setup` (no auth). */
@Serializable
data class SetupStatus(
    val needsSetup: Boolean = false,
    val remote: Boolean = false,
)

/** One entry of the profile picker, `GET /api/profiles` (no auth). */
@Serializable
data class Profile(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    /** The profile's photo, `/api/profiles/{id}/photo?v=…` (no auth; the version changes with each upload), or "" for the letter. */
    val photo: String = "",
    val hasPassword: Boolean = false,
    /** A «Семья» profile: the household's shared one, which an adult member may open with their own password. */
    val isFamily: Boolean = false,
    val isKid: Boolean = false,
)

/**
 * An adult member of a «Семья» profile, `GET /api/profiles/{id}/members` (no auth; kids are never listed). One whose
 * [hasPassword] is false can only confirm on the phone.
 */
@Serializable
data class ProfileMember(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    val photo: String = "",
    val hasPassword: Boolean = false,
)

/** The signed-in user, `GET /api/me` and `user` of the token response. */
@Serializable
data class Me(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    /** As [Profile.photo]. */
    val photo: String = "",
    val hasPassword: Boolean = false,
    val isAdmin: Boolean = false,
    val isKid: Boolean = false,
    val maxRating: String? = null,
    val remote: Boolean = false,
    val libraryOnly: Boolean = true,
    /** A kid profile may ask a parent for titles («Попросить»): the server has requests open. */
    val canRequest: Boolean = false,
    /** An administrator has kids' requests to answer. */
    val requests: Boolean = false,
    /**
     * The separate history this device writes into («Отдельная история на этом устройстве»), null for
     * the profile's own. The person stays the one signed in; only progress, watched marks, «Продолжить»
     * and the family view go to the history (a managed account of the person's).
     */
    val deviceHistory: HistoryRef? = null,
)

/** A device's separate history: the managed account it writes into. */
@Serializable
data class HistoryRef(val id: Long, val name: String = "")

/**
 * The device block sent to `POST /api/auth/token` and `POST /api/auth/pair/start`. `id` must match
 * [app.antresol.core.session.DeviceIds.PATTERN]. [platform] is what the app runs on ([ANDROID_TV] for the TV
 * app, [ANDROID] for the phone); an app that does not say ("") is never offered by the server as a TV, and an
 * unknown value is kept as "other".
 */
@Serializable
data class DeviceInfo(
    val id: String,
    val name: String = "",
    val model: String = "",
    val version: String = "",
    val platform: String = "",
) {
    companion object {
        /** [platform] of the Android TV app. */
        const val ANDROID_TV = "androidtv"

        /** [platform] of the phone app: a device the server never offers as a TV. */
        const val ANDROID = "android"
    }
}

/** `PATCH /api/me/device`: what the signed-in token's app runs on (a token signed in before the app said it). */
@Serializable
data class DevicePlatformRequest(val platform: String)

/** `GET /api/auth/tv-signin` (no auth): «Вход на ТВ», whether a TV keeps every profile that signed in on it. */
@Serializable
data class TvSignInAnswer(val tvRememberProfiles: Boolean = false)

@Serializable
data class TokenRequest(
    val userId: Long,
    val password: String? = null,
    val device: DeviceInfo,
    /** A member of the «Семья» [userId] whose own [password] opens it (null: [userId]'s own password). */
    val memberId: Long? = null,
)

@Serializable
data class TokenResponse(
    val token: String,
    val user: Me,
)

/** `POST /api/auth/media-key`: a 12 h signed key for `?mk=` on stream/HLS/audio/track URLs. */
@Serializable
data class MediaKey(
    val key: String,
    val expiresAt: String,
)

/** One native device session, from `GET /api/me/devices`. `id` is the session row id, not the device id. */
@Serializable
data class DeviceSession(
    val id: Long,
    val name: String = "",
    val model: String = "",
    val version: String = "",
    val createdAt: String = "",
    val lastSeen: String = "",
    val current: Boolean = false,
    /** Its separate history (null: the profile's own). */
    val history: HistoryRef? = null,
)

@Serializable
data class DeviceSessions(val items: List<DeviceSession> = emptyList())

/** Admin user listing entry, `GET /api/users`. */
@Serializable
data class UserAccount(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    val hasPassword: Boolean = false,
    val isAdmin: Boolean = false,
    val isKid: Boolean = false,
    val maxRating: String? = null,
)

/** One of the person's separate histories, `GET /api/me/managed`; [devices] are those writing into it now. */
@Serializable
data class ManagedAccount(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    val devices: List<ManagedDevice> = emptyList(),
)

@Serializable
data class ManagedDevice(val id: Long, val kind: String = "", val name: String = "", val model: String = "")

@Serializable
data class ManagedAccounts(val items: List<ManagedAccount> = emptyList())

@Serializable
data class ManagedCreateRequest(val name: String)

/**
 * `PUT /api/me/devices/current/history`: on ([separate]) into [accountId] (0: the account the device had,
 * else a new one named after it), or off, [merge] moving what it watched into the profile.
 */
@Serializable
data class DeviceHistoryRequest(val separate: Boolean, val accountId: Long = 0, val merge: Boolean = false)

/** The answer to [DeviceHistoryRequest]: the session and the history it writes into now. */
@Serializable
data class DeviceHistoryResult(val id: Long = 0, val history: HistoryRef? = null)
