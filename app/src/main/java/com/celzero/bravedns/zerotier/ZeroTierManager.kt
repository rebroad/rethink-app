/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.zerotier

import com.celzero.bravedns.data.AppConfig
import com.celzero.bravedns.database.ConnectionTrackerDAO
import com.celzero.bravedns.database.ConsoleLogDAO
import com.celzero.bravedns.database.DnsLogDAO
import com.celzero.bravedns.service.FirewallManager
import com.celzero.bravedns.service.PersistentState
import com.celzero.bravedns.service.VpnController
import com.celzero.bravedns.net.go.GoVpnAdapter
import com.celzero.bravedns.util.InternetProtocol
import com.celzero.bravedns.util.Logger
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.util.Base64
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import com.zerotier.sdk.DataStoreGetListener
import com.zerotier.sdk.DataStorePutListener
import com.zerotier.sdk.EventListener
import com.zerotier.sdk.Node
import com.zerotier.sdk.NodeStatus
import com.zerotier.sdk.PacketSender
import com.zerotier.sdk.PathChecker
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkConfigListener
import com.zerotier.sdk.VirtualNetworkConfigOperation
import com.zerotier.sdk.VirtualNetworkStatus
import com.zerotier.sdk.VirtualNetworkFrameListener
import com.zerotier.sdk.ResultCode
import java.io.File
import java.net.InetSocketAddress
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.DatagramSocket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import inet.ipaddr.IPAddressString

/**
 * I/O boundary for the ZeroTier Java SDK. The eventual Firestack bridge supplies this
 * implementation; keeping it injectable lets lifecycle and status behavior be tested without
 * native libraries or a live network.
 */
interface ZeroTierPacketAdapter {
    fun setVirtualFrameReceiver(receiver: (String, ByteArray) -> Unit) = Unit
    fun attachUnderlay(protect: (DatagramSocket) -> Boolean, networks: List<Network>): String? = null
    fun detachUnderlay() = Unit
    fun attachTunnel(tunnel: ZeroTierTunnelApi?) = Unit
    fun setWirePacketReceiver(receiver: ZeroTierWirePacketReceiver) = Unit
    fun sendWirePacket(localSocket: Long, remote: InetSocketAddress, packet: ByteArray): Int
    fun localPort(): Int = 0
    fun boundPorts(): IntArray = intArrayOf(localPort()).filter { it > 0 }.toIntArray()
    fun portsForSocket(localSocket: Long): IntArray = boundPorts()
    fun transportDiagnostics(): ZeroTierTransportDiagnostics = ZeroTierTransportDiagnostics()
    fun setSecondaryPortEnabled(enabled: Boolean) = Unit
    fun setNetworkRouteFilter(networkId: Long, allowed: ((String) -> Boolean)?) = Unit
    fun isNetworkConfigured(networkId: String): Boolean = false
    fun receiveVirtualFrame(networkId: Long, sourceMac: Long, destinationMac: Long,
                            etherType: Long, vlanId: Long, payload: ByteArray): Int
    fun onNetworkConfiguration(networkId: Long, operation: VirtualNetworkConfigOperation,
                               config: VirtualNetworkConfig?): Int
    fun isPathAllowed(nodeAddress: Long, localSocket: Long, remote: InetSocketAddress): Boolean = true
    fun lookupPath(nodeAddress: Long, family: Int): InetSocketAddress? = null
}

/** Minimal bridge implemented by GoVpnAdapter around the Firestack Tunnel API. */
interface ZeroTierTunnelApi {
    fun configureZeroTier(networkId: String, mac: String, addressesCsv: String, routesCsv: String,
                          frameSink: (String, ByteArray) -> Unit): Boolean
    fun injectZeroTierFrame(networkId: String, frame: ByteArray): Boolean
    fun clearZeroTier(networkId: String): Boolean
}

fun interface ZeroTierWirePacketReceiver {
    fun onWirePacket(localSocket: Long, localPort: Int, remote: InetSocketAddress, packet: ByteArray)
}

data class ZeroTierTransportDiagnostics(
    val underlayNetworks: List<String> = emptyList(),
    val udpSendAttempts: Long = 0,
    val udpSendAccepted: Long = 0,
    val udpReceived: Long = 0,
    val udpSendErrors: Long = 0,
    val udpReceiveErrors: Long = 0,
    val lastUdpError: String? = null,
    val lastUdpAcceptedTo: String? = null,
    val attachError: String? = null
)

internal data class ZeroTierMulticastSubscription(val mac: Long, val adi: Long)

data class ZeroTierNetworkState(
    val networkId: String,
    val configurationStatus: String = "Waiting for configuration",
    val mac: String = "",
    val name: String = "",
    val type: String = "",
    val mtu: Int = 0,
    val dhcp: Boolean = false,
    val bridge: Boolean = false,
    val broadcastEnabled: Boolean = true,
    val portError: Int = 0,
    val netconfRevision: Long = 0,
    val portDeviceName: String = "",
    val assignedAddresses: List<String> = emptyList(),
    val routes: List<String> = emptyList(),
    val enabled: Boolean = true,
    val settings: ZeroTierNetworkSettings = ZeroTierNetworkSettings(),
    val managedAddresses: List<String>? = null,
    val routedDestinations: List<String>? = null,
    val dnsDomain: String = "",
    val dnsServers: List<String> = emptyList(),
    val ssoEnabled: Boolean = false,
    val authenticationURL: String = "",
    val authenticationExpiryTime: Long = 0
)

data class ZeroTierNetworkSettings(
    val allowManaged: Boolean = true,
    val allowGlobal: Boolean = false,
    val allowDefault: Boolean = false,
    val allowDNS: Boolean = false
)

data class ZeroTierState(
    val initialized: Boolean = false,
    val online: Boolean = false,
    val hostId: String = "",
    val publicIdentity: String = "",
    val networks: List<ZeroTierNetworkState> = emptyList(),
    val controlPeers: List<ZeroTierControlPeer> = emptyList(),
    val controlMoons: List<ZeroTierControlMoon> = emptyList(),
    val error: String? = null,
    val transportError: String? = null,
    val controlError: String? = null,
    val allowMobileData: Boolean = true,
    val allowMeteredWifi: Boolean = true,
    val allowSecondaryPort: Boolean = true,
    val mobileHotStandby: Boolean = false
)

internal fun zeroTierNetworkStates(
    joined: Iterable<Long>,
    configurations: Iterable<VirtualNetworkConfig>
): List<ZeroTierNetworkState> {
    val configs = configurations.associateBy { it.nwid }
    return joined.map { id ->
        val config = configs[id]
        val usableConfig = config?.takeIf { it.status == VirtualNetworkStatus.NETWORK_STATUS_OK }
        ZeroTierNetworkState(
            ZeroTierManager.formatNetworkId(id),
            config?.status?.name?.removePrefix("NETWORK_STATUS_")?.replace('_', ' ')
                ?: "Waiting for configuration",
            config?.mac?.let(AndroidZeroTierPacketAdapter::macAddress).orEmpty(),
            config?.name.orEmpty(),
            config?.type?.name.orEmpty(),
            config?.mtu ?: 0,
            config?.isDhcp ?: false,
            config?.isBridge ?: false,
            config?.isBroadcastEnabled ?: true,
            config?.portError ?: 0,
            config?.netconfRevision ?: 0,
            "",
            usableConfig?.assignedAddresses.orEmpty().map { ZeroTierManager.socketCidr(it) },
            usableConfig?.routes.orEmpty().mapNotNull { route ->
                val target = route.target?.let { ZeroTierManager.socketCidr(it) } ?: return@mapNotNull null
                val gateway = route.via?.address?.hostAddress
                val via = if (gateway.isNullOrBlank()) target else "$target=$gateway"
                "$via@${route.metric}"
            },
            dnsDomain = usableConfig?.dns?.domain.orEmpty(),
            dnsServers = usableConfig?.dns?.servers.orEmpty().mapNotNull { it.address?.hostAddress },
            ssoEnabled = config?.isSsoEnabled ?: false,
            authenticationURL = config?.authenticationURL.orEmpty(),
            authenticationExpiryTime = config?.authenticationExpiryTime ?: 0
        )
    }
}

internal fun zeroTierState(
    status: NodeStatus,
    networks: List<ZeroTierNetworkState>,
    controlPeers: List<ZeroTierControlPeer> = emptyList(),
    controlMoons: List<ZeroTierControlMoon> = emptyList(),
    transportError: String? = null,
    controlError: String? = null,
    allowMobileData: Boolean = true,
    allowMeteredWifi: Boolean = true,
    allowSecondaryPort: Boolean = true,
    mobileHotStandby: Boolean = false
): ZeroTierState = ZeroTierState(
    initialized = true,
    online = status.isOnline,
    hostId = ZeroTierManager.formatHostId(status.address),
    publicIdentity = status.publicIdentity,
    networks = networks,
    controlPeers = controlPeers,
    controlMoons = controlMoons,
    transportError = transportError,
    controlError = controlError,
    allowMobileData = allowMobileData,
    allowMeteredWifi = allowMeteredWifi,
    allowSecondaryPort = allowSecondaryPort,
    mobileHotStandby = mobileHotStandby
)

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

/** A process-lifetime ZeroTier node whose identity and SDK data live in app-private files. */
class ZeroTierManager(
    context: Context,
    private val packetAdapter: ZeroTierPacketAdapter,
    private val nodeFactory: (Long) -> Node = { Node(it) },
    private val appConfig: AppConfig? = null,
    private val connectionTrackerDAO: ConnectionTrackerDAO? = null,
    private val dnsLogDAO: DnsLogDAO? = null,
    private val persistentState: PersistentState? = null,
    private val consoleLogDAO: ConsoleLogDAO? = null
) {
    private val appContext = context.applicationContext
    private val store = ZeroTierDataStore(File(appContext.filesDir, "zerotier"))
    private val preferences = appContext.getSharedPreferences("zerotier", Context.MODE_PRIVATE)
    private val controlToken: String by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        preferences.getString(KEY_CONTROL_TOKEN, null)?.takeIf(String::isNotBlank) ?: run {
            val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
            val generated = Base64.encodeToString(
                bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            check(preferences.edit().putString(KEY_CONTROL_TOKEN, generated).commit()) {
                "Unable to persist ZeroTier CLI token"
            }
            generated
        }
    }
    private val controlServer: ZeroTierControlServer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ZeroTierControlServer(
            token = controlToken,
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val started = AtomicBoolean(false)
    private val mutableState = MutableStateFlow(ZeroTierState(
        allowMobileData = preferences.getBoolean(KEY_ALLOW_MOBILE_DATA, true),
        allowMeteredWifi = preferences.getBoolean(KEY_ALLOW_METERED_WIFI, true),
        allowSecondaryPort = preferences.getBoolean(KEY_ALLOW_SECONDARY_PORT, true),
        mobileHotStandby = preferences.getBoolean(KEY_MOBILE_HOT_STANDBY, false)
    ))
    val state: StateFlow<ZeroTierState> = mutableState.asStateFlow()
    fun snapshot(): ZeroTierState = mutableState.value

    /** True only when an authorized default route is installed and Firestack accepted its network. */
    fun hasConfiguredDefaultRouteFor(address: String): Boolean {
        val parsed = try {
            IPAddressString(address).toAddress()
        } catch (_: Exception) {
            null
        } ?: return false
        val networks = snapshot().networks
        val configured = networks.asSequence()
            .map { it.networkId }
            .filter(packetAdapter::isNetworkConfigured)
            .toSet()
        return zeroTierHasConfiguredDefaultRoute(networks, configured, parsed.bitCount)
    }

    /** DNS transport selection has no resolved upstream address yet; flow routing checks family. */
    fun hasConfiguredDefaultRouteForAnyAddressFamily(): Boolean {
        val networks = snapshot().networks
        val configured = networks.asSequence()
            .map { it.networkId }
            .filter(packetAdapter::isNetworkConfigured)
            .toSet()
        return zeroTierHasConfiguredDefaultRouteForAnyAddressFamily(networks, configured)
    }

    private var node: Node? = null
    private var taskJob: Job? = null
    private val joined = linkedSetOf<Long>()
    private val disabled = linkedSetOf<Long>()
    private val pendingMulticast = linkedMapOf<Long, Set<ZeroTierMulticastSubscription>>()
    private val activeMulticast = linkedMapOf<Long, Set<ZeroTierMulticastSubscription>>()

    suspend fun start() = mutex.withLock {
        packetAdapter.setSecondaryPortEnabled(mutableState.value.allowSecondaryPort)
        ensureControlServer()
        if (started.get()) return@withLock
        try {
            joined.clear()
            disabled.clear()
            preferences.getStringSet(KEY_DISABLED_NETWORKS, emptySet()).orEmpty().forEach { value ->
                parseNetworkId(value)?.let(disabled::add)
            }
            preferences.getStringSet(KEY_NETWORKS, emptySet()).orEmpty().forEach { value ->
                parseNetworkId(value)?.let(joined::add)
            }
            val n = nodeFactory(System.currentTimeMillis())
            val result = n.init(
                DataStoreGetListener { name, buffer -> store.get(name, buffer) },
                object : DataStorePutListener {
                    override fun onDataStorePut(name: String, buffer: ByteArray, secure: Boolean) =
                        store.put(name, buffer, secure)
                    override fun onDelete(name: String) = store.delete(name)
                },
                PacketSender { local, remote, bytes, _ ->
                    val result = packetAdapter.sendWirePacket(local, remote, bytes)
                    if (result == 0) {
                        packetAdapter.portsForSocket(local).forEach { localPort -> runCatching {
                            n.recordSentPacket(System.currentTimeMillis(), remote, localPort, bytes)
                        } }
                        }
                    result
                },
                // JNI callbacks can run inside node calls; status reads happen in the worker loop.
                object : EventListener {
                    override fun onEvent(event: com.zerotier.sdk.Event) = Unit
                    override fun onTrace(message: String) = Unit
                },
                VirtualNetworkFrameListener { nwid, src, dest, etherType, vlan, data ->
                    packetAdapter.receiveVirtualFrame(nwid, src, dest, etherType, vlan, data)
                },
                VirtualNetworkConfigListener { nwid, op, config ->
                    applyNetworkRouteFilter(n, nwid, networkSettings(formatNetworkId(nwid)))
                    val callbackResult = packetAdapter.onNetworkConfiguration(nwid, op, config)
                    synchronized(pendingMulticast) {
                        pendingMulticast[nwid] = if (
                            op == VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DESTROY ||
                            op == VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DOWN
                        ) emptySet() else resolutionGroups(config)
                    }
                    scope.launch { mutex.withLock { node?.let(::refreshSnapshot) } }
                    callbackResult
                },
                object : PathChecker {
                    override fun onPathCheck(ztAddress: Long, localSocket: Long, remoteAddress: InetSocketAddress) =
                        packetAdapter.isPathAllowed(ztAddress, localSocket, remoteAddress)
                    override fun onPathLookup(ztAddress: Long, ssFamily: Int) =
                        packetAdapter.lookupPath(ztAddress, ssFamily)
                }
            )
            if (result != ResultCode.RESULT_OK) error("ZeroTier node init failed: $result")
            node = n
            packetAdapter.setWirePacketReceiver { local, localPort, remote, bytes ->
                scope.launch { processWirePacket(local, localPort, remote, bytes) }
            }
            packetAdapter.setVirtualFrameReceiver { networkId, frame ->
                scope.launch { processVirtualEthernetFrame(networkId, frame) }
            }
            joined.forEach {
                applyNetworkRouteFilter(n, it, networkSettings(formatNetworkId(it)))
                n.join(it)
            }
            val restoredMulticast = multicastSubscriptions(n.networkConfigs().orEmpty().asIterable())
            synchronized(pendingMulticast) {
                restoredMulticast.forEach { (networkId, groups) ->
                    // A DOWN or DESTROY callback received during join takes precedence over
                    // the cached config snapshot. On process restart, the snapshot restores
                    // address-resolution subscriptions lost with the previous Node instance.
                    pendingMulticast.putIfAbsent(networkId, groups)
                }
            }
            started.set(true)
            refreshSnapshot(n)
            taskJob = scope.launch {
                while (true) {
                    mutex.withLock {
                        node?.let { current ->
                            val deadline = longArrayOf(0L)
                            current.processBackgroundTasks(System.currentTimeMillis(), deadline)
                            applyMulticastChanges(current)
                            refreshSnapshot(current)
                        }
                    }
                    delay(500)
                }
            }
        } catch (e: LinkageError) {
            mutableState.value = mutableState.value.copy(
                error = "ZeroTier native library is unavailable: ${e.message ?: e.javaClass.simpleName}"
            )
        } catch (e: Exception) {
            mutableState.value = mutableState.value.copy(error = e.message ?: "Unable to start ZeroTier")
        }
    }

    suspend fun join(networkId: String): Result<Unit> {
        val id = parseNetworkId(networkId)
            ?: return Result.failure(IllegalArgumentException("Enter a 16-digit hexadecimal network ID"))
        start()
        return mutex.withLock {
            val current = node ?: return@withLock Result.failure(
                IllegalStateException(mutableState.value.error ?: "ZeroTier is unavailable")
            )
            try {
                val result = current.join(id)
                if (result != ResultCode.RESULT_OK && result != ResultCode.RESULT_OK_IGNORED) {
                    return@withLock Result.failure(IllegalStateException("Join failed: $result"))
                }
                joined.add(id)
                disabled.remove(id)
                persistNetworks()
                refreshSnapshot(current)
                Result.success(Unit)
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    /** Called by the VPN service so node UDP traffic is protected from Rethink's TUN. */
    fun attachUnderlay(protect: (DatagramSocket) -> Boolean, network: Network?) {
        val error = packetAdapter.attachUnderlay(protect, network?.let(::listOf).orEmpty())
        mutableState.value = mutableState.value.copy(transportError = error)
    }

    fun attachUnderlays(protect: (DatagramSocket) -> Boolean, networks: List<Network>) {
        val error = packetAdapter.attachUnderlay(protect, networks)
        mutableState.value = mutableState.value.copy(transportError = error)
    }

    fun detachUnderlay() {
        packetAdapter.detachUnderlay()
        mutableState.value = mutableState.value.copy(transportError = null)
    }

    fun setTransportSettings(settings: Map<String, Boolean>) {
        val current = mutableState.value
        val allowMobileData = settings[SETTING_ALLOW_MOBILE_DATA] ?: current.allowMobileData
        val allowMeteredWifi = settings[SETTING_ALLOW_METERED_WIFI] ?: current.allowMeteredWifi
        val allowSecondaryPort = settings[SETTING_ALLOW_SECONDARY_PORT] ?: current.allowSecondaryPort
        val mobileHotStandby = settings[SETTING_MOBILE_HOT_STANDBY] ?: current.mobileHotStandby
        preferences.edit()
            .putBoolean(KEY_ALLOW_MOBILE_DATA, allowMobileData)
            .putBoolean(KEY_ALLOW_METERED_WIFI, allowMeteredWifi)
            .putBoolean(KEY_ALLOW_SECONDARY_PORT, allowSecondaryPort)
            .putBoolean(KEY_MOBILE_HOT_STANDBY, mobileHotStandby)
            .apply()
        packetAdapter.setSecondaryPortEnabled(allowSecondaryPort)
        mutableState.value = current.copy(
            allowMobileData = allowMobileData,
            allowMeteredWifi = allowMeteredWifi,
            allowSecondaryPort = allowSecondaryPort,
            mobileHotStandby = mobileHotStandby
        )
    }

    fun attachTunnel(tunnel: ZeroTierTunnelApi?) = packetAdapter.attachTunnel(tunnel)

    /** Token for clients running locally on this device against the loopback-only control endpoint. */
    fun controlAuthToken(): String = controlToken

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

    private fun ensureControlServer() {
        try {
            controlServer.start()
            if (mutableState.value.controlError != null) {
                mutableState.value = mutableState.value.copy(controlError = null)
            }
        } catch (e: Exception) {
            mutableState.value = mutableState.value.copy(
                controlError = e.message ?: "Unable to start the local ZeroTier CLI endpoint"
            )
        }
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

    private fun controlSnapshot(): ZeroTierControlSnapshot {
        val current = mutableState.value
        val transportDiagnostics = packetAdapter.transportDiagnostics().copy(attachError = current.transportError)
        return ZeroTierControlSnapshot(
            address = current.hostId,
            online = current.online,
            version = node?.getVersion()?.let {
                "${it.major}.${it.minor}.${it.revision}"
            } ?: "unknown",
            primaryPort = packetAdapter.boundPorts().getOrElse(0) { 0 },
            secondaryPort = packetAdapter.boundPorts().getOrElse(1) { 0 },
            tertiaryPort = packetAdapter.boundPorts().getOrElse(2) { 0 },
            allowMobileData = current.allowMobileData,
            allowMeteredWifi = current.allowMeteredWifi,
            allowSecondaryPort = current.allowSecondaryPort,
            mobileHotStandby = current.mobileHotStandby,
            transportDiagnostics = transportDiagnostics,
            publicIdentity = current.publicIdentity,
            peers = current.controlPeers,
            moons = current.controlMoons,
            networks = current.networks.filter { it.enabled }.map { network ->
                val networkId = parseNetworkId(network.networkId)
                ZeroTierControlNetwork(
                    networkId = network.networkId,
                    mac = network.mac,
                    name = network.name,
                    status = network.configurationStatus.uppercase().replace(' ', '_'),
                    type = network.type.uppercase(),
                    mtu = network.mtu,
                    dhcp = network.dhcp,
                    bridge = network.bridge,
                    broadcastEnabled = network.broadcastEnabled,
                    portError = network.portError,
                    netconfRevision = network.netconfRevision,
                    portDeviceName = network.portDeviceName,
                    allowManaged = network.settings.allowManaged,
                    allowGlobal = network.settings.allowGlobal,
                    allowDefault = network.settings.allowDefault,
                    allowDNS = network.settings.allowDNS,
                    assignedAddresses = network.assignedAddresses,
                    routes = network.routes.map { parseControlRoute(it) },
                    dnsDomain = network.dnsDomain,
                    dnsServers = network.dnsServers,
                    ssoEnabled = network.ssoEnabled,
                    authenticationURL = network.authenticationURL,
                    authenticationExpiryTime = network.authenticationExpiryTime,
                    multicastSubscriptions = networkId?.let { id ->
                        synchronized(activeMulticast) {
                            activeMulticast[id].orEmpty().map { subscription ->
                                ZeroTierControlMulticastSubscription(
                                    AndroidZeroTierPacketAdapter.macAddress(subscription.mac), subscription.adi
                                )
                            }
                        }
                    }.orEmpty()
                )
            }
        )
    }

    private fun parseControlRoute(value: String): ZeroTierControlRoute {
        val metricSeparator = value.lastIndexOf('@')
        val metric = if (metricSeparator >= 0) value.substring(metricSeparator + 1).toIntOrNull() ?: 0 else 0
        val route = if (metricSeparator >= 0) value.substring(0, metricSeparator) else value
        val gatewaySeparator = route.indexOf('=')
        return if (gatewaySeparator >= 0) {
            ZeroTierControlRoute(
                target = route.substring(0, gatewaySeparator),
                via = route.substring(gatewaySeparator + 1),
                metric = metric
            )
        } else {
            ZeroTierControlRoute(target = route, metric = metric)
        }
    }

    suspend fun setNetworkEnabled(networkId: String, enabled: Boolean): Result<Unit> =
        if (enabled) join(networkId) else removeMembership(networkId, remember = true)

    suspend fun leave(networkId: String): Result<Unit> = removeMembership(networkId, remember = false)

    private suspend fun updateNetworkSettings(
        networkId: String,
        updates: Map<String, Boolean>
    ): Result<Unit> {
        val id = parseNetworkId(networkId)
            ?: return Result.failure(IllegalArgumentException("Invalid network ID"))
        start()
        return mutex.withLock {
            val current = node ?: return@withLock Result.failure(
                IllegalStateException(mutableState.value.error ?: "ZeroTier is unavailable")
            )
            if (id !in joined) return@withLock Result.failure(
                IllegalArgumentException("Network is not joined")
            )
            val canonicalId = formatNetworkId(id)
            val oldSettings = networkSettings(canonicalId)
            val newSettings = oldSettings.copy(
                allowManaged = updates["allowManaged"] ?: oldSettings.allowManaged,
                allowGlobal = updates["allowGlobal"] ?: oldSettings.allowGlobal,
                allowDefault = updates["allowDefault"] ?: oldSettings.allowDefault,
                allowDNS = updates["allowDNS"] ?: oldSettings.allowDNS
            )
            val editor = preferences.edit()
            for ((setting, value) in newSettings.asMap()) {
                editor.putBoolean(networkSettingKey(canonicalId, setting), value)
            }
            if (!editor.commit()) return@withLock Result.failure(
                IllegalStateException("Unable to persist ZeroTier network settings")
            )
            applyNetworkRouteFilter(current, id, newSettings)
            refreshSnapshot(current)
            Result.success(Unit)
        }
    }

    private fun networkSettings(networkId: String): ZeroTierNetworkSettings = ZeroTierNetworkSettings(
        allowManaged = preferences.getBoolean(networkSettingKey(networkId, "allowManaged"), true),
        allowGlobal = preferences.getBoolean(networkSettingKey(networkId, "allowGlobal"), false),
        allowDefault = preferences.getBoolean(networkSettingKey(networkId, "allowDefault"), false),
        allowDNS = preferences.getBoolean(networkSettingKey(networkId, "allowDNS"), false)
    )

    private fun applyNetworkRouteFilter(current: Node, networkId: Long, settings: ZeroTierNetworkSettings) {
        packetAdapter.setNetworkRouteFilter(networkId) { target ->
            current.isManagedAddressAllowed(
                target,
                settings.allowManaged,
                settings.allowGlobal,
                settings.allowDefault
            )
        }
    }

    private fun ZeroTierNetworkSettings.asMap(): Map<String, Boolean> = mapOf(
        "allowManaged" to allowManaged,
        "allowGlobal" to allowGlobal,
        "allowDefault" to allowDefault,
        "allowDNS" to allowDNS
    )

    private fun networkSettingKey(networkId: String, setting: String) =
        KEY_NETWORK_SETTING_PREFIX + networkId + "_" + setting

    suspend fun orbitMoon(worldId: String, seed: String): Result<Unit> {
        val world = parseHexValue(worldId)
            ?: return Result.failure(IllegalArgumentException("Invalid moon ID"))
        val member = parseHexValue(seed)
            ?: return Result.failure(IllegalArgumentException("Invalid moon seed"))
        start()
        return mutex.withLock {
            val current = node ?: return@withLock Result.failure(
                IllegalStateException(mutableState.value.error ?: "ZeroTier is unavailable")
            )
            try {
                val result = current.orbit(world, member)
                if (result != ResultCode.RESULT_OK && result != ResultCode.RESULT_OK_IGNORED) {
                    return@withLock Result.failure(IllegalStateException("Orbit failed: $result"))
                }
                refreshSnapshot(current)
                Result.success(Unit)
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    suspend fun deorbitMoon(worldId: String): Result<Unit> {
        val world = parseHexValue(worldId)
            ?: return Result.failure(IllegalArgumentException("Invalid moon ID"))
        start()
        return mutex.withLock {
            val current = node ?: return@withLock Result.failure(
                IllegalStateException(mutableState.value.error ?: "ZeroTier is unavailable")
            )
            try {
                val result = current.deorbit(world)
                if (result != ResultCode.RESULT_OK && result != ResultCode.RESULT_OK_IGNORED) {
                    return@withLock Result.failure(IllegalStateException("Deorbit failed: $result"))
                }
                refreshSnapshot(current)
                Result.success(Unit)
            } catch (e: Exception) { Result.failure(e) }
        }
    }

    private suspend fun removeMembership(networkId: String, remember: Boolean): Result<Unit> = mutex.withLock {
        val id = parseNetworkId(networkId)
            ?: return@withLock Result.failure(IllegalArgumentException("Invalid network ID"))
        val current = node ?: return@withLock Result.failure(IllegalStateException("ZeroTier is not running"))
        try {
            if (id in joined) {
                val result = current.leave(id)
                if (result != ResultCode.RESULT_OK && result != ResultCode.RESULT_OK_IGNORED) {
                    return@withLock Result.failure(IllegalStateException("Leave failed: $result"))
                }
            }
            joined.remove(id)
            if (remember) {
                disabled.add(id)
            } else {
                disabled.remove(id)
                preferences.edit().remove(KEY_NETWORK_NAME_PREFIX + formatNetworkId(id)).apply()
            }
            persistNetworks()
            refreshSnapshot(current)
            Result.success(Unit)
        } catch (e: Exception) { Result.failure(e) }
    }

    /** Submit a physical UDP packet received by the packet adapter to the ZeroTier node. */
    suspend fun processWirePacket(localSocket: Long, localPort: Int, remote: InetSocketAddress, packet: ByteArray) =
        mutex.withLock {
            val current = node ?: return@withLock
            current.processWirePacketWithLocalPort(
                System.currentTimeMillis(), localSocket, localPort, remote, packet, longArrayOf(0L)
            )
            refreshSnapshot(current)
        }

    /** Submit a virtual Ethernet frame from Rethink's TUN bridge to the ZeroTier network. */
    suspend fun processVirtualNetworkFrame(
        networkId: Long,
        sourceMac: Long,
        destinationMac: Long,
        etherType: Int,
        vlanId: Int,
        payload: ByteArray
    ) = mutex.withLock {
        val current = node ?: return@withLock
        current.processVirtualNetworkFrame(
            System.currentTimeMillis(), networkId, sourceMac, destinationMac,
            etherType, vlanId, payload, longArrayOf(0L)
        )
        refreshSnapshot(current)
    }

    /** Accept a complete Ethernet frame from Firestack and submit it to the SDK. */
    suspend fun processVirtualEthernetFrame(networkId: String, frame: ByteArray) {
        if (frame.size < 14) return
        val destination = macToLong(frame, 0)
        val source = macToLong(frame, 6)
        var etherType = ((frame[12].toInt() and 0xff) shl 8) or (frame[13].toInt() and 0xff)
        var vlan = 0
        var payloadOffset = 14
        if ((etherType == 0x8100 || etherType == 0x88a8) && frame.size >= 18) {
            vlan = (((frame[14].toInt() and 0xff) shl 8) or (frame[15].toInt() and 0xff)) and 0x0fff
            etherType = ((frame[16].toInt() and 0xff) shl 8) or (frame[17].toInt() and 0xff)
            payloadOffset = 18
        }
        val id = parseNetworkId(networkId) ?: return
        processVirtualNetworkFrame(id, source, destination, etherType, vlan, frame.copyOfRange(payloadOffset, frame.size))
    }

    private fun persistNetworks() {
        check(preferences.edit()
            .putStringSet(KEY_NETWORKS, joined.mapTo(linkedSetOf()) { formatNetworkId(it) })
            .putStringSet(KEY_DISABLED_NETWORKS, disabled.mapTo(linkedSetOf()) { formatNetworkId(it) })
            .commit()) {
            "Unable to persist ZeroTier network membership"
        }
    }

    private fun applyMulticastChanges(current: Node) {
        val changes = synchronized(pendingMulticast) { pendingMulticast.toMap() }
        changes.forEach { (networkId, desired) ->
            val active = synchronized(activeMulticast) { activeMulticast[networkId].orEmpty() }
            (active - desired).forEach { current.multicastUnsubscribe(networkId, it.mac, it.adi) }
            (desired - active).forEach { current.multicastSubscribe(networkId, it.mac, it.adi) }
            synchronized(activeMulticast) { activeMulticast[networkId] = desired }
        }
    }

    private fun refreshSnapshot(current: Node) {
        try {
            val status: NodeStatus = current.status()
            val activeNetworks = zeroTierNetworkStates(joined, current.networkConfigs().orEmpty().asIterable()).map { network ->
                val settings = networkSettings(network.networkId)
                val managedAddresses = network.assignedAddresses.filter { address ->
                    current.isManagedAddressAllowed(
                        address.substringBeforeLast('@'),
                        settings.allowManaged,
                        settings.allowGlobal,
                        settings.allowDefault
                    )
                }
                val routedDestinations = (network.routes + network.assignedAddresses).filter { encoded ->
                    val target = encoded.substringBeforeLast('@').substringBefore('=')
                    current.isManagedAddressAllowed(
                        target,
                        settings.allowManaged,
                        settings.allowGlobal,
                        settings.allowDefault
                    )
                }
                val key = KEY_NETWORK_NAME_PREFIX + network.networkId
                val savedName = preferences.getString(key, "").orEmpty()
                val configured = network.copy(
                    settings = settings,
                    managedAddresses = managedAddresses,
                    routedDestinations = routedDestinations
                )
                if (network.name.isNotBlank()) {
                    if (network.name != savedName) preferences.edit().putString(key, network.name).apply()
                    configured
                } else {
                    configured.copy(name = savedName)
                }
            }
            val peers = current.peers().orEmpty().map { peer ->
                ZeroTierControlPeer(
                    address = formatHostId(peer.address),
                    versionMajor = peer.versionMajor,
                    versionMinor = peer.versionMinor,
                    versionRev = peer.versionRev,
                    latency = peer.latency,
                    role = peer.role.toString(),
                    isBonded = peer.isBonded,
                    bondingPolicyCode = peer.bondingPolicy,
                    numAliveLinks = peer.numAliveLinks,
                    numTotalLinks = peer.numTotalLinks,
                    paths = peer.paths.orEmpty().map { path ->
                        val address = path.address
                        val host = address.hostString
                        val endpoint = if (host.contains(':')) "[$host]:${address.port}" else "$host:${address.port}"
                        ZeroTierControlPeerPath(
                            endpoint,
                            path.lastSend,
                            path.lastReceive,
                            path.isPreferred,
                            path.trustedPathId,
                            active = !path.isExpired,
                            expired = path.isExpired,
                            localSocket = path.localSocket,
                            localPort = path.localPort,
                            interfaceName = path.interfaceName,
                            latencyMean = path.latencyMean.takeIf(Float::isFinite) ?: 0f,
                            latencyVariance = path.latencyVariance.takeIf(Float::isFinite) ?: 0f,
                            packetLossRatio = path.packetLossRatio.takeIf(Float::isFinite) ?: 0f,
                            packetErrorRatio = path.packetErrorRatio.takeIf(Float::isFinite) ?: 0f,
                            assignedFlowCount = path.assignedFlowCount,
                            bonded = path.isBonded,
                            eligible = path.isEligible,
                            linkSpeed = path.linkSpeed,
                            relativeQuality = path.relativeQuality.takeIf(Float::isFinite) ?: 0f
                        )
                    }
                )
            }
            val moonsArray = JSONArray(current.moonsJson())
            val moons = (0 until moonsArray.length()).mapNotNull { index ->
                val moon = moonsArray.optJSONObject(index) ?: return@mapNotNull null
                val id = moon.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                ZeroTierControlMoon(id, moon.optBoolean("waiting", false), moon.toString())
            }
            val networks = (activeNetworks + disabled.map {
                val id = formatNetworkId(it)
                ZeroTierNetworkState(
                    id,
                    configurationStatus = "Disabled",
                    name = preferences.getString(KEY_NETWORK_NAME_PREFIX + id, "").orEmpty(),
                    enabled = false
                )
            }).sortedBy { it.networkId }
            val updated = zeroTierState(
                status,
                networks,
                controlPeers = peers,
                controlMoons = moons,
                transportError = mutableState.value.transportError,
                controlError = mutableState.value.controlError,
                allowMobileData = mutableState.value.allowMobileData,
                allowMeteredWifi = mutableState.value.allowMeteredWifi,
                allowSecondaryPort = mutableState.value.allowSecondaryPort,
                mobileHotStandby = mutableState.value.mobileHotStandby
            )
            if (updated != mutableState.value) mutableState.value = updated
        } catch (e: Exception) {
            mutableState.value = mutableState.value.copy(error = e.message ?: "Unable to read ZeroTier status")
        }
    }

    companion object {
        private const val KEY_NETWORKS = "joined_network_ids"
        private const val KEY_DISABLED_NETWORKS = "disabled_network_ids"
        private const val KEY_NETWORK_NAME_PREFIX = "network_name_"
        private const val KEY_NETWORK_SETTING_PREFIX = "network_setting_"
        private const val KEY_CONTROL_TOKEN = "cli_control_token"
        private const val KEY_ALLOW_MOBILE_DATA = "allow_mobile_data"
        private const val KEY_ALLOW_METERED_WIFI = "allow_metered_wifi"
        private const val KEY_ALLOW_SECONDARY_PORT = "allow_secondary_port"
        private const val KEY_MOBILE_HOT_STANDBY = "mobile_hot_standby"
        const val SETTING_ALLOW_MOBILE_DATA = "allowMobileData"
        const val SETTING_ALLOW_METERED_WIFI = "allowMeteredWifi"
        const val SETTING_ALLOW_SECONDARY_PORT = "allowSecondaryPort"
        const val SETTING_MOBILE_HOT_STANDBY = "mobileHotStandby"
        fun parseNetworkId(value: String): Long? {
            val clean = value.trim().removePrefix("0x").removePrefix("0X")
            if (!clean.matches(Regex("[0-9a-fA-F]{16}"))) return null
            return clean.toULongOrNull(16)?.toLong()
        }
        private fun parseHexValue(value: String): Long? {
            val clean = value.trim().removePrefix("0x").removePrefix("0X")
            if (!clean.matches(Regex("[0-9a-fA-F]{1,16}"))) return null
            return clean.toULongOrNull(16)?.toLong()
        }
        fun formatNetworkId(value: Long): String = value.toULong().toString(16).padStart(16, '0')
        fun formatHostId(value: Long): String = (value and 0xffffffffffL).toString(16).padStart(10, '0')

        /** Rebuild per-network address-resolution memberships from persisted SDK config. */
        internal fun multicastSubscriptions(
            configurations: Iterable<VirtualNetworkConfig>
        ): Map<Long, Set<ZeroTierMulticastSubscription>> = configurations.associate { config ->
            config.nwid to resolutionGroups(config)
        }

        private fun resolutionGroups(config: VirtualNetworkConfig?): Set<ZeroTierMulticastSubscription> =
            if (config?.status == VirtualNetworkStatus.NETWORK_STATUS_OK) {
                config.assignedAddresses.orEmpty().mapNotNull(::resolutionGroup).toSet()
            } else {
                emptySet()
            }

        /** Build ZeroTier's address-resolution subscription for one SDK-assigned IP. */
        internal fun resolutionGroup(address: InetSocketAddress): ZeroTierMulticastSubscription? {
            val bytes = address.address?.address ?: return null
            return when {
                address.address is Inet4Address && bytes.size == 4 -> ZeroTierMulticastSubscription(
                    0xffffffffffffL,
                    ((bytes[0].toLong() and 0xff) shl 24) or
                        ((bytes[1].toLong() and 0xff) shl 16) or
                        ((bytes[2].toLong() and 0xff) shl 8) or (bytes[3].toLong() and 0xff)
                )
                address.address is Inet6Address && bytes.size == 16 -> ZeroTierMulticastSubscription(
                    0x3333ff000000L or ((bytes[13].toLong() and 0xff) shl 16) or
                        ((bytes[14].toLong() and 0xff) shl 8) or (bytes[15].toLong() and 0xff), 0
                )
                else -> null
            }
        }

        private fun macToLong(bytes: ByteArray, offset: Int): Long {
            var result = 0L
            for (i in 0 until 6) result = (result shl 8) or (bytes[offset + i].toLong() and 0xff)
            return result
        }

        /** The SDK stores a CIDR prefix in InetSocketAddress.port for assigned addresses/routes. */
        fun socketCidr(address: InetSocketAddress): String {
            val host = address.address?.hostAddress ?: address.hostString
            val prefix = if ((host == "0.0.0.0" || host == "::" || host == "0:0:0:0:0:0:0:0") && address.port == 0) {
                0
            } else {
                address.port
            }
            return "$host/$prefix"
        }
    }
}

/** Safe file-backed implementation of the SDK's opaque object store. */
internal class ZeroTierDataStore(private val root: File) {
    @Synchronized fun get(name: String, buffer: ByteArray): Long = try {
        val file = resolve(name) ?: return -2
        if (!file.isFile) return -1
        file.inputStream().use { input ->
            var total = 0
            while (total < buffer.size) {
                val count = input.read(buffer, total, buffer.size - total)
                if (count < 0) break
                if (count == 0) continue
                total += count
            }
            total.toLong()
        }
    } catch (_: Exception) { -2 }

    @Synchronized fun put(name: String, buffer: ByteArray, secure: Boolean): Int = try {
        val target = resolve(name) ?: return -2
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        temp.writeBytes(buffer)
        if (secure) temp.setReadable(false, false).also { temp.setReadable(true, true) }
        if (secure) temp.setWritable(false, false).also { temp.setWritable(true, true) }
        if (!temp.renameTo(target)) { temp.delete(); return -2 }
        0
    } catch (e: Exception) { e.printStackTrace(); -2 }

    @Synchronized fun delete(name: String): Int = try {
        val file = resolve(name) ?: return -2
        if (!file.exists() || file.delete()) 0 else -2
    } catch (_: Exception) { -2 }

    private fun resolve(name: String): File? {
        if (name.isBlank() || name.contains('\\') || name.split('/').any { it == ".." || it.isBlank() }) return null
        val base = root.canonicalFile
        val target = File(base, name).canonicalFile
        return target.takeIf { it.path.startsWith(base.path + File.separator) }
    }
}
