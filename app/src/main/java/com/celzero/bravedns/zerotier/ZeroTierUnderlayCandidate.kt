package com.celzero.bravedns.zerotier

internal data class ZeroTierUnderlayCandidate<T>(
    val network: T,
    val isWifi: Boolean,
    val isCellular: Boolean,
    val allowed: Boolean
)

internal fun <T> selectZeroTierUnderlays(
    candidates: List<ZeroTierUnderlayCandidate<T>>,
    mobileHotStandby: Boolean
): List<T> {
    val eligible = candidates.filter { it.allowed }
    val primary = eligible.firstOrNull() ?: return emptyList()
    if (!mobileHotStandby || !primary.isWifi) return listOf(primary.network)
    val cellular = eligible.firstOrNull {
        it.isCellular && it.network != primary.network
    }
    return listOfNotNull(primary.network, cellular?.network)
}
