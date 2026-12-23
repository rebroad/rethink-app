/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import androidx.core.content.ContextCompat
import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.ConnectionTracker
import com.celzero.bravedns.database.ConnectionTrackerDAO
import com.celzero.bravedns.database.ConsoleLogDAO
import com.celzero.bravedns.database.DnsLog
import com.celzero.bravedns.database.DnsLogDAO
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.service.FirewallManager
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.util.InternetProtocol
import com.celzero.bravedns.util.Logger
import com.celzero.bravedns.util.PcapMode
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

    fun create(manager: ZeroTierManager, token: String): RethinkControlServer {
        return RethinkControlServer(
            token = token,
            snapshot = manager::controlSnapshot,
            join = { networkId -> runBlocking { manager.join(networkId).getOrThrow() } },
            leave = { networkId -> runBlocking { manager.leave(networkId).getOrThrow() } },
            orbit = { worldId, seed -> runBlocking { manager.orbitMoon(worldId, seed).getOrThrow() } },
            deorbit = { worldId -> runBlocking { manager.deorbitMoon(worldId).getOrThrow() } },
            setNetworkSettings = { networkId, settings ->
                runBlocking { manager.updateNetworkSettings(networkId, settings).getOrThrow() }
            },
            setNetworkEnabled = { networkId, enabled ->
                runBlocking { manager.setNetworkEnabled(networkId, enabled).getOrThrow() }
            },
            getGoLogLevel = { persistentState.goLoggerLevel.toInt() },
            setGoLogLevel = ::setGoLogLevel,
            getConsoleLogs = ::consoleLogsJson,
            getVpnStatus = ::vpnStatusJson,
            startVpn = {
                startVpnFromControl()
            },
            stopVpn = ::stopVpnFromControl,
            setTransportSettings = manager::setTransportSettings,
            getRethinkMode = ::getRethinkMode,
            setRethinkMode = ::setRethinkMode,
            getInternetProtocol = ::getInternetProtocol,
            setInternetProtocol = ::setInternetProtocol,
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
            getPcapMode = ::getPcapMode,
            setPcapMode = ::setPcapMode,
            getAppFirewallPolicy = ::appFirewallPolicyJson,
            setAppNetworkPolicy = ::setAppNetworkPolicy,
            setAppFirewallPolicy = ::setAppFirewallPolicy,
            isCaptivePortalDetected = ::isCaptivePortalDetected,
            getConnectionLogs = ::connectionLogsJson,
            stats = { statsJson(manager) },
            lookupOverlay = { type, value -> overlayLookupJson(manager, type, value) },
            bondPeerJson = { peerAddress -> bondPeerJson(manager, peerAddress) },
            rotateBond = { peerAddress -> rotateBond(manager, peerAddress) },
            setBondMtu = { mtu, interfaceName, address -> setBondMtu(manager, mtu, interfaceName, address) }
        )
    }

    private fun setGoLogLevel(level: Int): Int {
        persistentState.goLoggerLevel = level.toLong()
        Logger.uiLogLevel = level.toLong()
        GoVpnAdapter.setLogLevel(level, Logger.uiLogLevel.toInt(), persistentState.includeFileTrace)
        Logger.updateConfigLevel(persistentState.goLoggerLevel)
        return level
    }

    private fun getPcapMode(): String = when (PcapMode.getPcapType(persistentState.pcapMode)) {
        PcapMode.NONE -> "off"
        PcapMode.LOGCAT -> "logcat"
        PcapMode.EXTERNAL_FILE -> "file"
    }

    private fun setPcapMode(mode: String): Boolean {
        val pcapPath = when (mode) {
            "off" -> {
                appConfig.setPcap(PcapMode.NONE.id)
                ""
            }
            "logcat" -> {
                appConfig.setPcap(PcapMode.LOGCAT.id, PcapMode.ENABLE_PCAP_LOGCAT)
                PcapMode.ENABLE_PCAP_LOGCAT
            }
            else -> error("unsupported packet capture mode")
        }
        return runBlocking { VpnController.applyPcapMode(pcapPath) }
    }

    private fun consoleLogsJson(contains: String?, minLevel: Int, limit: Int): String {
        val input = contains?.let { "%$it%" } ?: "%"
        return runBlocking {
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
    }

    private fun vpnStatusJson(): String {
        val state = VpnController.state()
        return JSONObject().apply {
            put("requested", state.activationRequested)
            put("active", state.on)
            put("state", state.connectionState?.name?.lowercase() ?: "off")
        }.toString()
    }

    private fun isCaptivePortalDetected(): Boolean {
        val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return connectivityManager.allNetworks.any { network ->
            val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return@any false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        }
    }

    private fun getRethinkMode(): String = when (appConfig.getBraveMode()) {
        AppConfig.BraveMode.DNS -> "dns"
        AppConfig.BraveMode.FIREWALL -> "firewall"
        AppConfig.BraveMode.DNS_FIREWALL -> "dns-firewall"
    }

    private fun setRethinkMode(mode: String): String {
        val selected = when (mode) {
            "dns" -> AppConfig.BraveMode.DNS
            "firewall" -> AppConfig.BraveMode.FIREWALL
            "dns-firewall" -> AppConfig.BraveMode.DNS_FIREWALL
            else -> error("unsupported Rethink mode")
        }
        appConfig.changeBraveMode(selected.mode)
        return mode
    }

    private fun getInternetProtocol(): String = when (persistentState.internetProtocolType) {
        InternetProtocol.IPv4.id -> "ipv4"
        InternetProtocol.IPv6.id -> "ipv6"
        InternetProtocol.IPv46.id -> "auto"
        InternetProtocol.ALWAYSv46.id -> "always-dual"
        else -> "unavailable"
    }

    private fun setInternetProtocol(protocol: String): String {
        val selected = when (protocol) {
            "ipv4" -> InternetProtocol.IPv4
            "ipv6" -> InternetProtocol.IPv6
            "auto" -> InternetProtocol.IPv46
            "always-dual" -> InternetProtocol.ALWAYSv46
            else -> error("unsupported IP version")
        }
        persistentState.internetProtocolType = selected.id
        return protocol
    }

    private fun connectionLogsJson(packageName: String?, blocked: Boolean?, limit: Int): String = runBlocking {
        val blockedFilter = when (blocked) { true -> 1; false -> 2; null -> 0 }
        val packagesForFilter = packagesForLogFilter(packageName)
        val connectionRows = if (packageName == null) {
            connectionTrackerDAO.getRecentCliConnections(blockedFilter, limit)
        } else {
            connectionTrackerDAO.getRecentCliConnectionsForPackages(packagesForFilter, blockedFilter, limit)
        }
        val dnsRows = if (packageName == null) {
            dnsLogDAO.getRecentCliLogs(blockedFilter, limit)
        } else {
            dnsLogDAO.getRecentCliLogsForPackages(packagesForFilter, blockedFilter, limit)
        }
        val entries = connectionRows.map { it.timeStamp to it.toCliJson() } + dnsRows.map { it.time to it.toCliJson() }
        JSONArray().apply {
            entries.sortedByDescending { it.first }.take(limit).forEach { put(it.second) }
        }.toString()
    }

    private fun ConnectionTracker.toCliJson(): JSONObject = JSONObject().apply {
        put("source", "connection")
        put("time", timeStamp)
        put("package", packageName)
        put("app", appName)
        put("uid", uid)
        put("ip", ipAddress)
        put("port", port)
        put("protocol", protocol)
        put("blocked", isBlocked)
        put("reason", blockedByRule)
        put("domain", dnsQuery ?: "")
    }

    private fun DnsLog.toCliJson(): JSONObject = JSONObject().apply {
        put("source", "dns")
        put("time", time)
        put("package", packageName)
        put("app", appName)
        put("uid", uid)
        put("ip", responseIps)
        put("blocked", isBlocked)
        put("reason", blockedReason)
        put("blocklists", blockLists)
        put("domain", queryStr)
        put("response", response)
    }

    private fun packagesForLogFilter(packageName: String?): List<String> {
        if (packageName == null) return emptyList()
        // Android may attribute shared-UID traffic to a sibling package.
        // Expand the filter to all packages in the UID so those flows remain visible.
        val sharedPackages = runCatching {
            val uid = appContext.packageManager.getApplicationInfo(packageName, 0).uid
            appContext.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        }.getOrDefault(emptyList())
        return (listOf(packageName) + sharedPackages).distinct()
    }

    private fun statsJson(manager: ZeroTierManager): String? = runBlocking {
        manager.mutex.withLock {
            val ports = manager.packetAdapter.boundPorts()
            manager.node?.statsJson(ports.getOrElse(0) { 0 }, ports.getOrElse(1) { 0 }, 0, ports)
        }
    }

    private fun overlayLookupJson(manager: ZeroTierManager, type: String, value: String): String = runBlocking {
        manager.mutex.withLock {
            manager.node?.overlayLookupJson(type, value) ?: "{\"results\":[]}"
        }
    }

    private fun bondPeerJson(manager: ZeroTierManager, peerAddress: String): String? = runBlocking {
        manager.mutex.withLock { manager.node?.bondPeerJson(peerAddress) }
    }

    private fun rotateBond(manager: ZeroTierManager, peerAddress: String): Boolean = runBlocking {
        manager.mutex.withLock { manager.node?.rotateBond(peerAddress) == true }
    }

    private fun setBondMtu(manager: ZeroTierManager, mtu: Int, interfaceName: String, address: String): Boolean = runBlocking {
        manager.mutex.withLock { manager.node?.setBondMtu(mtu, interfaceName, address) == true }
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

    private fun setAppFirewallPolicy(packageName: String, policy: String): String? {
        val application = runCatching {
            appContext.packageManager.getApplicationInfo(packageName, 0)
        }.getOrNull() ?: return null
        val app = runBlocking {
            FirewallManager.getAppInfoByUidAndPackage(application.uid, packageName)
        } ?: return null
        val firewall = when (policy) {
            "none" -> FirewallManager.FirewallStatus.NONE
            "exclude" -> FirewallManager.FirewallStatus.EXCLUDE
            "isolate" -> FirewallManager.FirewallStatus.ISOLATE
            "bypass_universal" -> FirewallManager.FirewallStatus.BYPASS_UNIVERSAL
            "bypass_dns_firewall" -> FirewallManager.FirewallStatus.BYPASS_DNS_FIREWALL
            else -> return null
        }
        val connection = FirewallManager.ConnectionStatus.values()
            .firstOrNull { it.id == app.connectionStatus } ?: FirewallManager.ConnectionStatus.ALLOW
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
