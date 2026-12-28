package tachiyomi.domain.ai.translation

enum class NetworkAllowance {
    ALLOWED,
    NEEDS_CELLULAR_CONFIRMATION,
    OFFLINE,
}

/**
 * Wi-Fi / cellular gate for translation requests and future on-device model downloads.
 */
object TranslationNetworkPolicy {
    fun evaluate(
        wifiOnlyPref: Boolean,
        isConnected: Boolean,
        isMetered: Boolean,
        cellularConfirmedThisAction: Boolean,
    ): NetworkAllowance {
        if (!isConnected) return NetworkAllowance.OFFLINE
        if (wifiOnlyPref && isMetered && !cellularConfirmedThisAction) {
            return NetworkAllowance.NEEDS_CELLULAR_CONFIRMATION
        }
        return NetworkAllowance.ALLOWED
    }
}
