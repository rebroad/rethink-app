/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import com.celzero.bravedns.service.FirewallManager

/** CLI names describe networks allowed; ConnectionStatus stores networks blocked. */
internal object RethinkCliAppPolicy {
    fun fromCli(policy: String): FirewallManager.ConnectionStatus? = when (policy) {
        "allow" -> FirewallManager.ConnectionStatus.ALLOW
        "block" -> FirewallManager.ConnectionStatus.BOTH
        // METERED blocks metered networks, leaving unmetered Wi-Fi allowed.
        "unmetered-only" -> FirewallManager.ConnectionStatus.METERED
        // UNMETERED blocks unmetered Wi-Fi, leaving metered networks allowed.
        "metered" -> FirewallManager.ConnectionStatus.UNMETERED
        else -> null
    }

    fun toCli(status: FirewallManager.ConnectionStatus): String = when (status) {
        FirewallManager.ConnectionStatus.ALLOW -> "allow"
        FirewallManager.ConnectionStatus.BOTH -> "block"
        FirewallManager.ConnectionStatus.METERED -> "unmetered-only"
        FirewallManager.ConnectionStatus.UNMETERED -> "metered"
    }

    fun allowedNetwork(status: FirewallManager.ConnectionStatus): String = when (status) {
        FirewallManager.ConnectionStatus.ALLOW -> "allow"
        FirewallManager.ConnectionStatus.BOTH -> "block"
        FirewallManager.ConnectionStatus.METERED -> "unmetered"
        FirewallManager.ConnectionStatus.UNMETERED -> "metered"
    }
}
