package eu.kanade.tachiyomi.data.profile

import androidx.fragment.app.FragmentActivity
import eu.kanade.tachiyomi.util.system.AuthenticatorUtil.authenticate
import tachiyomi.domain.family.FamilyModePreferences
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-use authorization bound to the profile that requested the parent check.
 * Device proof can only be issued after actual device authentication, not the
 * permissive no-device-lock fallback used by the generic authenticator.
 */
class ProfileChangeAuthorization private constructor(
    private val profileId: String,
    private val parentPin: String?,
    private val deviceAuthenticated: Boolean,
) {
    private val consumed = AtomicBoolean(false)

    internal fun consume(profileId: String, preferences: FamilyModePreferences): Boolean =
        this.profileId == profileId &&
            consumed.compareAndSet(false, true) &&
            preferences.mayLeaveProfile(profileId, parentPin, deviceAuthenticated)

    companion object {
        internal fun pin(profileId: String, pin: String): ProfileChangeAuthorization =
            ProfileChangeAuthorization(profileId, pin, false)

        internal suspend fun authenticateDevice(
            activity: FragmentActivity,
            profileId: String,
            title: String,
        ): ProfileChangeAuthorization? {
            return if (activity.authenticate(title = title, allowUnsupported = false)) {
                ProfileChangeAuthorization(profileId, null, true)
            } else {
                null
            }
        }
    }
}
