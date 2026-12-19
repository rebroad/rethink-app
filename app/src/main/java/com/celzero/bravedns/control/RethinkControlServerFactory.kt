/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.util.InternetProtocol
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.zerotier.ZeroTierManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Builds the app-wide control server by combining Rethink controls with ZeroTier operations. */
class RethinkControlServerFactory {
    fun create(manager: ZeroTierManager, token: String): RethinkControlServer = with(manager) {
        RethinkControlServer(
            token = token,
            snapshot = ::controlSnapshot,
            join = { networkId -> runBlocking { join(networkId).getOrThrow() } },
            leave = { networkId -> runBlocking { leave(networkId).getOrThrow() } },
            orbit = { worldId, seed -> runBlocking { orbitMoon(worldId, seed).getOrThrow() } },
            deorbit = { worldId -> runBlocking { deorbitMoon(worldId).getOrThrow() } },
            setNetworkSettings = { networkId, settings ->
                runBlocking { updateNetworkSettings(networkId, settings).getOrThrow() }
            },
            setNetworkEnabled = { networkId, enabled ->
                runBlocking { setNetworkEnabled(networkId, enabled).getOrThrow() }
            },
            getGoLogLevel = { checkNotNull(persistentState) { "Go log level control is unavailable" }.goLoggerLevel.toInt() },
            setGoLogLevel = { level ->
                val state = checkNotNull(persistentState) { "Go log level control is unavailable" }
                state.goLoggerLevel = level.toLong()
                Logger.uiLogLevel = level.toLong()
                GoVpnAdapter.setLogLevel(level, Logger.uiLogLevel.toInt(), state.includeFileTrace)
                Logger.updateConfigLevel(state.goLoggerLevel)
                level
            },
            getConsoleLogs = { contains, minLevel, limit ->
                val dao = checkNotNull(consoleLogDAO) { "Console logs are unavailable" }
                val input = contains?.let { "%$it%" } ?: "%"
                runBlocking {
                    JSONArray().apply {
                        dao.getLogsForUi(input, minLevel, limit).forEach { log ->
                            put(JSONObject().apply {
                                put("source", "console")
                                put("time", log.timestamp)
                                put("level", log.level)
                                put("message", log.message)
                            })
                        }
                    }.toString()
                }
            },
            getVpnStatus = {
                val state = VpnController.state()
                JSONObject().apply {
                    put("requested", state.activationRequested)
                    put("active", state.on)
                    put("state", state.connectionState?.name?.lowercase() ?: "off")
                }.toString()
            },
            startVpn = {
                startVpnFromControl()
            },
            stopVpn = ::stopVpnFromControl,
            setTransportSettings = ::setTransportSettings,
            getRethinkMode = {
                when (appConfig?.getBraveMode()) {
                    AppConfig.BraveMode.DNS -> "dns"
                    AppConfig.BraveMode.FIREWALL -> "firewall"
                    AppConfig.BraveMode.DNS_FIREWALL -> "dns-firewall"
                    null -> "unavailable"
                }
            },
            setRethinkMode = { mode ->
                val config = checkNotNull(appConfig) { "Rethink mode control is unavailable" }
                val selected = when (mode) {
                    "dns" -> AppConfig.BraveMode.DNS
                    "firewall" -> AppConfig.BraveMode.FIREWALL
                    "dns-firewall" -> AppConfig.BraveMode.DNS_FIREWALL
                    else -> error("unsupported Rethink mode")
                }
                config.changeBraveMode(selected.mode)
                mode
            },
            getInternetProtocol = {
                when (persistentState?.internetProtocolType) {
                    InternetProtocol.IPv4.id -> "ipv4"
                    InternetProtocol.IPv6.id -> "ipv6"
                    InternetProtocol.IPv46.id -> "auto"
                    InternetProtocol.ALWAYSv46.id -> "always-dual"
                    else -> "unavailable"
                }
            },
            setInternetProtocol = { protocol ->
                val state = checkNotNull(persistentState) { "IP version control is unavailable" }
                val selected = when (protocol) {
                    "ipv4" -> InternetProtocol.IPv4
                    "ipv6" -> InternetProtocol.IPv6
                    "auto" -> InternetProtocol.IPv46
                    "always-dual" -> InternetProtocol.ALWAYSv46
                    else -> error("unsupported IP version")
                }
                state.internetProtocolType = selected.id
                protocol
            },
            getProxyLockdown = { checkNotNull(persistentState) { "Proxy lockdown control is unavailable" }.wgGlobalLockdown },
            setProxyLockdown = { enabled ->
                val state = checkNotNull(persistentState) { "Proxy lockdown control is unavailable" }
                state.wgGlobalLockdown = enabled
                state.wgGlobalLockdown
            },
            getAppFirewallPolicy = ::appFirewallPolicyJson,
            setAppNetworkPolicy = ::setAppNetworkPolicy,
            getConnectionLogs = { packageName, blocked, limit ->
                val dao = checkNotNull(connectionTrackerDAO) { "Rethink connection logs are unavailable" }
                val dnsDao = checkNotNull(dnsLogDAO) { "Rethink DNS logs are unavailable" }
                runBlocking {
                    val blockedFilter = when (blocked) { true -> 1; false -> 2; null -> 0 }
                    // Android may attribute shared-UID traffic to a sibling package.
                    // Expand the filter to all packages in the UID so those flows remain visible.
                    val packagesForFilter =
                        packageName?.let { name ->
                            val sharedPackages = runCatching {
                                val uid = appContext.packageManager.getApplicationInfo(name, 0).uid
                                appContext.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
                            }.getOrDefault(emptyList())
                            (listOf(name) + sharedPackages).distinct()
                        }.orEmpty()
                    val rows = if (packageName == null) {
                        dao.getRecentCliConnections(blockedFilter, limit)
                    } else {
                        dao.getRecentCliConnectionsForPackages(packagesForFilter, blockedFilter, limit)
                    }
                    val dnsRows = if (packageName == null) {
                        dnsDao.getRecentCliLogs(blockedFilter, limit)
                    } else {
                        dnsDao.getRecentCliLogsForPackages(packagesForFilter, blockedFilter, limit)
                    }
                    val entries = mutableListOf<Pair<Long, JSONObject>>()
                    rows.forEach { row ->
                        entries += row.timeStamp to JSONObject().apply {
                            put("source", "connection")
                            put("time", row.timeStamp)
                            put("package", row.packageName)
                            put("app", row.appName)
                            put("uid", row.uid)
                            put("ip", row.ipAddress)
                            put("port", row.port)
                            put("protocol", row.protocol)
                            put("blocked", row.isBlocked)
                            put("reason", row.blockedByRule)
                            put("domain", row.dnsQuery ?: "")
                        }
                    }
                    dnsRows.forEach { row ->
                        entries += row.time to JSONObject().apply {
                            put("source", "dns")
                            put("time", row.time)
                            put("package", row.packageName)
                            put("app", row.appName)
                            put("uid", row.uid)
                            put("ip", row.responseIps)
                            put("blocked", row.isBlocked)
                            put("reason", row.blockedReason)
                            put("blocklists", row.blockLists)
                            put("domain", row.queryStr)
                            put("response", row.response)
                        }
                    }
                    JSONArray().apply {
                        entries.sortedByDescending { it.first }.take(limit).forEach { put(it.second) }
                    }.toString()
                }
            },
            stats = {
                runBlocking {
                    mutex.withLock {
                        val ports = packetAdapter.boundPorts()
                        node?.statsJson(ports.getOrElse(0) { 0 }, ports.getOrElse(1) { 0 }, 0, ports)
                    }
                }
            },
            lookupOverlay = { type, value ->
                runBlocking {
                    mutex.withLock {
                        node?.overlayLookupJson(type, value) ?: "{\"results\":[]}"
                    }
                }
            },
            bondPeerJson = { peerAddress ->
                runBlocking { mutex.withLock { node?.bondPeerJson(peerAddress) } }
            },
            rotateBond = { peerAddress ->
                runBlocking { mutex.withLock { node?.rotateBond(peerAddress) == true } }
            },
            setBondMtu = { mtu, interfaceName, address ->
                runBlocking { mutex.withLock { node?.setBondMtu(mtu, interfaceName, address) == true } }
            }
        )
    }
}
