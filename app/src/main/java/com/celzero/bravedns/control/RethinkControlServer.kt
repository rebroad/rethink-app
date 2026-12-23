/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import com.celzero.bravedns.BuildConfig
import com.celzero.bravedns.zerotier.ZeroTierTransportDiagnostics
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor

/**
 * Loopback-only Rethink control API with compatibility for upstream zerotier-cli.
 * The owner supplies current state and join/leave operations; this class owns no VPN or node
 * lifecycle and can therefore be tested independently with fakes.
 */
class RethinkControlServer(
    token: String,
    private val snapshot: () -> RethinkControlSnapshot,
    private val join: (String) -> Unit,
    private val leave: (String) -> Unit,
    port: Int = DEFAULT_PORT,
    private val setNetworkSettings: ((String, Map<String, Boolean>) -> Unit)? = null,
    private val orbit: (String, String) -> Unit = { _, _ -> },
    private val deorbit: (String) -> Unit = {},
    private val lookupOverlay: ((String, String) -> String)? = null,
    private val stats: (() -> String?)? = null,
    private val bondPeerJson: ((String) -> String?)? = null,
    private val rotateBond: ((String) -> Boolean)? = null,
    private val setBondMtu: ((Int, String, String) -> Boolean)? = null,
    private val setTransportSettings: ((Map<String, Boolean>) -> Unit)? = null,
    private val getRethinkMode: (() -> String)? = null,
    private val setRethinkMode: ((String) -> String)? = null,
    private val getInternetProtocol: (() -> String)? = null,
    private val setInternetProtocol: ((String) -> String)? = null,
    private val getProxyLockdown: (() -> Boolean)? = null,
    private val setProxyLockdown: ((Boolean) -> Boolean)? = null,
    private val getLocalLogging: (() -> Boolean)? = null,
    private val setLocalLogging: ((Boolean) -> Boolean)? = null,
    private val getPcapMode: (() -> String)? = null,
    private val setPcapMode: ((String) -> Boolean)? = null,
    private val getAppFirewallPolicy: ((String) -> String?)? = null,
    private val setAppNetworkPolicy: ((String, String) -> String?)? = null,
    private val getConnectionLogs: ((String?, Boolean?, Int) -> String)? = null,
    private val setNetworkEnabled: ((String, Boolean) -> Unit)? = null,
    private val getGoLogLevel: (() -> Int)? = null,
    private val setGoLogLevel: ((Int) -> Int)? = null,
    private val getConsoleLogs: ((String?, Int, Int) -> String)? = null,
    private val getVpnStatus: (() -> String)? = null,
    private val startVpn: (() -> String?)? = null,
    private val stopVpn: (() -> String?)? = null,
    private val rethinkVersion: String = BuildConfig.VERSION_NAME,
    private val rethinkCommit: String = BuildConfig.SOURCE_COMMIT,
    private val setAppFirewallPolicy: ((String, String) -> String?)? = null,
    private val isCaptivePortalDetected: (() -> Boolean)? = null
) : AutoCloseable {
    private val expectedToken = token.toByteArray(StandardCharsets.UTF_8)
    private val requestedPort = port
    private val running = AtomicBoolean(false)
    private val vpnActionInFlight = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var requestWorkers: ThreadPoolExecutor? = null

    init {
        require(token.isNotEmpty()) { "Rethink control token must not be empty" }
        require(port in 0..65535) { "Port must be between 0 and 65535" }
    }

    /** Actual port after start; useful for port 0 test instances. */
    val localPort: Int
        get() = serverSocket?.localPort ?: requestedPort

    @Synchronized
    fun start() {
        if (running.get()) return
        val socket = ServerSocket()
        try {
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), requestedPort), 16)
        } catch (error: Exception) {
            try { socket.close() } catch (_: IOException) { }
            throw error
        }
        serverSocket = socket
        running.set(true)
        requestWorkers = ThreadPoolExecutor(
            REQUEST_WORKER_COUNT,
            REQUEST_WORKER_COUNT,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(REQUEST_QUEUE_CAPACITY),
            { runnable -> Thread(runnable, "rethink-control-request").apply { isDaemon = true } },
            ThreadPoolExecutor.AbortPolicy()
        )
        worker = Thread({ acceptLoop(socket) }, "rethink-control-http").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun stop() {
        if (!running.getAndSet(false)) return
        try { serverSocket?.close() } catch (_: IOException) { }
        serverSocket = null
        requestWorkers?.shutdown()
        requestWorkers = null
        worker?.interrupt()
        worker = null
    }

    override fun close() = stop()

    private fun acceptLoop(listener: ServerSocket) {
        while (running.get() && serverSocket === listener) {
            try {
                val client = listener.accept()
                if (!client.inetAddress.isLoopbackAddress) {
                    client.close()
                    continue
                }
                try {
                    requestWorkers?.execute { client.use { handle(it) } } ?: client.close()
                } catch (_: RejectedExecutionException) {
                    client.close()
                }
            } catch (_: IOException) {
                if (running.get() && serverSocket === listener) continue
                return
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = IO_TIMEOUT_MILLIS
            val input = BufferedInputStream(socket.getInputStream())
            val requestLine = readLine(input, MAX_LINE_BYTES) ?: return
            val request = requestLine.split(' ')
            if (request.size != 3 || !request[2].startsWith("HTTP/1.")) {
                respond(socket, 400, "Bad Request", "{\"error\":\"bad request\"}")
                return
            }
            val headers = LinkedHashMap<String, String>()
            var headerBytes = 0
            while (true) {
                val line = readLine(input, MAX_LINE_BYTES) ?: throw IOException("Incomplete headers")
                headerBytes += line.length
                if (headerBytes > MAX_HEADER_BYTES) throw RequestTooLarge()
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon <= 0) {
                    respond(socket, 400, "Bad Request", "{\"error\":\"bad header\"}")
                    return
                }
                headers[line.substring(0, colon).trim().lowercase(Locale.ROOT)] = line.substring(colon + 1).trim()
            }
            val suppliedToken = headers[AUTH_HEADER.lowercase(Locale.ROOT)]
                ?.toByteArray(StandardCharsets.UTF_8) ?: byteArrayOf()
            if (!MessageDigest.isEqual(expectedToken, suppliedToken)) {
                respond(socket, 401, "Unauthorized", "{\"error\":\"unauthorized\"}")
                return
            }
            if (headers.containsKey("transfer-encoding")) {
                respond(socket, 400, "Bad Request", "{\"error\":\"transfer encoding unsupported\"}")
                return
            }
            val contentLength = headers["content-length"]
            val bodyLength = if (contentLength == null) 0 else contentLength.toIntOrNull()
                ?: throw IOException("Invalid content length")
            if (bodyLength < 0 || bodyLength > MAX_BODY_BYTES) throw RequestTooLarge()
            val body = readBody(input, bodyLength)
            dispatch(request[0].uppercase(Locale.ROOT), request[1], body, socket)
        } catch (_: RequestTooLarge) {
            respond(socket, 413, "Payload Too Large", "{\"error\":\"request too large\"}")
        } catch (error: IllegalArgumentException) {
            try {
                respond(socket, 400, "Bad Request", "{\"error\":${quote(error.message ?: "invalid request")}}")
            } catch (_: Exception) { }
        } catch (_: IOException) {
            try { respond(socket, 400, "Bad Request", "{\"error\":\"bad request\"}") } catch (_: Exception) { }
        } catch (_: Exception) {
            try { respond(socket, 500, "Internal Server Error", "{\"error\":\"internal server error\"}") } catch (_: Exception) { }
        }
    }

    private fun dispatch(method: String, rawPath: String, body: String, socket: Socket) {
        val path = rawPath.substringBefore('?')
        if (path == "/rethink/logs") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val read = getConnectionLogs
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"connection logs are unavailable\"}")
            val params = rawPath.substringAfter('?', "").split('&').filter(String::isNotEmpty).associate {
                val key = URLDecoder.decode(it.substringBefore('='), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(it.substringAfter('=', ""), StandardCharsets.UTF_8.name())
                key to value
            }
            if (params.keys.any { it !in setOf("package", "blocked", "limit") }) {
                return respond(socket, 400, "Bad Request", "{\"error\":\"unsupported logs query parameter\"}")
            }
            val packageName = params["package"]
            if (packageName != null && !PACKAGE_NAME.matches(packageName)) {
                return respond(socket, 400, "Bad Request", "{\"error\":\"invalid package name\"}")
            }
            val blocked = when (params["blocked"]) {
                null, "any" -> null
                "true" -> true
                "false" -> false
                else -> return respond(socket, 400, "Bad Request", "{\"error\":\"blocked must be any, true, or false\"}")
            }
            val limit = params["limit"]?.toIntOrNull() ?: if (params.containsKey("limit")) 0 else 50
            if (limit !in 1..200) return respond(socket, 400, "Bad Request", "{\"error\":\"limit must be between 1 and 200\"}")
            respond(socket, 200, "OK", read(packageName, blocked, limit))
            return
        }
        if (path == "/rethink/version") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            respond(
                socket,
                200,
                "OK",
                "{\"app\":\"Rethink\",\"version\":${quote(rethinkVersion)},\"commit\":${quote(rethinkCommit)}}"
            )
            return
        }
        if (path == "/rethink/captive-portal") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val detected = isCaptivePortalDetected
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"captive portal status is unavailable\"}")
            respond(socket, 200, "OK", "{\"captive\":${detected()}}")
            return
        }
        if (path == "/rethink/mode") {
            when (method) {
                "GET" -> {
                    val mode = getRethinkMode
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"Rethink mode control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"mode\":${quote(mode())}}")
                }
                "PUT", "POST" -> {
                    val mode = Regex("\\\"mode\\\"\\s*:\\s*\\\"(dns|firewall|dns-firewall)\\\"")
                        .find(body)?.groupValues?.get(1)
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"mode must be dns, firewall, or dns-firewall\"}")
                    val update = setRethinkMode
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"Rethink mode control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"mode\":${quote(update(mode))}}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/ip-version") {
            when (method) {
                "GET" -> {
                    val protocol = getInternetProtocol
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"IP version control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"protocol\":${quote(protocol())}}")
                }
                "PUT", "POST" -> {
                    val protocol = Regex("\\\"protocol\\\"\\s*:\\s*\\\"(ipv4|ipv6|auto|always-dual)\\\"")
                        .find(body)?.groupValues?.get(1)
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"protocol must be ipv4, ipv6, auto, or always-dual\"}")
                    val update = setInternetProtocol
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"IP version control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"protocol\":${quote(update(protocol))}}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/vpn") {
            when (method) {
                "GET" -> {
                    val read = getVpnStatus
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"VPN control is unavailable\"}")
                    respond(socket, 200, "OK", read())
                }
                "PUT", "POST" -> {
                    val action = Regex("\\\"action\\\"\\s*:\\s*\\\"(start|stop)\\\"")
                        .find(body)?.groupValues?.get(1)
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"action must be start or stop\"}")
                    val update = (if (action == "start") startVpn else stopVpn)
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"VPN control is unavailable\"}")
                    if (!vpnActionInFlight.compareAndSet(false, true)) {
                        return respond(socket, 409, "Conflict", "{\"error\":\"a VPN action is already in progress\"}")
                    }
                    val result = FutureTask<String?> { update() }
                    Thread({
                        try {
                            result.run()
                        } finally {
                            vpnActionInFlight.set(false)
                        }
                    }, "rethink-control-vpn").apply {
                        isDaemon = true
                        start()
                    }
                    try {
                        val error = result.get(VPN_ACTION_RESPONSE_WAIT_MILLIS, TimeUnit.MILLISECONDS)
                        if (error != null) {
                            respond(socket, 409, "Conflict", "{\"error\":${quote(error)}}")
                        } else {
                            respond(socket, 202, "Accepted", "{\"action\":${quote(action)},\"accepted\":true}")
                        }
                    } catch (_: TimeoutException) {
                        respond(socket, 202, "Accepted", "{\"action\":${quote(action)},\"accepted\":true}")
                    } catch (error: ExecutionException) {
                        val message = error.cause?.message ?: "Unable to execute VPN action"
                        respond(socket, 409, "Conflict", "{\"error\":${quote(message)}}")
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        respond(socket, 500, "Internal Server Error", "{\"error\":\"VPN action response interrupted\"}")
                    }
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/proxy-lockdown") {
            when (method) {
                "GET" -> {
                    val read = getProxyLockdown
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"proxy lockdown control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"enabled\":${read()}}")
                }
                "PUT", "POST" -> {
                    val enabled = Regex("\\\"enabled\\\"\\s*:\\s*(true|false)")
                        .find(body)?.groupValues?.get(1)?.toBooleanStrictOrNull()
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"enabled must be true or false\"}")
                    val update = setProxyLockdown
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"proxy lockdown control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"enabled\":${update(enabled)}}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/logging") {
            when (method) {
                "GET" -> {
                    val read = getLocalLogging
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"local logging control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"enabled\":${read()}}")
                }
                "PUT", "POST" -> {
                    val enabled = Regex("\\\"enabled\\\"\\s*:\\s*(true|false)")
                        .find(body)?.groupValues?.get(1)?.toBooleanStrictOrNull()
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"enabled must be true or false\"}")
                    val update = setLocalLogging
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"local logging control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"enabled\":${update(enabled)}}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/pcap") {
            when (method) {
                "GET" -> {
                    val read = getPcapMode
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"packet capture control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"mode\":\"${read()}\"}")
                }
                "PUT", "POST" -> {
                    val mode = Regex("\\\"mode\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
                        .find(body)?.groupValues?.get(1)
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"mode must be off or logcat\"}")
                    if (mode !in setOf("off", "logcat")) {
                        return respond(socket, 400, "Bad Request", "{\"error\":\"mode must be off or logcat\"}")
                    }
                    val update = setPcapMode
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"packet capture control is unavailable\"}")
                    val applied = update(mode)
                    respond(socket, 200, "OK", "{\"mode\":\"$mode\",\"applied\":$applied}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/log-level") {
            when (method) {
                "GET" -> {
                    val read = getGoLogLevel
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"Go log level control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"level\":${read()}}")
                }
                "PUT", "POST" -> {
                    val level = Regex("\\\"level\\\"\\s*:\\s*(\\d+)")
                        .find(body)?.groupValues?.get(1)?.toIntOrNull()
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"level must be an integer from 0 to 7\"}")
                    if (level !in 0..7) return respond(socket, 400, "Bad Request", "{\"error\":\"level must be an integer from 0 to 7\"}")
                    val update = setGoLogLevel
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"Go log level control is unavailable\"}")
                    respond(socket, 200, "OK", "{\"level\":${update(level)}}")
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/rethink/console-logs") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val read = getConsoleLogs
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"console logs are unavailable\"}")
            val params = rawPath.substringAfter('?', "").split('&').filter(String::isNotEmpty).associate {
                val key = URLDecoder.decode(it.substringBefore('='), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(it.substringAfter('=', ""), StandardCharsets.UTF_8.name())
                key to value
            }
            if (params.keys.any { it !in setOf("contains", "min-level", "limit") }) {
                return respond(socket, 400, "Bad Request", "{\"error\":\"unsupported console log query parameter\"}")
            }
            val minLevel = params["min-level"]?.toIntOrNull() ?: if (params.containsKey("min-level")) -1 else 0
            if (minLevel !in 0..8) return respond(socket, 400, "Bad Request", "{\"error\":\"min-level must be between 0 and 8\"}")
            val limit = params["limit"]?.toIntOrNull() ?: if (params.containsKey("limit")) 0 else 50
            if (limit !in 1..200) return respond(socket, 400, "Bad Request", "{\"error\":\"limit must be between 1 and 200\"}")
            respond(socket, 200, "OK", read(params["contains"], minLevel, limit))
            return
        }
        val appMatch = RETHINK_APP_PATH.matchEntire(path)
        if (appMatch != null) {
            val packageName = appMatch.groupValues[1]
            when (method) {
                "GET" -> {
                    val read = getAppFirewallPolicy
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"app firewall control is unavailable\"}")
                    val json = read(packageName)
                        ?: return respond(socket, 404, "Not Found", "{\"error\":\"app not found in Rethink\"}")
                    respond(socket, 200, "OK", json)
                }
                "PUT", "POST" -> {
                    val firewall = Regex("\\\"firewall\\\"\\s*:\\s*\\\"(none|exclude|isolate|bypass_universal|bypass_dns_firewall)\\\"")
                        .find(body)?.groupValues?.get(1)
                    if (firewall != null) {
                        val update = setAppFirewallPolicy
                            ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"app VPN exclusion control is unavailable\"}")
                        val json = update(packageName, firewall)
                            ?: return respond(socket, 404, "Not Found", "{\"error\":\"app not found in Rethink\"}")
                        respond(socket, 200, "OK", json)
                        return
                    }
                    val policy = Regex("\\\"policy\\\"\\s*:\\s*\\\"(allow|block|metered|unmetered-only)\\\"")
                        .find(body)?.groupValues?.get(1)
                        ?: Regex("\\\"allowed\\\"\\s*:\\s*(true|false)")
                            .find(body)?.groupValues?.get(1)?.let { if (it == "true") "allow" else "block" }
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"policy or firewall must be specified with a supported value\"}")
                    val update = setAppNetworkPolicy
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"app firewall control is unavailable\"}")
                    val json = update(packageName, policy)
                        ?: return respond(socket, 404, "Not Found", "{\"error\":\"app not found in Rethink\"}")
                    respond(socket, 200, "OK", json)
                }
                else -> methodNotAllowed(socket, "GET, PUT")
            }
            return
        }
        if (path == "/config") {
            when (method) {
                "GET" -> respond(socket, 200, "OK", transportSettingsJson(snapshot()))
                "POST", "PUT" -> {
                    val settings = parseBooleanSettings(body, TRANSPORT_SETTINGS)
                    if (settings.isEmpty()) return respond(socket, 400, "Bad Request", "{\"error\":\"no settings provided\"}")
                    val update = setTransportSettings
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"transport settings are unavailable\"}")
                    update(settings)
                    respond(socket, 200, "OK", transportSettingsJson(snapshot()))
                }
                else -> methodNotAllowed(socket, "GET, POST, PUT")
            }
            return
        }
        if (path == "/status") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val state = snapshot()
            val versionParts = state.version.split('.').map { it.toIntOrNull() ?: 0 }
            val address = state.address.lowercase(Locale.ROOT).filter { it in '0'..'9' || it in 'a'..'f' }.takeLast(10).padStart(10, '0')
            val settings = "{\"allowTcpFallbackRelay\":true,\"forceTcpRelay\":false,\"primaryPort\":${state.primaryPort.coerceIn(0, 65535)},\"allowSecondaryPort\":${state.allowSecondaryPort},\"secondaryPort\":${state.secondaryPort.coerceIn(0, 65535)},\"tertiaryPort\":${state.tertiaryPort.coerceIn(0, 65535)},\"allowMobileData\":${state.allowMobileData},\"allowMeteredWifi\":${state.allowMeteredWifi},\"mobileHotStandby\":${state.mobileHotStandby}}"
            val json = "{" +
                "\"address\":${quote(address)}," +
                "\"publicIdentity\":${quote(state.publicIdentity)}," +
                "\"online\":${state.online}," +
                "\"tcpFallbackActive\":false," +
                "\"versionMajor\":${versionParts.getOrElse(0) { 0 }}," +
                "\"versionMinor\":${versionParts.getOrElse(1) { 0 }}," +
                "\"versionRev\":${versionParts.getOrElse(2) { 0 }}," +
                "\"versionBuild\":0," +
                "\"version\":${quote(state.version)}," +
                "\"rethinkVersion\":${quote(rethinkVersion)}," +
                "\"rethinkCommit\":${quote(rethinkCommit)}," +
                "\"clock\":${state.clock}," +
                "\"transport\":${transportDiagnosticsJson(state.transportDiagnostics)}," +
                "\"config\":{\"settings\":$settings}}"
            respond(socket, 200, "OK", json)
            return
        }

        if (path == "/network") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            respond(socket, 200, "OK", snapshot().networks.mapNotNull { network ->
                canonicalId(network.networkId)?.let { networkJson(network, it) }
            }.joinToString(prefix = "[", postfix = "]"))
            return
        }

        val networkEnabledMatch = NETWORK_ENABLED_PATH.matchEntire(path)
        if (networkEnabledMatch != null) {
            if (method !in setOf("PUT", "POST")) return methodNotAllowed(socket, "PUT")
            val enabled = Regex("\\\"enabled\\\"\\s*:\\s*(true|false)")
                .find(body)?.groupValues?.get(1)?.toBooleanStrictOrNull()
                ?: return respond(socket, 400, "Bad Request", "{\"error\":\"enabled must be true or false\"}")
            val update = setNetworkEnabled
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"network enable control is unavailable\"}")
            val selector = networkEnabledMatch.groupValues[1]
            val matchingNetworks = snapshot().networks.filter {
                canonicalId(it.networkId) == selector.lowercase(Locale.ROOT) ||
                    (it.name.isNotBlank() && it.name.equals(selector, ignoreCase = true))
            }
            if (matchingNetworks.size > 1) {
                respond(socket, 400, "Bad Request", "{\"error\":\"network name is ambiguous; use its network ID\"}")
                return
            }
            val networkId = matchingNetworks.firstOrNull()?.let { canonicalId(it.networkId) }
                ?: if (selector.matches(Regex("(?i)[0-9a-f]{16}"))) selector.lowercase(Locale.ROOT) else {
                    respond(socket, 404, "Not Found", "{\"error\":\"unknown ZeroTier network name or ID\"}")
                    return
                }
            update(networkId, enabled)
            respond(socket, 200, "OK", "{\"networkId\":${quote(networkId)},\"enabled\":$enabled}")
            return
        }

        if (path == "/peer") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            respond(socket, 200, "OK", snapshot().peers.joinToString(prefix = "[", postfix = "]", transform = ::peerJson))
            return
        }

        val peerMatch = PEER_PATH.matchEntire(path)
        if (peerMatch != null) {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val peerId = peerMatch.groupValues[1]
            val peer = snapshot().peers.firstOrNull { it.address.equals(peerId, ignoreCase = true) }
            respond(socket, 200, "OK", peer?.let(::peerJson) ?: "{}")
            return
        }

        if (path == "/moon") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            respond(socket, 200, "OK", snapshot().moons.joinToString(prefix = "[", postfix = "]", transform = ::moonJson))
            return
        }

        if (path == "/stats") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val json = stats?.invoke()
            if (json == null) respond(socket, 503, "Service Unavailable", "{\"error\":\"ZeroTier node is not initialized\"}")
            else respond(socket, 200, "OK", json)
            return
        }

        if (path == "/overlay/lookup") {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val query = rawPath.substringAfter('?', "")
            val params = query.split('&').mapNotNull { item ->
                val parts = item.split('=', limit = 2)
                parts.getOrNull(1)?.let {
                    parts[0] to URLDecoder.decode(it.replace("+", "%2B"), StandardCharsets.UTF_8.name())
                }
            }.toMap()
            if ((params.containsKey("ip") xor params.containsKey("zt")).not()) {
                respond(socket, 400, "Bad Request", "{\"error\":\"provide exactly one query parameter: zt or ip\"}")
            } else {
                val type = if (params.containsKey("zt")) "zt" else "ip"
                val value = params[type].orEmpty()
                val validValue = if (type == "zt") {
                    value.matches(Regex("[0-9a-fA-F]{10}")) && value.any { it != '0' }
                } else {
                    val literal = value.matches(Regex("[0-9.]+")) ||
                        (value.contains(':') && value.matches(Regex("[0-9a-fA-F:.%]+")))
                    literal && runCatching { InetAddress.getByName(value) }.isSuccess
                }
                if (!validValue) {
                    val error = if (type == "zt") {
                        "{\"error\":\"zt must be a nonzero 10-character hexadecimal address\"}"
                    } else {
                        "{\"error\":\"ip must be a valid IPv4 or IPv6 address\"}"
                    }
                    respond(socket, 400, "Bad Request", error)
                } else {
                    val response = lookupOverlay?.invoke(type, value)
                    if (response == null) {
                        respond(socket, 501, "Not Implemented", "{\"error\":\"overlay lookup is unavailable\"}")
                    } else {
                        respond(socket, 200, "OK", response)
                    }
                }
            }
            return
        }

        if (path.startsWith("/moon/")) {
            val moonId = path.substringAfterLast('/').lowercase(Locale.ROOT)
            if (!MOON_ID.matches(moonId)) return respond(socket, 404, "Not Found", "{}")
            when (method) {
                "GET" -> {
                    val moon = snapshot().moons.firstOrNull { it.id.equals(moonId, ignoreCase = true) }
                    if (moon == null) respond(socket, 200, "OK", "{}")
                    else respond(socket, 200, "OK", moonJson(moon))
                }
                "POST", "PUT" -> {
                    val seed = parseMoonSeed(body)
                        ?: return respond(socket, 400, "Bad Request", "{\"error\":\"moon seed is required\"}")
                    orbit(moonId, seed)
                    respond(socket, 200, "OK", moonJson(RethinkControlMoon(moonId)))
                }
                "DELETE" -> {
                    deorbit(moonId)
                    respond(socket, 200, "OK", "{\"result\":true}")
                }
                else -> methodNotAllowed(socket, "GET, POST, PUT, DELETE")
            }
            return
        }

        val bondShow = BOND_SHOW_PATH.matchEntire(path)
        if (bondShow != null) {
            if (method != "GET") return methodNotAllowed(socket, "GET")
            val readBond = bondPeerJson
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"bond inspection is unavailable\"}")
            val peer = readBond(bondShow.groupValues[1].lowercase(Locale.ROOT))
            if (peer == null) respond(socket, 400, "Bad Request", "{}")
            else respond(socket, 200, "OK", peer)
            return
        }

        val bondRotate = BOND_ROTATE_PATH.matchEntire(path)
        if (bondRotate != null) {
            if (method !in setOf("POST", "PUT")) return methodNotAllowed(socket, "POST, PUT")
            val rotate = rotateBond
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"bond rotation is unavailable\"}")
            val success = rotate(bondRotate.groupValues[1].lowercase(Locale.ROOT))
            respond(socket, if (success) 200 else 400, if (success) "OK" else "Bad Request", "{}")
            return
        }

        val bondMtu = BOND_MTU_PATH.matchEntire(path)
        if (bondMtu != null) {
            if (method !in setOf("POST", "PUT")) return methodNotAllowed(socket, "POST, PUT")
            val mtu = bondMtu.groupValues[1].toInt()
            if (mtu !in 68..65535) return respond(socket, 400, "Bad Request", "Specified MTU is not reasonable")
            val updateMtu = setBondMtu
                ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"bond MTU control is unavailable\"}")
            val success = updateMtu(mtu, bondMtu.groupValues[2], bondMtu.groupValues[3])
            respond(
                socket,
                if (success) 200 else 400,
                if (success) "OK" else "Bad Request",
                if (success) "{}" else "Unable to find specified link"
            )
            return
        }

        val match = NETWORK_PATH.matchEntire(path)
        if (match == null) {
            respond(socket, 404, "Not Found", "{}")
            return
        }
        val selector = match.groupValues[1]
        val matchingNetworks = snapshot().networks.filter {
            canonicalId(it.networkId) == selector.lowercase(Locale.ROOT) ||
                (it.name.isNotBlank() && it.name.equals(selector, ignoreCase = true))
        }
        if (matchingNetworks.size > 1) {
            respond(socket, 400, "Bad Request", "{\"error\":\"network name is ambiguous; use its network ID\"}")
            return
        }
        val networkId = matchingNetworks.firstOrNull()?.let { canonicalId(it.networkId) }
            ?: if (selector.matches(Regex("(?i)[0-9a-f]{16}"))) selector.lowercase(Locale.ROOT) else {
                respond(socket, 404, "Not Found", "{\"error\":\"unknown ZeroTier network name or ID\"}")
                return
            }
        when (method) {
            "GET" -> {
                val network = snapshot().networks.firstOrNull { canonicalId(it.networkId) == networkId }
                if (network == null) respond(socket, 404, "Not Found", "{}")
                else respond(socket, 200, "OK", networkJson(network, networkId))
            }
            "POST" -> {
                val settings = parseNetworkSettings(body)
                if (settings.isEmpty()) {
                    join(networkId)
                } else {
                    val updateSettings = setNetworkSettings
                        ?: return respond(socket, 501, "Not Implemented", "{\"error\":\"network settings are not supported by the ZeroTier SDK\"}")
                    updateSettings(networkId, settings)
                }
                val network = snapshot().networks.firstOrNull { canonicalId(it.networkId) == networkId }
                respond(socket, 200, "OK", network?.let { networkJson(it, networkId) } ?: "{}")
            }
            "DELETE" -> {
                val existed = snapshot().networks.any { canonicalId(it.networkId) == networkId }
                leave(networkId)
                respond(socket, 200, "OK", if (existed) "{\"result\":true}" else "{}")
            }
            else -> methodNotAllowed(socket, "GET, POST, DELETE")
        }

    }

    private fun networkJson(network: RethinkControlNetwork, id: String): String {
        val status = network.status.uppercase(Locale.ROOT).takeIf { STATUS.matches(it) } ?: "REQUESTING_CONFIGURATION"
        val type = network.type.uppercase(Locale.ROOT).takeIf { TYPE.matches(it) } ?: "PRIVATE"
        val addresses = network.assignedAddresses.joinToString(prefix = "[", postfix = "]", transform = ::quote)
        val routes = network.routes.joinToString(prefix = "[", postfix = "]") {
            "{\"target\":${quote(it.target)},\"via\":${it.via?.let(::quote) ?: "null"},\"flags\":${it.flags},\"metric\":${it.metric}}"
        }
        val dnsServers = network.dnsServers.joinToString(prefix = "[", postfix = "]", transform = ::quote)
        val multicastSubscriptions = network.multicastSubscriptions.joinToString(prefix = "[", postfix = "]") {
            "{\"mac\":${quote(it.mac)},\"adi\":${it.adi}}"
        }
        val sso = if (network.ssoEnabled) {
            ",\"authenticationURL\":${quote(network.authenticationURL)}," +
                "\"authenticationExpiryTime\":${network.authenticationExpiryTime},\"ssoEnabled\":true"
        } else {
            ""
        }
        return "{" +
            "\"id\":${quote(id)},\"nwid\":${quote(id)},\"mac\":${quote(network.mac)}," +
            "\"name\":${quote(network.name)},\"status\":${quote(status)},\"type\":${quote(type)}," +
            "\"mtu\":${network.mtu.coerceAtLeast(0)},\"dhcp\":${network.dhcp},\"bridge\":${network.bridge}," +
            "\"broadcastEnabled\":${network.broadcastEnabled},\"portError\":${network.portError}," +
            "\"netconfRevision\":${network.netconfRevision.coerceAtLeast(0)},\"portDeviceName\":${quote(network.portDeviceName)}," +
            "\"allowManaged\":${network.allowManaged},\"allowGlobal\":${network.allowGlobal}," +
            "\"allowDefault\":${network.allowDefault},\"allowDNS\":${network.allowDNS}," +
            "\"assignedAddresses\":$addresses,\"routes\":$routes," +
            "\"multicastSubscriptions\":$multicastSubscriptions,\"dns\":{\"domain\":${quote(network.dnsDomain)},\"servers\":$dnsServers}" +
            "$sso}"
    }

    private fun peerJson(peer: RethinkControlPeer): String {
        val paths = peer.paths.joinToString(prefix = "[", postfix = "]") { path ->
            "{\"address\":${quote(path.address)},\"lastSend\":${path.lastSend.coerceAtLeast(0)}," +
                "\"lastReceive\":${path.lastReceive.coerceAtLeast(0)},\"trustedPathId\":${path.trustedPathId}," +
                "\"active\":${path.active},\"expired\":${path.expired},\"preferred\":${path.preferred}," +
                "\"localSocket\":${path.localSocket},\"localPort\":${path.localPort}," +
                "\"ifname\":${quote(path.interfaceName)},\"latencyMean\":${path.latencyMean}," +
                "\"latencyVariance\":${path.latencyVariance},\"packetLossRatio\":${path.packetLossRatio}," +
                "\"packetErrorRatio\":${path.packetErrorRatio},\"assignedFlowCount\":${path.assignedFlowCount}," +
                "\"bonded\":${path.bonded},\"eligible\":${path.eligible}," +
                "\"givenLinkSpeed\":${path.linkSpeed},\"relativeQuality\":${path.relativeQuality}}"
        }
        val version = if (peer.versionMajor < 0) "-1.-1.-1" else "${peer.versionMajor}.${peer.versionMinor}.${peer.versionRev}"
        return "{\"address\":${quote(peer.address)},\"versionMajor\":${peer.versionMajor}," +
            "\"versionMinor\":${peer.versionMinor},\"versionRev\":${peer.versionRev}," +
            "\"version\":${quote(version)},\"latency\":${peer.latency},\"role\":${quote(peer.role.removePrefix("PEER_ROLE_"))}," +
            "\"isBonded\":${peer.isBonded},\"bondingPolicyCode\":${peer.bondingPolicyCode}," +
            "\"numAliveLinks\":${peer.numAliveLinks},\"numTotalLinks\":${peer.numTotalLinks}," +
            "\"tunneled\":${peer.tunneled},\"paths\":$paths}"
    }

    private fun moonJson(moon: RethinkControlMoon): String =
        moon.json.takeIf(String::isNotBlank) ?: "{\"id\":${quote(moon.id.lowercase(Locale.ROOT).padStart(16, '0'))},\"timestamp\":0,\"signature\":\"\"," +
            "\"updatesMustBeSignedBy\":\"\",\"roots\":[],\"waiting\":${moon.waiting}}"

    private fun parseNetworkSettings(body: String): Map<String, Boolean> {
        val allowed = setOf("allowManaged", "allowGlobal", "allowDefault", "allowDNS")
        if (body.isBlank() || body.trim() == "{}") return emptyMap()
        val keys = Regex("\\\"([^\\\"]+)\\\"\\s*:").findAll(body).toList()
        if (keys.isEmpty()) throw IllegalArgumentException("invalid network settings JSON")
        val unknown = keys.firstOrNull { it.groupValues[1] !in allowed }
        if (unknown != null) throw IllegalArgumentException("unsupported network setting ${unknown.groupValues[1]}")
        return keys.associate { match ->
            val key = match.groupValues[1]
            val value = Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*(true|false)")
                .find(body)?.groupValues?.get(1)
                ?: throw IllegalArgumentException("$key must be a boolean")
            key to value.toBoolean()
        }.filterKeys { it in allowed }
    }

    private fun transportSettingsJson(state: RethinkControlSnapshot): String =
        "{\"allowMobileData\":${state.allowMobileData},\"allowMeteredWifi\":${state.allowMeteredWifi},\"allowSecondaryPort\":${state.allowSecondaryPort},\"mobileHotStandby\":${state.mobileHotStandby}}"

    private fun transportDiagnosticsJson(diagnostics: ZeroTierTransportDiagnostics): String =
        "{\"underlayNetworks\":[${diagnostics.underlayNetworks.joinToString(",") { quote(it) }}]," +
            "\"udpSendAttempts\":${diagnostics.udpSendAttempts}," +
            "\"udpSendAccepted\":${diagnostics.udpSendAccepted}," +
            "\"udpReceived\":${diagnostics.udpReceived}," +
            "\"udpSendErrors\":${diagnostics.udpSendErrors}," +
            "\"udpReceiveErrors\":${diagnostics.udpReceiveErrors}," +
            "\"lastUdpError\":${diagnostics.lastUdpError?.let(::quote) ?: "null"}," +
            "\"lastUdpAcceptedTo\":${diagnostics.lastUdpAcceptedTo?.let(::quote) ?: "null"}," +
            "\"attachError\":${diagnostics.attachError?.let(::quote) ?: "null"}}"

    private fun parseBooleanSettings(body: String, allowed: Set<String>): Map<String, Boolean> {
        require(body.isNotBlank()) { "settings JSON is required" }
        val keys = Regex("\\\"([^\\\"]+)\\\"\\s*:").findAll(body).toList()
        require(keys.isNotEmpty()) { "invalid settings JSON" }
        val unknown = keys.firstOrNull { it.groupValues[1] !in allowed }
        require(unknown == null) { "unsupported setting ${unknown?.groupValues?.get(1)}" }
        return keys.associate { match ->
            val key = match.groupValues[1]
            val value = Regex("\\\"${Regex.escape(key)}\\\"\\s*:\\s*(true|false)")
                .find(body)?.groupValues?.get(1)
            require(value != null) { "$key must be a boolean" }
            key to value.toBoolean()
        }
    }

    private fun parseMoonSeed(body: String): String? {
        val seed = Regex("\\\"seed\\\"\\s*:\\s*\\\"?([0-9a-fA-F]{1,16})\\\"?")
            .find(body)?.groupValues?.get(1) ?: return null
        return seed.lowercase(Locale.ROOT)
    }

    private fun methodNotAllowed(socket: Socket, allowed: String) =
        respond(socket, 405, "Method Not Allowed", "{\"error\":\"method not allowed\"}", "Allow: $allowed\r\n")

    private fun respond(socket: Socket, code: Int, reason: String, body: String, extraHeaders: String = "") {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: application/json\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n" + extraHeaders + "\r\n"
        val output = socket.getOutputStream()
        output.write(header.toByteArray(StandardCharsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: BufferedInputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream()
        var previous = -1
        while (out.size() <= maxBytes) {
            val next = input.read()
            if (next < 0) return if (out.size() == 0) null else throw IOException("Incomplete line")
            if (previous == '\r'.code && next == '\n'.code) {
                val bytes = out.toByteArray()
                return String(bytes, 0, (bytes.size - 1).coerceAtLeast(0), StandardCharsets.US_ASCII)
            }
            out.write(next)
            previous = next
        }
        throw RequestTooLarge()
    }

    private fun readBody(input: BufferedInputStream, length: Int): String {
        var remaining = length
        val buffer = ByteArray(1024)
        val out = ByteArrayOutputStream(length)
        while (remaining > 0) {
            val count = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (count < 0) throw IOException("Incomplete request body")
            out.write(buffer, 0, count)
            remaining -= count
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun canonicalId(value: String): String? =
        value.takeIf { NETWORK_ID.matches(it) }?.lowercase(Locale.ROOT)

    private fun quote(value: String): String = buildString(value.length + 2) {
        append('"')
        for (char in value) {
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }

    private class RequestTooLarge : IOException()

    companion object {
        const val DEFAULT_PORT = 9993
        const val AUTH_HEADER = "X-ZT1-Auth"
        private const val IO_TIMEOUT_MILLIS = 3000
        private const val REQUEST_WORKER_COUNT = 4
        private const val REQUEST_QUEUE_CAPACITY = 16
        private const val VPN_ACTION_RESPONSE_WAIT_MILLIS = 500L
        private const val MAX_LINE_BYTES = 8192
        private const val MAX_HEADER_BYTES = 32768
        private const val MAX_BODY_BYTES = 16384
        private val NETWORK_ID = Regex("[0-9a-fA-F]{16}")
        private val NETWORK_PATH = Regex("/network/([A-Za-z0-9._-]{1,64})")
        private val NETWORK_ENABLED_PATH = Regex("/network/([A-Za-z0-9._-]{1,64})/enabled")
        private val PEER_PATH = Regex("/peer/([0-9a-fA-F]{10})")
        private val MOON_ID = Regex("[0-9a-fA-F]{10}")
        private val BOND_SHOW_PATH = Regex("/bond/show/([0-9a-fA-F]{10})")
        private val BOND_ROTATE_PATH = Regex("/bond/rotate/([0-9a-fA-F]{10})")
        private val BOND_MTU_PATH = Regex("/bond/setmtu/([0-9]{1,6})/([a-zA-Z0-9_]{1,16})/([0-9a-fA-F.:]{1,39})")
        private val TRANSPORT_SETTINGS = setOf("allowMobileData", "allowMeteredWifi", "allowSecondaryPort", "mobileHotStandby")
        private val RETHINK_APP_PATH = Regex("/rethink/app/([A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+)")
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        private val STATUS = Regex("[A-Z_]{1,48}")
        private val TYPE = Regex("[A-Z_]{1,24}")
    }
}
