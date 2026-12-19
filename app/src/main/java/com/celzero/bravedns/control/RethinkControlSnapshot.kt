/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import com.celzero.bravedns.zerotier.ZeroTierControlMoon
import com.celzero.bravedns.zerotier.ZeroTierControlNetwork
import com.celzero.bravedns.zerotier.ZeroTierControlPeer
import com.celzero.bravedns.zerotier.ZeroTierTransportDiagnostics

/** App control API state, including the ZeroTier-compatible node and network endpoints. */
data class RethinkControlSnapshot(
    val address: String,
    val online: Boolean,
    val version: String,
    val publicIdentity: String = "",
    val clock: Long = System.currentTimeMillis(),
    val primaryPort: Int = 9993,
    val secondaryPort: Int = 0,
    val tertiaryPort: Int = 0,
    val allowMobileData: Boolean = true,
    val allowMeteredWifi: Boolean = true,
    val allowSecondaryPort: Boolean = true,
    val mobileHotStandby: Boolean = false,
    val networks: List<ZeroTierControlNetwork> = emptyList(),
    val peers: List<ZeroTierControlPeer> = emptyList(),
    val moons: List<ZeroTierControlMoon> = emptyList(),
    val transportDiagnostics: ZeroTierTransportDiagnostics = ZeroTierTransportDiagnostics()
)
