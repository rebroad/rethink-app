/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.ConnectionTrackerDAO
import com.celzero.bravedns.database.ConsoleLogDAO
import com.celzero.bravedns.database.DnsLogDAO
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.service.FirewallManager
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.util.InternetProtocol
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.zerotier.ZeroTierManager
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** Builds the app-wide control server from Rethink services and ZeroTier operations. */
class RethinkControlServerFactory(
    context: Context,
    private val appConfig: AppConfig,
    private val connectionTrackerDAO: ConnectionTrackerDAO,
    private val dnsLogDAO: DnsLogDAO,
    private val persistentState: PersistentState,
    private val consoleLogDAO: ConsoleLogDAO
) {
    private val appContext = context.applicationContext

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
            getGoLogLevel = { persistentState.goLoggerLevel.toInt() },
            setGoLogLevel = { level ->
                persistentState.goLoggerLevel = level.toLong()
                Logger.uiLogLevel = level.toLong()
                GoVpnAdapter.setLogLevel(level, Logger.uiLogLevel.toInt(), persistentState.includeFileTrace)
                Logger.updateConfigLevel(persistentState.goLoggerLevel)
                level
            },
            getConsoleLogs = { contains, minLevel, limit ->
                val input = contains?.let { "%$it%" } ?: "%"
                runBlocking {
                    JSONArray().apply {
                        consoleLogDAO.getLogsForUi(input, minLevel, limit).forEach { log ->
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
                when (appConfig.getBraveMode()) {
                    AppConfig.BraveMode.DNS -> "dns"
                    AppConfig.BraveMode.FIREWALL -> "firewall"
                    AppConfig.BraveMode.DNS_FIREWALL -> "dns-firewall"
                }
            },
            setRethinkMode = { mode ->
                val selected = when (mode) {
                    "dns" -> AppConfig.BraveMode.DNS
                    "firewall" -> AppConfig.BraveMode.FIREWALL
                    "dns-firewall" -> AppConfig.BraveMode.DNS_FIREWALL
                    else -> error("unsupported Rethink mode")
                }
                appConfig.changeBraveMode(selected.mode)
                mode
            },
            getInternetProtocol = {
                when (persistentState.internetProtocolType) {
                    InternetProtocol.IPv4.id -> "ipv4"
                    InternetProtocol.IPv6.id -> "ipv6"
                    InternetProtocol.IPv46.id -> "auto"
                    InternetProtocol.ALWAYSv46.id -> "always-dual"
                    else -> "unavailable"
                }
            },
            setInternetProtocol = { protocol ->
                val selected = when (protocol) {
                    "ipv4" -> InternetProtocol.IPv4
                    "ipv6" -> InternetProtocol.IPv6
                    "auto" -> InternetProtocol.IPv46
                    "always-dual" -> InternetProtocol.ALWAYSv46
                    else -> error("unsupported IP version")
                }
                persistentState.internetProtocolType = selected.id
                protocol
            },
            getProxyLockdown = { persistentState.globalProxyLockdown },
            setProxyLockdown = { enabled ->
                persistentState.globalProxyLockdown = enabled
                persistentState.globalProxyLockdown
            },
            getLocalLogging = { persistentState.logsEnabled },
            setLocalLogging = { enabled ->
                persistentState.logsEnabled = enabled
                persistentState.logsEnabled
            },
            getAppFirewallPolicy = ::appFirewallPolicyJson,
            setAppNetworkPolicy = ::setAppNetworkPolicy,
            getConnectionLogs = { packageName, blocked, limit ->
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
                        connectionTrackerDAO.getRecentCliConnections(blockedFilter, limit)
                    } else {
                        connectionTrackerDAO.getRecentCliConnectionsForPackages(packagesForFilter, blockedFilter, limit)
                    }
                    val dnsRows = if (packageName == null) {
                        dnsLogDAO.getRecentCliLogs(blockedFilter, limit)
                    } else {
                        dnsLogDAO.getRecentCliLogsForPackages(packagesForFilter, blockedFilter, limit)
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

    private fun appFirewallPolicyJson(packageName: String): String? {
        val application = runCatching {
            appContext.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return null
        val app = runBlocking {
            FirewallManager.getAppInfoByUidAndPackage(application.uid, packageName)
        } ?: return null
        val connection = FirewallManager.ConnectionStatus.values()
            .firstOrNull { it.id == app.connectionStatus } ?: FirewallManager.ConnectionStatus.ALLOW
        val firewall = FirewallManager.FirewallStatus.getStatus(app.firewallStatus)
        return JSONObject()
            .put("package", packageName)
            .put("uid", application.uid)
            .put("allowed", connection != FirewallManager.ConnectionStatus.BOTH)
            .put("network", RethinkCliAppPolicy.allowedNetwork(connection))
            .put("policy", RethinkCliAppPolicy.toCli(connection))
            .put("firewall", firewall.name.lowercase())
            .toString()
    }

    private fun setAppNetworkPolicy(packageName: String, policy: String): String? {
        val application = runCatching {
            appContext.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return null
        val app = runBlocking {
            FirewallManager.getAppInfoByUidAndPackage(application.uid, packageName)
        } ?: return null
        val firewall = FirewallManager.FirewallStatus.getStatus(app.firewallStatus)
        val connection = RethinkCliAppPolicy.fromCli(policy) ?: return null
        runBlocking { FirewallManager.updateFirewallStatus(application.uid, firewall, connection) }
        return appFirewallPolicyJson(packageName)
    }

    private fun startVpnFromControl(): String? {
        val permissionRequired = try {
            VpnService.prepare(appContext) != null
        } catch (error: Exception) {
            return error.message ?: "Android refused to prepare Rethink's VPN"
        }
        if (permissionRequired) return "VPN permission has not been granted to Rethink"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) {
            return "Android local network permission has not been granted to Rethink"
        }
        return if (VpnController.start(appContext)) null
        else "Android did not accept the VPN start request; inspect Rethink logs"
    }

    private fun stopVpnFromControl(): String? = try {
        VpnController.stop("rethinkctl", appContext)
        null
    } catch (error: Exception) {
        error.message ?: "Unable to stop Rethink's VPN"
    }
}
