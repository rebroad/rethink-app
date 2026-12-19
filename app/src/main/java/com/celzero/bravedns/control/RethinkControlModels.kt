/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

/** One route exposed by the ZeroTier-compatible control API. */
data class RethinkControlRoute(
    val target: String,
    val via: String? = null,
    val flags: Int = 0,
    val metric: Int = 0
)

data class RethinkControlPeerPath(
    val address: String,
    val lastSend: Long = 0,
    val lastReceive: Long = 0,
    val preferred: Boolean = false,
    val trustedPathId: Long = 0,
    val active: Boolean = true,
    val expired: Boolean = false,
    val localSocket: Long = 0,
    val localPort: Int = 0,
    val interfaceName: String = "",
    val latencyMean: Float = 0f,
    val latencyVariance: Float = 0f,
    val packetLossRatio: Float = 0f,
    val packetErrorRatio: Float = 0f,
    val assignedFlowCount: Int = 0,
    val bonded: Boolean = false,
    val eligible: Boolean = false,
    val linkSpeed: Int = 0,
    val relativeQuality: Float = 0f
)

data class RethinkControlPeer(
    val address: String,
    val versionMajor: Int = -1,
    val versionMinor: Int = -1,
    val versionRev: Int = -1,
    val latency: Int = 0,
    val role: String = "LEAF",
    val paths: List<RethinkControlPeerPath> = emptyList(),
    val isBonded: Boolean = false,
    val bondingPolicyCode: Int = 0,
    val numAliveLinks: Int = 0,
    val numTotalLinks: Int = 0,
    val tunneled: Boolean = false
)

data class RethinkControlMoon(val id: String, val waiting: Boolean = true, val json: String = "")

data class RethinkControlMulticastSubscription(val mac: String, val adi: Long)

/** Network fields needed by the ZeroTier-compatible control API. */
data class RethinkControlNetwork(
    val networkId: String,
    val mac: String = "",
    val name: String = "",
    val status: String = "REQUESTING_CONFIGURATION",
    val type: String = "PRIVATE",
    val mtu: Int = 2800,
    val dhcp: Boolean = false,
    val bridge: Boolean = false,
    val broadcastEnabled: Boolean = true,
    val portError: Int = 0,
    val netconfRevision: Long = 0,
    val portDeviceName: String = "",
    val allowManaged: Boolean = true,
    val allowGlobal: Boolean = false,
    val allowDefault: Boolean = false,
    val allowDNS: Boolean = false,
    val assignedAddresses: List<String> = emptyList(),
    val routes: List<RethinkControlRoute> = emptyList(),
    val dnsDomain: String = "",
    val dnsServers: List<String> = emptyList(),
    val ssoEnabled: Boolean = false,
    val authenticationURL: String = "",
    val authenticationExpiryTime: Long = 0,
    val multicastSubscriptions: List<RethinkControlMulticastSubscription> = emptyList()
)
