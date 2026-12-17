/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.zerotier

import inet.ipaddr.IPAddressString
import java.net.InetAddress

internal data class ZeroTierVpnRoute(
    val cidr: String,
    val prefix: Int,
    val metric: Int,
    val networkId: String,
    val address: InetAddress
)

internal data class ZeroTierVpnAddress(
    val cidr: String,
    val address: InetAddress,
    val prefix: Int,
    val networkId: String
)

/** Build addresses for the Android VPN interface from authorized ZeroTier configuration. */
internal fun zeroTierVpnAddresses(networks: Iterable<ZeroTierNetworkState>): List<ZeroTierVpnAddress> {
    val candidates = networks.flatMap { network ->
        if (!network.enabled || !network.configurationStatus.equals("OK", ignoreCase = true)) {
            return@flatMap emptyList()
        }
        (network.managedAddresses ?: network.assignedAddresses).mapNotNull { encoded ->
            try {
                val cidr = encoded.substringBeforeLast('@')
                val addressText = cidr.substringBefore('/')
                val prefix = cidr.substringAfter('/', "").toInt()
                val parsed = IPAddressString(addressText).toAddress() ?: return@mapNotNull null
                if (prefix !in 0..parsed.bitCount) return@mapNotNull null
                ZeroTierVpnAddress(cidr, parsed.toInetAddress(), prefix, network.networkId)
            } catch (_: Exception) {
                null
            }
        }
    }

    return candidates.groupBy { it.address.hostAddress }.values.map { group ->
        group.sortedBy { it.networkId }.first()
    }.sortedWith(compareBy({ it.address.address.size }, { it.address.hostAddress }, { it.networkId }))
}

/** Build Android VPN routes only from authorized ZeroTier network configuration. */
internal fun zeroTierVpnRoutes(networks: Iterable<ZeroTierNetworkState>): List<ZeroTierVpnRoute> {
    val candidates = networks.flatMap { network ->
        if (!network.enabled || !network.configurationStatus.equals("OK", ignoreCase = true)) {
            return@flatMap emptyList()
        }
        (network.routedDestinations ?: (network.routes + network.assignedAddresses)).mapNotNull { encoded ->
            try {
                val metric = encoded.substringAfterLast('@', "0").toIntOrNull() ?: 0
                val route = encoded.substringBeforeLast('@')
                val cidr = route.substringBefore('=')
                val addressText = cidr.substringBefore('/')
                val prefix = cidr.substringAfter('/', "").toInt()
                val parsed = IPAddressString(addressText).toAddress() ?: return@mapNotNull null
                if (prefix !in 0..parsed.bitCount) return@mapNotNull null
                // VpnService.Builder.addRoute requires the address with host bits cleared.
                val prefixBlock = parsed.toPrefixBlock(prefix)
                ZeroTierVpnRoute(
                    "${prefixBlock.toNormalizedString().substringBefore('/')}/$prefix",
                    prefix,
                    metric,
                    network.networkId,
                    prefixBlock.toInetAddress()
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    // Android's Builder is prefix-based, so duplicate targets use Firestack's winner:
    // lowest metric, then lexicographically smallest network ID.
    return candidates.groupBy { it.cidr }.values.map { group ->
        group.sortedWith(compareBy<ZeroTierVpnRoute>({ -it.prefix }, { it.metric }, { it.networkId })).first()
    }.sortedWith(compareBy({ -it.prefix }, { it.metric }, { it.networkId }))
}

/** Checks for an authorized default route whose ZeroTier network is configured in Firestack. */
internal fun zeroTierHasConfiguredDefaultRoute(
    networks: Iterable<ZeroTierNetworkState>,
    configuredNetworkIds: Set<String>,
    addressFamily: Int
): Boolean {
    require(addressFamily == 32 || addressFamily == 128)
    return zeroTierVpnRoutes(networks).any { route ->
        route.prefix == 0 &&
            route.address.address.size * 8 == addressFamily &&
            route.networkId in configuredNetworkIds
    }
}

/** Checks whether either address family has an authorized, configured ZeroTier default route. */
internal fun zeroTierHasConfiguredDefaultRouteForAnyAddressFamily(
    networks: Iterable<ZeroTierNetworkState>,
    configuredNetworkIds: Set<String>
): Boolean =
    zeroTierHasConfiguredDefaultRoute(networks, configuredNetworkIds, 32) ||
        zeroTierHasConfiguredDefaultRoute(networks, configuredNetworkIds, 128)
