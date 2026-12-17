/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.zerotier

import android.net.Network
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkConfigOperation
import com.zerotier.sdk.VirtualNetworkStatus
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Joins the ZeroTier SDK's packet callbacks to Android UDP and Firestack's per-network TUN NICs. */
class AndroidZeroTierPacketAdapter(
    allowSecondaryPort: Boolean = true,
    secondaryPort: Int = 0
) : ZeroTierPacketAdapter {
    private val transport = ZeroTierUdpTransport(allowSecondaryPort, secondaryPort)
    private val configs = ConcurrentHashMap<Long, VirtualNetworkConfig>()
    private val routeFilters = ConcurrentHashMap<Long, (String) -> Boolean>()
    private val downNetworks = ConcurrentHashMap.newKeySet<Long>()
    private val configuredNetworks = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var tunnel: ZeroTierTunnelApi? = null
    @Volatile private var frameReceiver: ((String, ByteArray) -> Unit)? = null

    override fun setWirePacketReceiver(receiver: ZeroTierWirePacketReceiver) {
        transport.setReceiver(receiver)
    }

    override fun setVirtualFrameReceiver(receiver: (String, ByteArray) -> Unit) {
        frameReceiver = receiver
        configureAll()
    }

    override fun attachUnderlay(protect: (DatagramSocket) -> Boolean, networks: List<Network>): String? {
        return transport.attach(protect, networks)
    }

    override fun detachUnderlay() {
        transport.detach()
    }

    override fun attachTunnel(tunnel: ZeroTierTunnelApi?) {
        val previous = this.tunnel
        this.tunnel = tunnel
        if (tunnel == null) {
            configs.keys.forEach { previous?.clearZeroTier(ZeroTierManager.formatNetworkId(it)) }
            configuredNetworks.toList().forEach(configuredNetworks::remove)
        } else {
            configureAll()
        }
    }

    override fun isNetworkConfigured(networkId: String): Boolean = networkId in configuredNetworks

    override fun sendWirePacket(localSocket: Long, remote: InetSocketAddress, packet: ByteArray): Int =
        transport.send(localSocket, remote, packet)

    override fun localPort(): Int = transport.localPort

    override fun boundPorts(): IntArray = transport.boundPorts

    override fun portsForSocket(localSocket: Long): IntArray = transport.portsForSocket(localSocket)

    override fun transportDiagnostics(): ZeroTierTransportDiagnostics = transport.diagnostics()

    override fun setSecondaryPortEnabled(enabled: Boolean) {
        transport.allowSecondaryPort = enabled
    }

    override fun setNetworkRouteFilter(networkId: Long, allowed: ((String) -> Boolean)?) {
        if (allowed == null) routeFilters.remove(networkId) else routeFilters[networkId] = allowed
        configure(networkId, configs[networkId])
    }

    override fun receiveVirtualFrame(
        networkId: Long,
        sourceMac: Long,
        destinationMac: Long,
        etherType: Long,
        vlanId: Long,
        payload: ByteArray
    ): Int {
        val id = ZeroTierManager.formatNetworkId(networkId)
        val frame = ethernetFrame(destinationMac, sourceMac, etherType.toInt(), vlanId.toInt(), payload)
        return try {
            if (tunnel?.injectZeroTierFrame(id, frame) == true) 0 else -1
        } catch (_: Exception) { -1 }
    }

    override fun onNetworkConfiguration(
        networkId: Long,
        operation: VirtualNetworkConfigOperation,
        config: VirtualNetworkConfig?
    ): Int {
        val id = ZeroTierManager.formatNetworkId(networkId)
        return try {
            when (operation) {
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DESTROY -> {
                    configs.remove(networkId)
                    routeFilters.remove(networkId)
                    downNetworks.remove(networkId)
                    configuredNetworks.remove(id)
                    tunnel?.clearZeroTier(id)
                    0
                }
                VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_DOWN -> {
                    downNetworks.add(networkId)
                    configuredNetworks.remove(id)
                    tunnel?.clearZeroTier(id)
                    0
                }
                else -> {
                    downNetworks.remove(networkId)
                    if (config != null) configs[networkId] = config
                    configure(networkId, config ?: configs[networkId])
                    0
                }
            }
        } catch (_: Exception) { -1 }
    }

    private fun configureAll() {
        configs.forEach { (networkId, config) ->
            if (networkId !in downNetworks) configure(networkId, config)
        }
    }

    private fun configure(networkId: Long, config: VirtualNetworkConfig?): Boolean {
        val currentTunnel = tunnel
        val currentConfig = config
        val id = ZeroTierManager.formatNetworkId(networkId)
        if (currentTunnel == null || currentConfig == null) {
            configuredNetworks.remove(id)
            return false
        }
        if (currentConfig.status != VirtualNetworkStatus.NETWORK_STATUS_OK) {
            currentTunnel.clearZeroTier(id)
            configuredNetworks.remove(id)
            return false
        }
        val addresses = currentConfig.assignedAddresses.orEmpty().map(ZeroTierManager::socketCidr)
            .filter { routeFilters[networkId]?.invoke(it) != false }
            .joinToString(",")
        val routes = currentConfig.routes.orEmpty().mapNotNull { route ->
            val target = route.target?.let { ZeroTierManager.socketCidr(it) } ?: return@mapNotNull null
            if (routeFilters[networkId]?.invoke(target) == false) return@mapNotNull null
            val gateway = route.via?.address?.hostAddress
            val spec = if (gateway.isNullOrBlank()) target else "$target=$gateway"
            "$spec@${route.metric}"
        }.joinToString(",")
        val configured = currentTunnel.configureZeroTier(
            id,
            macAddress(currentConfig.mac),
            addresses,
            routes
        ) { nwid, frame -> frameReceiver?.invoke(nwid, frame) }
        if (configured) configuredNetworks.add(id) else configuredNetworks.remove(id)
        return configured
    }

    companion object {
        fun ethernetFrame(destinationMac: Long, sourceMac: Long, etherType: Int, vlanId: Int,
                          payload: ByteArray): ByteArray {
            val tagged = vlanId in 1..4094
            val headerLength = if (tagged) 18 else 14
            val frame = ByteArray(headerLength + payload.size)
            writeMac(frame, 0, destinationMac)
            writeMac(frame, 6, sourceMac)
            if (tagged) {
                frame[12] = 0x81.toByte()
                frame[13] = 0x00
                frame[14] = ((vlanId shr 8) and 0x0f).toByte()
                frame[15] = (vlanId and 0xff).toByte()
                frame[16] = ((etherType shr 8) and 0xff).toByte()
                frame[17] = (etherType and 0xff).toByte()
            } else {
                frame[12] = ((etherType shr 8) and 0xff).toByte()
                frame[13] = (etherType and 0xff).toByte()
            }
            payload.copyInto(frame, headerLength)
            return frame
        }

        fun macAddress(mac: Long): String = (5 downTo 0).joinToString(":") { shift ->
            "%02x".format((mac ushr (shift * 8)) and 0xff)
        }

        private fun writeMac(out: ByteArray, offset: Int, mac: Long) {
            for (i in 0 until 6) out[offset + i] = (mac ushr ((5 - i) * 8)).toByte()
        }
    }
}

/** Protected physical datagram sockets matching OneService's primary and randomized secondary ports. */
internal class ZeroTierUdpTransport(
    @Volatile var allowSecondaryPort: Boolean = true,
    private val configuredSecondaryPort: Int = 0
) {
    private val lock = Any()
    @Volatile private var sockets: Map<Int, DatagramSocket> = emptyMap()
    @Volatile private var receiver: ZeroTierWirePacketReceiver? = null
    @Volatile private var underlayNetworks: List<String> = emptyList()
    private val udpSendAttempts = AtomicLong()
    private val udpSendAccepted = AtomicLong()
    private val udpReceived = AtomicLong()
    private val udpSendErrors = AtomicLong()
    private val udpReceiveErrors = AtomicLong()
    private val lastUdpError = AtomicReference<String?>(null)
    private val lastUdpAcceptedTo = AtomicReference<String?>(null)

    fun diagnostics() = ZeroTierTransportDiagnostics(
        underlayNetworks = underlayNetworks,
        udpSendAttempts = udpSendAttempts.get(),
        udpSendAccepted = udpSendAccepted.get(),
        udpReceived = udpReceived.get(),
        udpSendErrors = udpSendErrors.get(),
        udpReceiveErrors = udpReceiveErrors.get(),
        lastUdpError = lastUdpError.get(),
        lastUdpAcceptedTo = lastUdpAcceptedTo.get()
    )

    val localPort: Int
        get() = boundPorts.firstOrNull() ?: 0

    val boundPorts: IntArray
        get() = sockets.keys.sorted().toIntArray()

    fun portsForSocket(localSocket: Long): IntArray {
        val bound = sockets
        return if (bound.containsKey(localSocket.toInt())) intArrayOf(localSocket.toInt()) else bound.keys.sorted().toIntArray()
    }

    fun setReceiver(receiver: ZeroTierWirePacketReceiver) {
        this.receiver = receiver
    }

    fun attach(protect: (DatagramSocket) -> Boolean, networks: List<Network>): String? = synchronized(lock) {
        closeLocked()
        val opened = linkedMapOf<Int, DatagramSocket>()
        underlayNetworks = networks.map { it.toString() }
        try {
            val primaryNetwork = networks.firstOrNull()
            val primary = bindSocket(9993, protect, primaryNetwork)
            opened[primary.localPort] = primary
            if (allowSecondaryPort) {
                runCatching { bindSecondary(protect, primaryNetwork, opened.keys) }
                    .getOrNull()?.let { opened[it.localPort] = it }
            }
            networks.drop(1).forEach { network ->
                bindRandomSecondary(protect, network, opened.keys)
                    .also { opened[it.localPort] = it }
            }
            sockets = opened.toSortedMap()
            opened.forEach { (port, bound) ->
                Thread({ receiveLoop(bound, port.toLong()) }, "ZeroTier-UDP-recv-$port")
                    .apply { isDaemon = true; start() }
            }
            null
        } catch (e: Exception) {
            opened.values.forEach(DatagramSocket::close)
            e.message ?: "Unable to start ZeroTier UDP underlay"
        }
    }

    fun detach() = synchronized(lock) {
        closeLocked()
        underlayNetworks = emptyList()
    }

    fun send(localSocket: Long, remote: InetSocketAddress, payload: ByteArray): Int {
        udpSendAttempts.incrementAndGet()
        val bound = sockets
        if (bound.isEmpty()) {
            udpSendErrors.incrementAndGet()
            lastUdpError.set("No ZeroTier UDP sockets are bound")
            return -1
        }
        val selected = bound[localSocket.toInt()]?.let(::listOf) ?: bound.values.toList()
        var sent = false
        selected.forEach { current ->
            try {
                current.send(DatagramPacket(payload, payload.size, remote))
                sent = true
            } catch (e: Exception) {
                lastUdpError.set("${remote.hostString}:${remote.port}: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        if (!sent) {
            udpSendErrors.incrementAndGet()
            return -1
        }
        udpSendAccepted.incrementAndGet()
        lastUdpAcceptedTo.set("${remote.hostString}:${remote.port}")
        return 0
    }

    private fun bindSocket(port: Int, protect: (DatagramSocket) -> Boolean, network: Network?): DatagramSocket {
        val candidate = DatagramSocket(null)
        try {
            if (!protect(candidate)) throw SocketException("VpnService refused to protect ZeroTier socket")
            network?.bindSocket(candidate)
            candidate.bind(InetSocketAddress(port))
            return candidate
        } catch (e: Exception) {
            candidate.close()
            throw e
        }
    }

    private fun bindRandomSecondary(
        protect: (DatagramSocket) -> Boolean,
        network: Network?,
        excludedPorts: Set<Int>
    ): DatagramSocket {
        val start = 20000 + java.security.SecureRandom().nextInt(45500)
        for (attempt in 0..1000) {
            val port = 20000 + ((start - 20000 + attempt) % 45500)
            if (port in excludedPorts) continue
            try {
                return bindSocket(port, protect, network)
            } catch (_: java.net.BindException) { }
        }
        throw SocketException("Unable to bind ZeroTier secondary UDP port")
    }

    private fun bindSecondary(
        protect: (DatagramSocket) -> Boolean,
        network: Network?,
        excludedPorts: Set<Int>
    ): DatagramSocket {
        if (configuredSecondaryPort == 0) return bindRandomSecondary(protect, network, excludedPorts)
        require(configuredSecondaryPort in 1..65535) { "Invalid ZeroTier secondary UDP port" }
        require(configuredSecondaryPort !in excludedPorts) { "ZeroTier UDP ports must be distinct" }
        return bindSocket(configuredSecondaryPort, protect, network)
    }

    private fun receiveLoop(bound: DatagramSocket, socketId: Long) {
        val buffer = ByteArray(65535)
        while (!bound.isClosed) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                bound.receive(packet)
                udpReceived.incrementAndGet()
                receiver?.onWirePacket(
                    socketId,
                    bound.localPort,
                    InetSocketAddress(packet.address, packet.port),
                    packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
                )
            } catch (_: SocketException) {
                if (!bound.isClosed) continue
                return
            } catch (e: Exception) {
                if (bound.isClosed) return
                udpReceiveErrors.incrementAndGet()
                lastUdpError.set(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun closeLocked() {
        sockets.values.forEach(DatagramSocket::close)
        sockets = emptyMap()
    }
}
