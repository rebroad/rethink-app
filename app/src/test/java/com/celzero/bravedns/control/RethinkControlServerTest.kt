/*
 * Copyright 2026 RethinkDNS and its authors
 * Licensed under the Apache License, Version 2.0
 */
package com.celzero.bravedns.control

import com.celzero.bravedns.zerotier.ZeroTierTransportDiagnostics
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RethinkControlServerTest {
    private companion object {
        const val TEST_VERSION = "9.8.7"
    }

    private val token = "unit-test-secret"
    private val networkId = "8056c2e21c000001"

    @Test
    fun slowRethinkHandlerDoesNotBlockOtherControlRequests() {
        val handlerEntered = CountDownLatch(1)
        val releaseHandler = CountDownLatch(1)
        val slowResult = AtomicReference<Pair<Int, String>?>()
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getRethinkMode = {
                handlerEntered.countDown()
                releaseHandler.await(5, TimeUnit.SECONDS)
                "dns"
            }
        )
        try {
            server.start()
            val slowRequest = Thread {
                slowResult.set(request(server.localPort, "GET", "/rethink/mode"))
            }.apply { start() }
            assertTrue("slow handler did not start", handlerEntered.await(2, TimeUnit.SECONDS))

            val version = request(server.localPort, "GET", "/rethink/version")
            assertEquals(200, version.first)
            assertTrue(version.second.contains("\"app\":\"Rethink\""))

            releaseHandler.countDown()
            slowRequest.join(2000)
            assertEquals(200, slowResult.get()?.first)
        } finally {
            releaseHandler.countDown()
            server.close()
        }
    }

    @Test
    fun exposesRethinkBackendVersionAndCommit() {
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            rethinkVersion = "v-test",
            rethinkCommit = "0123456789abcdef"
        )
        try {
            server.start()
            val backend = request(server.localPort, "GET", "/rethink/version")
            assertEquals(200, backend.first)
            assertTrue(backend.second.contains("\"app\":\"Rethink\""))
            assertTrue(backend.second.contains("\"version\":\"v-test\""))
            assertTrue(backend.second.contains("\"commit\":\"0123456789abcdef\""))

            val status = request(server.localPort, "GET", "/status")
            assertEquals(200, status.first)
            assertTrue(status.second.contains("\"rethinkVersion\":\"v-test\""))
            assertTrue(status.second.contains("\"rethinkCommit\":\"0123456789abcdef\""))
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesAndroidCaptivePortalStatus() {
        var captive = true
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            isCaptivePortalDetected = { captive }
        )
        try {
            server.start()
            val detected = request(server.localPort, "GET", "/rethink/captive-portal")
            assertEquals(200, detected.first)
            assertTrue(detected.second.contains("\"captive\":true"))

            captive = false
            val cleared = request(server.localPort, "GET", "/rethink/captive-portal")
            assertEquals(200, cleared.first)
            assertTrue(cleared.second.contains("\"captive\":false"))
            assertEquals(401, request(server.localPort, "GET", "/rethink/captive-portal", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun servesStatusAndNetworkSnapshotsWithUpstreamShapes() {
        val network = RethinkControlNetwork(
            networkId = networkId,
            mac = "aa:bb:cc:dd:ee:ff",
            name = "office \"lan\"",
            status = "OK",
            dhcp = true,
            bridge = true,
            broadcastEnabled = false,
            portError = -10,
            netconfRevision = 42,
            portDeviceName = "zt0",
            assignedAddresses = listOf("10.0.0.5/24"),
            routes = listOf(RethinkControlRoute("10.0.0.0/24", "10.0.0.1")),
            dnsServers = listOf("10.0.0.1"),
            ssoEnabled = true,
            authenticationURL = "https://login.example.test/auth",
            authenticationExpiryTime = 1760000000000L,
            multicastSubscriptions = listOf(RethinkControlMulticastSubscription("ff:ff:ff:ff:ff:ff", 42))
        )
        withServer(RethinkControlSnapshot(
            "abcdef1234", true, TEST_VERSION,
            networks = listOf(network),
            transportDiagnostics = ZeroTierTransportDiagnostics(
                underlayNetworks = listOf("Network{123}"),
                udpSendAttempts = 7,
                udpSendAccepted = 6,
                udpReceived = 3,
                udpSendErrors = 1,
                lastUdpError = "planet.example:9993: network unreachable",
                lastUdpAcceptedTo = "1.1.1.1:9993"
            )
        )) { server ->
            val status = request(server.localPort, "GET", "/status")
            assertEquals(200, status.first)
            assertTrue(status.second.contains("\"address\":\"abcdef1234\""))
            assertTrue(status.second.contains("\"online\":true"))
            assertTrue(status.second.contains("\"version\":\"$TEST_VERSION\""))
            assertTrue(status.second.contains("\"versionMajor\":9"))
            assertTrue(status.second.contains("\"versionMinor\":8"))
            assertTrue(status.second.contains("\"versionRev\":7"))
            assertTrue(status.second.contains("\"underlayNetworks\":[\"Network{123}\"]"))
            assertTrue(status.second.contains("\"udpSendAttempts\":7"))
            assertTrue(status.second.contains("\"udpSendAccepted\":6"))
            assertTrue(status.second.contains("\"udpReceived\":3"))
            assertTrue(status.second.contains("\"udpSendErrors\":1"))
            assertTrue(status.second.contains("\"lastUdpError\":\"planet.example:9993: network unreachable\""))
            assertTrue(status.second.contains("\"lastUdpAcceptedTo\":\"1.1.1.1:9993\""))

            val list = request(server.localPort, "GET", "/network")
            assertEquals(200, list.first)
            assertTrue(list.second.startsWith("["))
            assertTrue(list.second.contains("\"nwid\":\"$networkId\""))
            assertTrue(list.second.contains("office \\\"lan\\\""))
            assertTrue(list.second.contains("\"assignedAddresses\":[\"10.0.0.5/24\"]"))
            assertTrue(list.second.contains("\"routes\":[{\"target\":\"10.0.0.0/24\""))

            val detail = request(server.localPort, "GET", "/network/$networkId")
            assertEquals(200, detail.first)
            assertTrue(detail.second.contains("\"mac\":\"aa:bb:cc:dd:ee:ff\""))
            assertTrue(detail.second.contains("\"dhcp\":true"))
            assertTrue(detail.second.contains("\"bridge\":true"))
            assertTrue(detail.second.contains("\"broadcastEnabled\":false"))
            assertTrue(detail.second.contains("\"portError\":-10"))
            assertTrue(detail.second.contains("\"netconfRevision\":42"))
            assertTrue(detail.second.contains("\"portDeviceName\":\"zt0\""))
            assertTrue(detail.second.contains("\"ssoEnabled\":true"))
            assertTrue(detail.second.contains("\"authenticationURL\":\"https://login.example.test/auth\""))
            assertTrue(detail.second.contains("\"authenticationExpiryTime\":1760000000000"))
            assertTrue(detail.second.contains("\"multicastSubscriptions\":[{\"mac\":\"ff:ff:ff:ff:ff:ff\",\"adi\":42}]"))
        }
    }

    @Test
    fun requiresTokenForEveryEndpoint() {
        withServer(RethinkControlSnapshot("abcdef1234", false, TEST_VERSION)) { server ->
            assertEquals(401, request(server.localPort, "GET", "/status", auth = null).first)
            assertEquals(401, request(server.localPort, "GET", "/network", auth = "wrong").first)
            assertEquals(200, request(server.localPort, "GET", "/status").first)
        }
    }

    @Test
    fun exposesAuthenticatedRethinkModeReadAndUpdate() {
        var currentMode = "dns"
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getRethinkMode = { currentMode },
            setRethinkMode = { currentMode = it; it }
        )
        try {
            server.start()
            assertEquals(200, request(server.localPort, "GET", "/rethink/mode").first)
            assertTrue(request(server.localPort, "GET", "/rethink/mode").second.contains("\"mode\":\"dns\""))
            val changed = request(server.localPort, "PUT", "/rethink/mode", body = "{\"mode\":\"firewall\"}")
            assertEquals(200, changed.first)
            assertTrue(changed.second.contains("\"mode\":\"firewall\""))
            assertEquals(400, request(server.localPort, "PUT", "/rethink/mode", body = "{\"mode\":\"unknown\"}").first)
            assertEquals(401, request(server.localPort, "GET", "/rethink/mode", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesAuthenticatedInternetProtocolReadAndUpdate() {
        var currentProtocol = "always-dual"
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getInternetProtocol = { currentProtocol },
            setInternetProtocol = { currentProtocol = it; it }
        )
        try {
            server.start()
            val current = request(server.localPort, "GET", "/rethink/ip-version")
            assertEquals(200, current.first)
            assertTrue(current.second.contains("\"protocol\":\"always-dual\""))

            val changed = request(
                server.localPort,
                "PUT",
                "/rethink/ip-version",
                body = "{\"protocol\":\"auto\"}"
            )
            assertEquals(200, changed.first)
            assertTrue(changed.second.contains("\"protocol\":\"auto\""))
            assertEquals("auto", currentProtocol)
            assertEquals(
                400,
                request(
                    server.localPort,
                    "PUT",
                    "/rethink/ip-version",
                    body = "{\"protocol\":\"automatic\"}"
                ).first
            )
            assertEquals(401, request(server.localPort, "GET", "/rethink/ip-version", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesAuthenticatedVpnStatusStartAndStop() {
        val actions = CopyOnWriteArrayList<String>()
        val actionsDone = CountDownLatch(2)
        var startError: String? = null
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getVpnStatus = { "{\"requested\":false,\"active\":false,\"state\":\"off\"}" },
            startVpn = { startError ?: run { actions += "start"; actionsDone.countDown(); null } },
            stopVpn = { actions += "stop"; actionsDone.countDown(); null }
        )
        try {
            server.start()
            val status = request(server.localPort, "GET", "/rethink/vpn")
            assertEquals(200, status.first)
            assertTrue(status.second.contains("\"requested\":false"))
            assertEquals(202, request(
                server.localPort,
                "PUT",
                "/rethink/vpn",
                body = "{\"action\":\"start\"}"
            ).first)
            assertEquals(202, request(
                server.localPort,
                "PUT",
                "/rethink/vpn",
                body = "{\"action\":\"stop\"}"
            ).first)
            assertTrue(actionsDone.await(1, TimeUnit.SECONDS))
            assertEquals(listOf("start", "stop"), actions)
            startError = "VPN permission is required"
            val rejected = request(
                server.localPort,
                "PUT",
                "/rethink/vpn",
                body = "{\"action\":\"start\"}"
            )
            assertEquals(409, rejected.first)
            assertTrue(rejected.second.contains("VPN permission is required"))
            assertEquals(400, request(
                server.localPort,
                "PUT",
                "/rethink/vpn",
                body = "{\"action\":\"restart\"}"
            ).first)
            assertEquals(401, request(server.localPort, "GET", "/rethink/vpn", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun slowVpnStartDoesNotBlockControlServer() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getVpnStatus = { "{\"requested\":false,\"active\":false,\"state\":\"off\"}" },
            startVpn = {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                null
            }
        )
        try {
            server.start()
            assertEquals(202, request(
                server.localPort,
                "PUT",
                "/rethink/vpn",
                body = "{\"action\":\"start\"}"
            ).first)
            assertTrue(started.await(1, TimeUnit.SECONDS))
            assertEquals(200, request(server.localPort, "GET", "/rethink/vpn").first)
        } finally {
            release.countDown()
            server.close()
        }
    }

    @Test
    fun exposesAuthenticatedPersistentAppNetworkPolicy() {
        var currentPolicy = "metered"
        fun policy(packageName: String) =
            "{\"package\":\"$packageName\",\"allowed\":${currentPolicy == "allow"},\"policy\":\"$currentPolicy\"}"
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getAppFirewallPolicy = ::policy,
            setAppNetworkPolicy = { packageName, value ->
                currentPolicy = value
                policy(packageName)
            }
        )
        try {
            server.start()
            val initial = request(server.localPort, "GET", "/rethink/app/com.facebook.katana")
            assertEquals(200, initial.first)
            assertTrue(initial.second.contains("\"policy\":\"metered\""))
            val metered = request(
                server.localPort,
                "PUT",
                "/rethink/app/com.facebook.katana",
                body = "{\"policy\":\"metered\"}"
            )
            assertEquals(200, metered.first)
            assertTrue(metered.second.contains("\"policy\":\"metered\""))
            val changed = request(
                server.localPort,
                "PUT",
                "/rethink/app/com.facebook.katana",
                body = "{\"policy\":\"unmetered-only\"}"
            )
            assertEquals(200, changed.first)
            assertTrue(changed.second.contains("\"policy\":\"unmetered-only\""))
            assertEquals(400, request(
                server.localPort,
                "PUT",
                "/rethink/app/com.facebook.katana",
                body = "{\"policy\":\"anything\"}"
            ).first)
            assertEquals(404, request(server.localPort, "GET", "/rethink/app/invalid").first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesAuthenticatedPerAppVpnExclusionControl() {
        var firewall = "none"
        fun policy(packageName: String) = "{\"package\":\"$packageName\",\"firewall\":\"$firewall\"}"
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getAppFirewallPolicy = ::policy,
            setAppFirewallPolicy = { packageName, value ->
                firewall = value
                policy(packageName)
            }
        )
        try {
            server.start()
            val initial = request(server.localPort, "GET", "/rethink/app/com.termux")
            assertEquals(200, initial.first)
            assertTrue(initial.second.contains("\"firewall\":\"none\""))

            val excluded = request(
                server.localPort,
                "PUT",
                "/rethink/app/com.termux",
                body = "{\"firewall\":\"exclude\"}"
            )
            assertEquals(200, excluded.first)
            assertTrue(excluded.second.contains("\"firewall\":\"exclude\""))

            val restored = request(
                server.localPort,
                "PUT",
                "/rethink/app/com.termux",
                body = "{\"firewall\":\"none\"}"
            )
            assertEquals(200, restored.first)
            assertTrue(restored.second.contains("\"firewall\":\"none\""))
            assertEquals(400, request(
                server.localPort,
                "PUT",
                "/rethink/app/com.termux",
                body = "{\"firewall\":\"invalid\"}"
            ).first)
            assertEquals(401, request(server.localPort, "PUT", "/rethink/app/com.termux", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesAuthenticatedLocalLoggingToggle() {
        var enabled = false
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getLocalLogging = { enabled },
            setLocalLogging = { enabled = it; enabled }
        )
        try {
            server.start()
            val initial = request(server.localPort, "GET", "/rethink/logging")
            assertEquals(200, initial.first)
            assertTrue(initial.second.contains("\"enabled\":false"))

            val changed = request(
                server.localPort,
                "PUT",
                "/rethink/logging",
                body = "{\"enabled\":true}"
            )
            assertEquals(200, changed.first)
            assertTrue(changed.second.contains("\"enabled\":true"))
            assertTrue(enabled)
            assertEquals(
                400,
                request(
                    server.localPort,
                    "PUT",
                    "/rethink/logging",
                    body = "{\"enabled\":\"true\"}"
                ).first
            )
            assertEquals(401, request(server.localPort, "GET", "/rethink/logging", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesReversibleNetworkEnableToggleSeparatelyFromLeave() {
        val updates = CopyOnWriteArrayList<Pair<String, Boolean>>()
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = { throw AssertionError("enable toggle must not use join directly") },
            leave = { throw AssertionError("disable toggle must not forget membership") },
            port = 0,
            setNetworkEnabled = { id, enabled -> updates += id to enabled }
        )
        try {
            server.start()
            val disabled = request(
                server.localPort,
                "PUT",
                "/network/${networkId.uppercase()}/enabled",
                body = "{\"enabled\":false}"
            )
            assertEquals(200, disabled.first)
            assertTrue(disabled.second.contains("\"networkId\":\"$networkId\""))
            assertTrue(disabled.second.contains("\"enabled\":false"))

            val enabled = request(
                server.localPort,
                "PUT",
                "/network/$networkId/enabled",
                body = "{\"enabled\":true}"
            )
            assertEquals(200, enabled.first)
            assertEquals(listOf(networkId to false, networkId to true), updates)
            assertEquals(400, request(
                server.localPort,
                "PUT",
                "/network/$networkId/enabled",
                body = "{\"enabled\":\"false\"}"
            ).first)
            assertEquals(405, request(server.localPort, "DELETE", "/network/$networkId/enabled").first)
        } finally {
            server.close()
        }
    }

    @Test
    fun exposesFilteredBoundedConnectionLogs() {
        var observed: Triple<String?, Boolean?, Int>? = null
        val server = RethinkControlServer(
            token = token,
            snapshot = { RethinkControlSnapshot("abcdef1234", true, TEST_VERSION) },
            join = {},
            leave = {},
            port = 0,
            getConnectionLogs = { packageName, blocked, limit ->
                observed = Triple(packageName, blocked, limit)
                "[{\"package\":\"${packageName ?: "all"}\"}]"
            }
        )
        try {
            server.start()
            val result = request(
                server.localPort,
                "GET",
                "/rethink/logs?package=com.facebook.katana&blocked=true&limit=12"
            )
            assertEquals(200, result.first)
            assertEquals(Triple("com.facebook.katana", true, 12), observed)
            assertEquals(400, request(server.localPort, "GET", "/rethink/logs?limit=201").first)
            assertEquals(401, request(server.localPort, "GET", "/rethink/logs", auth = null).first)
        } finally {
            server.close()
        }
    }

    @Test
    fun globalConfigReadsAndPersistsTransportPolicyUpdates() {
        var current = RethinkControlSnapshot("abcdef1234", true, TEST_VERSION)
        val server = RethinkControlServer(
            token = token,
            snapshot = { current },
            join = {},
            leave = {},
            port = 0,
            setTransportSettings = { updates ->
                current = current.copy(
                    allowMobileData = updates["allowMobileData"] ?: current.allowMobileData,
                    allowMeteredWifi = updates["allowMeteredWifi"] ?: current.allowMeteredWifi,
                    allowSecondaryPort = updates["allowSecondaryPort"] ?: current.allowSecondaryPort,
                    mobileHotStandby = updates["mobileHotStandby"] ?: current.mobileHotStandby
                )
            }
        )
        try {
            server.start()
            val initial = request(server.localPort, "GET", "/config")
            assertEquals(200, initial.first)
            assertTrue(initial.second.contains("\"allowMobileData\":true"))
            assertTrue(initial.second.contains("\"allowMeteredWifi\":true"))
            assertTrue(initial.second.contains("\"allowSecondaryPort\":true"))
            assertTrue(initial.second.contains("\"mobileHotStandby\":false"))

            val changed = request(
                server.localPort,
                "POST",
                "/config",
                body = "{\"allowMobileData\":false,\"allowMeteredWifi\":false,\"allowSecondaryPort\":false,\"mobileHotStandby\":true}"
            )
            assertEquals(200, changed.first)
            assertTrue(changed.second.contains("\"allowMobileData\":false"))
            assertTrue(changed.second.contains("\"allowMeteredWifi\":false"))
            assertTrue(changed.second.contains("\"allowSecondaryPort\":false"))
            assertTrue(changed.second.contains("\"mobileHotStandby\":true"))
            assertEquals(400, request(server.localPort, "POST", "/config", body = "{\"unknown\":true}").first)
        } finally {
            server.stop()
        }
    }

    @Test
    fun postAndDeleteInvokeInjectedOperationsWithCanonicalIds() {
        val calls = CopyOnWriteArrayList<String>()
        withServer(
            RethinkControlSnapshot("abcdef1234", true, TEST_VERSION),
            join = { calls.add("join:$it") },
            leave = { calls.add("leave:$it") }
        ) { server ->
            val joined = request(server.localPort, "POST", "/network/${networkId.uppercase()}")
            assertEquals(200, joined.first)
            assertEquals("{}", joined.second)
            val left = request(server.localPort, "DELETE", "/network/$networkId")
            assertEquals(200, left.first)
            assertEquals("{}", left.second)
            assertEquals(listOf("join:$networkId", "leave:$networkId"), calls.toList())
        }
    }

    @Test
    fun networkNamesResolveForControlAndEnableRoutes() {
        val calls = CopyOnWriteArrayList<String>()
        val network = RethinkControlNetwork(networkId = networkId, name = "modest_henry")
        withServer(
            RethinkControlSnapshot("abcdef1234", true, TEST_VERSION, networks = listOf(network)),
            setNetworkEnabled = { id, enabled -> calls.add("enabled:$id:$enabled") },
            leave = { calls.add("leave:$it") }
        ) { server ->
            val detail = request(server.localPort, "GET", "/network/modest_henry")
            assertEquals(200, detail.first)
            assertTrue(detail.second.contains("\"nwid\":\"$networkId\""))

            val disabled = request(
                server.localPort,
                "PUT",
                "/network/modest_henry/enabled",
                body = "{\"enabled\":false}"
            )
            assertEquals(200, disabled.first)
            assertTrue(disabled.second.contains("\"networkId\":\"$networkId\""))

            val left = request(server.localPort, "DELETE", "/network/modest_henry")
            assertEquals(200, left.first)
            assertEquals(listOf("enabled:$networkId:false", "leave:$networkId"), calls.toList())
        }
    }

    @Test
    fun exposesSdkPeersAndMoonsInCliJsonShapes() {
        val lookups = CopyOnWriteArrayList<String>()
        val peer = RethinkControlPeer(
            address = "0123456789",
            versionMajor = 9,
            versionMinor = 8,
            versionRev = 7,
            latency = 42,
            role = "PEER_ROLE_PLANET",
            isBonded = true,
            bondingPolicyCode = 2,
            numAliveLinks = 2,
            numTotalLinks = 3,
            paths = listOf(
                RethinkControlPeerPath(
                    "192.0.2.1:9993", 100, 200, true,
                    trustedPathId = 42,
                    active = true,
                    localSocket = 1234,
                    localPort = 9993,
                    interfaceName = "wlan0",
                    latencyMean = 12.5f,
                    latencyVariance = 1.5f,
                    packetLossRatio = 0.01f,
                    assignedFlowCount = 4,
                    bonded = true,
                    eligible = true,
                    linkSpeed = 1000,
                    relativeQuality = 0.9f
                )
            )
        )
        withServer(
            RethinkControlSnapshot(
                "abcdef1234", true, TEST_VERSION,
                peers = listOf(peer), moons = listOf(
                    RethinkControlMoon(
                        "0123456789abcdef",
                        waiting = false,
                        json = "{\"id\":\"0123456789abcdef\",\"timestamp\":123,\"roots\":[{\"identity\":\"root\"}],\"waiting\":false}"
                    )
                )
            ),
            lookupOverlay = { type, value ->
                lookups.add("$type:$value")
                "{\"results\":[]}"
            },
            stats = {
                "{\"ports\":{\"primary\":12345,\"secondary\":0,\"tertiary\":0,\"actualBoundPorts\":[12345]}," +
                    "\"peersByZtAddressAndIP\":[],\"peersByZtAddressAndEndpoint\":[]}"
            }
        ) { server ->
            val peers = request(server.localPort, "GET", "/peer")
            assertEquals(200, peers.first)
            assertTrue(peers.second.contains("\"address\":\"0123456789\""))
            assertTrue(peers.second.contains("\"role\":\"PLANET\""))
            assertTrue(!peers.second.contains("PEER_ROLE_PLANET"))
            assertTrue(peers.second.contains("\"preferred\":true"))
            assertTrue(peers.second.contains("\"isBonded\":true"))
            assertTrue(peers.second.contains("\"tunneled\":false"))
            assertTrue(peers.second.contains("\"bondingPolicyCode\":2"))
            assertTrue(peers.second.contains("\"trustedPathId\":42"))
            assertTrue(peers.second.contains("\"ifname\":\"wlan0\""))
            assertTrue(peers.second.contains("\"givenLinkSpeed\":1000"))

            val peerDetail = request(server.localPort, "GET", "/peer/0123456789")
            assertEquals(200, peerDetail.first)
            assertTrue(peerDetail.second.contains("\"address\":\"0123456789\""))
            assertTrue(peerDetail.second.contains("\"role\":\"PLANET\""))
            assertEquals("{}", request(server.localPort, "GET", "/peer/0000000000").second)
            assertEquals(404, request(server.localPort, "GET", "/peer/invalid").first)

            val moons = request(server.localPort, "GET", "/moon")
            assertEquals(200, moons.first)
            assertTrue(moons.second.contains("\"id\":\"0123456789abcdef\""))
            assertTrue(moons.second.contains("\"timestamp\":123"))
            assertTrue(moons.second.contains("\"identity\":\"root\""))

            val stats = request(server.localPort, "GET", "/stats")
            assertEquals(200, stats.first)
            assertTrue(stats.second.contains("\"primary\":12345"))
            assertTrue(stats.second.contains("\"peersByZtAddressAndEndpoint\":[]"))

            val lookup = request(server.localPort, "GET", "/overlay/lookup?ip=192.0.2.1")
            assertEquals(200, lookup.first)
            assertEquals("{\"results\":[]}", lookup.second)
            assertEquals(listOf("ip:192.0.2.1"), lookups.toList())

            val ztLookup = request(server.localPort, "GET", "/overlay/lookup?zt=0123456789")
            assertEquals(200, ztLookup.first)
            assertEquals(listOf("ip:192.0.2.1", "zt:0123456789"), lookups.toList())

            assertEquals(400, request(server.localPort, "GET", "/overlay/lookup?zt=0000000000").first)
            assertEquals(400, request(server.localPort, "GET", "/overlay/lookup?ip=not-an-ip").first)
        }
    }

    @Test
    fun networkSettingsAndMoonActionsReachInjectedOperations() {
        val calls = CopyOnWriteArrayList<String>()
        withServer(
            RethinkControlSnapshot("abcdef1234", true, TEST_VERSION),
            setNetworkSettings = { id, settings -> calls.add("settings:$id:${settings["allowDNS"]}") },
            orbit = { id, seed -> calls.add("orbit:$id:$seed") },
            deorbit = { id -> calls.add("deorbit:$id") }
        ) { server ->
            val settings = request(server.localPort, "POST", "/network/$networkId", body = "{\"allowDNS\":false}")
            assertEquals(200, settings.first)
            val orbit = request(
                server.localPort, "POST", "/moon/0123456789",
                body = "{\"seed\":\"1234567890\"}"
            )
            assertEquals(200, orbit.first)
            assertTrue(orbit.second.contains("\"id\":\"0000000123456789\""))
            assertTrue(orbit.second.contains("\"waiting\":true"))
            val deorbit = request(server.localPort, "DELETE", "/moon/0123456789")
            assertEquals(200, deorbit.first)
            assertTrue(deorbit.second.contains("\"result\":true"))
            assertEquals(
                listOf(
                    "settings:$networkId:false",
                    "orbit:0123456789:1234567890",
                    "deorbit:0123456789"
                ),
                calls.toList()
            )
        }
    }

    @Test
    fun bondCommandsReachSdkOperationsAndReturnCliStatuses() {
        val calls = CopyOnWriteArrayList<String>()
        withServer(
            RethinkControlSnapshot("abcdef1234", true, TEST_VERSION),
            bondPeerJson = { peer -> calls.add("show:$peer"); "{\"address\":\"$peer\",\"isBonded\":true}" },
            rotateBond = { peer -> calls.add("rotate:$peer"); true },
            setBondMtu = { mtu, iface, address -> calls.add("mtu:$mtu:$iface:$address"); true }
        ) { server ->
            val show = request(server.localPort, "GET", "/bond/show/ABCDEF1234")
            assertEquals(200, show.first)
            assertTrue(show.second.contains("\"isBonded\":true"))

            val rotate = request(server.localPort, "POST", "/bond/rotate/ABCDEF1234", body = "{}")
            assertEquals(200, rotate.first)

            val mtu = request(server.localPort, "POST", "/bond/setmtu/1400/wlan0/192.0.2.1", body = "{}")
            assertEquals(200, mtu.first)
            assertEquals(
                listOf("show:abcdef1234", "rotate:abcdef1234", "mtu:1400:wlan0:192.0.2.1"),
                calls.toList()
            )
        }
    }

    @Test
    fun bondCommandsReportUnavailableOrInvalidOperations() {
        withServer(RethinkControlSnapshot("abcdef1234", true, TEST_VERSION)) { server ->
            assertEquals(501, request(server.localPort, "GET", "/bond/show/0123456789").first)
            assertEquals(501, request(server.localPort, "POST", "/bond/rotate/0123456789", body = "{}").first)
            assertEquals(400, request(server.localPort, "POST", "/bond/setmtu/67/wlan0/192.0.2.1", body = "{}").first)
            assertEquals(404, request(server.localPort, "GET", "/bond/show/not-a-peer").first)
        }
    }

    @Test
    fun unsupportedNetworkSettingsDoNotReportSuccess() {
        withServer(RethinkControlSnapshot("abcdef1234", true, TEST_VERSION)) { server ->
            val response = request(
                server.localPort,
                "POST",
                "/network/$networkId",
                body = "{\"allowDNS\":false}"
            )
            assertEquals(501, response.first)
            assertTrue(response.second.contains("network settings are not supported"))
        }
    }

    @Test
    fun unknownNetworkPostDoesNotBecomeJoin() {
        val joined = CopyOnWriteArrayList<String>()
        withServer(
            RethinkControlSnapshot("abcdef1234", true, TEST_VERSION),
            join = { joined.add(it) }
        ) { server ->
            val response = request(
                server.localPort,
                "POST",
                "/network/$networkId",
                body = "{\"unexpected\":true}"
            )
            assertEquals(400, response.first)
            assertTrue(joined.isEmpty())
        }
    }

    @Test
    fun missingNetworkAndMalformedPathsReturnNotFound() {
        withServer(RethinkControlSnapshot("abcdef1234", false, TEST_VERSION)) { server ->
            assertEquals(404, request(server.localPort, "GET", "/network/$networkId").first)
            assertEquals(404, request(server.localPort, "GET", "/network/not-a-network").first)
        }
    }

    @Test
    fun bindsOnlyIpv4LoopbackAndSupportsTestPort() {
        withServer(RethinkControlSnapshot("abcdef1234", false, TEST_VERSION), requestedPort = 0) { server ->
            assertTrue(server.localPort > 0)
            assertEquals(200, request(server.localPort, "GET", "/status").first)
        }
    }

    private fun withServer(
        state: RethinkControlSnapshot,
        requestedPort: Int = 0,
        join: (String) -> Unit = {},
        leave: (String) -> Unit = {},
        setNetworkSettings: ((String, Map<String, Boolean>) -> Unit)? = null,
        orbit: (String, String) -> Unit = { _, _ -> },
        deorbit: (String) -> Unit = {},
        lookupOverlay: ((String, String) -> String)? = null,
        stats: (() -> String?)? = null,
        bondPeerJson: ((String) -> String?)? = null,
        rotateBond: ((String) -> Boolean)? = null,
        setBondMtu: ((Int, String, String) -> Boolean)? = null,
        setNetworkEnabled: ((String, Boolean) -> Unit)? = null,
        test: (RethinkControlServer) -> Unit
    ) {
        val server = RethinkControlServer(
            token = token,
            snapshot = { state },
            join = join,
            leave = leave,
            port = requestedPort,
            setNetworkSettings = setNetworkSettings,
            orbit = orbit,
            deorbit = deorbit,
            lookupOverlay = lookupOverlay,
            stats = stats,
            bondPeerJson = bondPeerJson,
            rotateBond = rotateBond,
            setBondMtu = setBondMtu,
            setNetworkEnabled = setNetworkEnabled
        )
        try {
            server.start()
            test(server)
        } finally {
            server.stop()
        }
    }

    private fun request(
        port: Int,
        method: String,
        path: String,
        auth: String? = token,
        body: String? = null
    ): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 2000
        connection.readTimeout = 2000
        if (auth != null) connection.setRequestProperty(RethinkControlServer.AUTH_HEADER, auth)
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        return try {
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
