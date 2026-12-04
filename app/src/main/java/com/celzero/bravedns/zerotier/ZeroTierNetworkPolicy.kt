package com.celzero.bravedns.zerotier

internal fun isZeroTierUnderlayAllowed(
    isWifi: Boolean,
    isCellular: Boolean,
    isMetered: Boolean,
    hasInternet: Boolean,
    isValidated: Boolean,
    allowMobileData: Boolean,
    allowMeteredWifi: Boolean
): Boolean {
    if (!hasInternet || !isValidated) return false
    if (!allowMobileData && !allowMeteredWifi) return isWifi && !isCellular && !isMetered
    return (!isCellular || allowMobileData) && (!isWifi || !isMetered || allowMeteredWifi)
}
