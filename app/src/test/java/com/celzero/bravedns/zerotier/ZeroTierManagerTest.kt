package com.celzero.bravedns.zerotier

import com.celzero.bravedns.control.RethinkCliAppPolicy
import java.net.InetSocketAddress
import com.celzero.bravedns.service.FirewallManager
import com.zerotier.sdk.NodeStatus
import com.zerotier.sdk.VirtualNetworkConfig
import com.zerotier.sdk.VirtualNetworkConfigOperation
import com.zerotier.sdk.VirtualNetworkRoute
import com.zerotier.sdk.VirtualNetworkStatus
import com.zerotier.sdk.VirtualNetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZeroTierManagerTest {
    @get:Rule val temp = TemporaryFolder()
    private val networkId = "8056c2e21c000001"

    @Test fun `CLI network policies map to the allowed network class`() {
        assertEquals(
            FirewallManager.ConnectionStatus.METERED,
            RethinkCliAppPolicy.fromCli("unmetered-only")
        )
        assertEquals("unmetered-only", RethinkCliAppPolicy.toCli(FirewallManager.ConnectionStatus.METERED))
        assertEquals("unmetered", RethinkCliAppPolicy.allowedNetwork(FirewallManager.ConnectionStatus.METERED))

        assertEquals(
            FirewallManager.ConnectionStatus.UNMETERED,
            RethinkCliAppPolicy.fromCli("metered")
        )
        assertEquals("metered", RethinkCliAppPolicy.toCli(FirewallManager.ConnectionStatus.UNMETERED))
        assertEquals("metered", RethinkCliAppPolicy.allowedNetwork(FirewallManager.ConnectionStatus.UNMETERED))
        assertNull(RethinkCliAppPolicy.fromCli("metered-only"))
    }

    @Test fun `network id parser accepts only 16 hex digits`() {
        assertEquals(0x8056c2e21c000001UL.toLong(), ZeroTierManager.parseNetworkId("8056c2e21c000001"))
        assertEquals(0x8056c2e21c000001UL.toLong(), ZeroTierManager.parseNetworkId(" 0x8056C2E21C000001 "))
        assertNull(ZeroTierManager.parseNetworkId("8056c2e21c00000"))
        assertNull(ZeroTierManager.parseNetworkId("8056c2e21c00000g"))
    }

    @Test fun `QR scanner accepts a network ID or a share URL containing one ID`() {
        assertEquals("8056c2e21c000001", ZeroTierQrCode.networkId("8056C2E21C000001"))
        assertEquals(
            "8056c2e21c000001",
            ZeroTierQrCode.networkId("https://joinzt.com/addnetwork?nwid=8056C2E21C000001")
        )
        assertNull(ZeroTierQrCode.networkId("not a network ID"))
        assertNull(ZeroTierQrCode.networkId("8056c2e21c000001 and 8056c2e21c000002"))
    }

    @Test fun `formats network and host ids as fixed width lowercase hex`() {
        assertEquals("000000000000000a", ZeroTierManager.formatNetworkId(10))
        assertEquals("0123456789", ZeroTierManager.formatHostId(0x7f0123456789L))
    }

    @Test fun `datastore round trips data and rejects traversal`() {
        val root = temp.newFolder("zt")
        val store = ZeroTierDataStore(root)
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertEquals(0, store.put("identity.secret", bytes, true))
        val buffer = ByteArray(8)
        assertEquals(4L, ZeroTierDataStore(root).get("identity.secret", buffer))
        assertTrue(buffer.copyOfRange(0, 4).contentEquals(bytes))
        assertEquals(-1L, store.get("missing", buffer))
        assertEquals(-2L, store.get("../outside", buffer))
        assertEquals(-2, store.put("../outside", bytes, true))
    }

    @Test fun `node identity secret survives datastore recreation`() {
        val root = temp.newFolder("identity")
        val identity = ByteArray(128) { (it * 13).toByte() }
        assertEquals(0, ZeroTierDataStore(root).put("identity.secret", identity, true))

        val restored = ByteArray(identity.size)
        assertEquals(identity.size.toLong(), ZeroTierDataStore(root).get("identity.secret", restored))
        assertTrue(identity.contentEquals(restored))
    }

    @Test fun `node connectivity and network authorization remain independent`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val authorized = networkConfig(VirtualNetworkStatus.NETWORK_STATUS_OK)
        val waiting = zeroTierNetworkStates(listOf(id, id + 1), listOf(authorized))
        assertEquals("OK", waiting[0].configurationStatus)
        assertEquals("Waiting for configuration", waiting[1].configurationStatus)

        val offlineNode = zeroTierState(NodeStatus(0x7f0123456789L, "public", "secret", false), waiting)
        assertEquals(false, offlineNode.online)
        assertEquals("0123456789", offlineNode.hostId)
        assertEquals("OK", offlineNode.networks[0].configurationStatus)

        val denied = zeroTierNetworkStates(
            listOf(id),
            listOf(networkConfig(VirtualNetworkStatus.NETWORK_STATUS_ACCESS_DENIED))
        )
        val onlineNode = zeroTierState(NodeStatus(0x7f0123456789L, "public", "secret", true), denied)
        assertEquals(true, onlineNode.online)
        assertEquals("ACCESS DENIED", onlineNode.networks.single().configurationStatus)
    }

    @Test fun `unapproved network prefixes are not exposed to routing`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val denied = networkConfig(
            VirtualNetworkStatus.NETWORK_STATUS_ACCESS_DENIED,
            arrayOf(InetSocketAddress("192.168.192.7", 24)),
            arrayOf(VirtualNetworkRoute(InetSocketAddress("0.0.0.0", 0), null, 0, 0))
        )

        val state = zeroTierNetworkStates(listOf(id), listOf(denied)).single()
        assertEquals("ACCESS DENIED", state.configurationStatus)
        assertEquals(emptyList<String>(), state.assignedAddresses)
        assertEquals(emptyList<String>(), state.routes)
    }

    @Test fun `network SSO metadata is preserved for CLI responses`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val config = VirtualNetworkConfig(
            id, 0xaabbccddeeffL, "test network", VirtualNetworkStatus.NETWORK_STATUS_OK,
            VirtualNetworkType.NETWORK_TYPE_PRIVATE, 2800, false, false, true, 0, 1L,
            emptyArray(), emptyArray(), null, true, "https://login.example.test/auth", 1760000000000L
        )

        val network = zeroTierNetworkStates(listOf(id), listOf(config)).single()

        assertTrue(network.ssoEnabled)
        assertEquals("https://login.example.test/auth", network.authenticationURL)
        assertEquals(1760000000000L, network.authenticationExpiryTime)
    }

    @Test fun `network CLI state preserves SDK device and controller fields`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val config = VirtualNetworkConfig(
            id, 0xaabbccddeeffL, "test network", VirtualNetworkStatus.NETWORK_STATUS_OK,
            VirtualNetworkType.NETWORK_TYPE_PRIVATE, 2800, true, true, false, -10, 42L,
            emptyArray(), emptyArray(), null
        )

        val network = zeroTierNetworkStates(listOf(id), listOf(config)).single()

        assertTrue(network.dhcp)
        assertTrue(network.bridge)
        assertEquals(false, network.broadcastEnabled)
        assertEquals(-10, network.portError)
        assertEquals(42L, network.netconfRevision)
    }

    @Test fun `packet adapter clears unauthorized configuration and installs approved routes`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        var configuredRoutes = ""
        var configureCount = 0
        var clearCount = 0
        var configureResult = true
        val adapter = AndroidZeroTierPacketAdapter()
        adapter.attachTunnel(object : ZeroTierTunnelApi {
            override fun configureZeroTier(
                networkId: String,
                mac: String,
                addressesCsv: String,
                routesCsv: String,
                frameSink: (String, ByteArray) -> Unit
            ): Boolean {
                configureCount++
                configuredRoutes = routesCsv
                return configureResult
            }

            override fun injectZeroTierFrame(networkId: String, frame: ByteArray): Boolean = true
            override fun clearZeroTier(networkId: String): Boolean {
                clearCount++
                return true
            }
        })

        val denied = networkConfig(
            VirtualNetworkStatus.NETWORK_STATUS_ACCESS_DENIED,
            arrayOf(InetSocketAddress("192.168.192.7", 24)),
            arrayOf(VirtualNetworkRoute(InetSocketAddress("0.0.0.0", 0), null, 0, 0))
        )
        adapter.onNetworkConfiguration(
            id,
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_UP,
            denied
        )
        assertEquals(0, configureCount)
        assertEquals(1, clearCount)
        assertFalse(adapter.isNetworkConfigured(networkId))

        val authorized = networkConfig(
            VirtualNetworkStatus.NETWORK_STATUS_OK,
            arrayOf(InetSocketAddress("192.168.192.7", 24)),
            arrayOf(VirtualNetworkRoute(InetSocketAddress("0.0.0.0", 0), null, 0, 0))
        )
        adapter.onNetworkConfiguration(
            id,
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_CONFIG_UPDATE,
            authorized
        )
        assertEquals(1, configureCount)
        assertEquals("0.0.0.0/0@0", configuredRoutes)
        assertTrue(adapter.isNetworkConfigured(networkId))

        configureResult = false
        adapter.onNetworkConfiguration(
            id,
            VirtualNetworkConfigOperation.VIRTUAL_NETWORK_CONFIG_OPERATION_CONFIG_UPDATE,
            authorized
        )
        assertFalse(adapter.isNetworkConfigured(networkId))
    }

    @Test fun `network state exposes human readable controller name`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val config = networkConfig(VirtualNetworkStatus.NETWORK_STATUS_OK)
        val state = zeroTierNetworkStates(listOf(id), listOf(config)).single()
        assertEquals("test network", state.name)
        assertEquals(networkId, state.networkId)
    }

    @Test fun `sdk socket target keeps prefix rather than socket port`() {
        assertEquals("10.1.2.0/24", ZeroTierManager.socketCidr(InetSocketAddress("10.1.2.0", 24)))
        assertEquals("0.0.0.0/0", ZeroTierManager.socketCidr(InetSocketAddress("0.0.0.0", 0)))
    }

    @Test fun `assigned ipv4 subscribes to broadcast with host-order address adi`() {
        val subscription = ZeroTierManager.resolutionGroup(InetSocketAddress("192.168.1.10", 24))!!
        assertEquals(0xffffffffffffL, subscription.mac)
        assertEquals(0xc0a8010aL, subscription.adi)
    }

    @Test fun `restored network config rebuilds address resolution subscriptions`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val config = networkConfig(
            VirtualNetworkStatus.NETWORK_STATUS_OK,
            arrayOf(InetSocketAddress("192.168.192.7", 24))
        )

        assertEquals(
            setOf(ZeroTierMulticastSubscription(0xffffffffffffL, 0xc0a8c007L)),
            ZeroTierManager.multicastSubscriptions(listOf(config))[id]
        )
    }

    @Test fun `non-authorized restored network config has no address resolution subscriptions`() {
        val id = ZeroTierManager.parseNetworkId(networkId)!!
        val config = networkConfig(
            VirtualNetworkStatus.NETWORK_STATUS_ACCESS_DENIED,
            arrayOf(InetSocketAddress("192.168.192.7", 24))
        )

        assertEquals(emptySet<ZeroTierMulticastSubscription>(), ZeroTierManager.multicastSubscriptions(listOf(config))[id])
    }

    @Test fun `assigned ipv6 subscribes to solicited-node multicast mac`() {
        val subscription = ZeroTierManager.resolutionGroup(InetSocketAddress("2001:db8::12:34:ab:cd:ef", 64))!!
        assertEquals(0x3333ffcd00efL, subscription.mac)
        assertEquals(0L, subscription.adi)
    }

    @Test fun `ethernet frame conversion preserves macs ethertype vlan and payload`() {
        val payload = byteArrayOf(0x45, 0, 0, 1)
        val frame = AndroidZeroTierPacketAdapter.ethernetFrame(
            0x001122334455L, 0xaabbccddeeffL, 0x0800, 42, payload
        )
        assertEquals(18 + payload.size, frame.size)
        assertEquals(0x00, frame[0].toInt() and 0xff)
        assertEquals(0x55, frame[5].toInt() and 0xff)
        assertEquals(0xaa, frame[6].toInt() and 0xff)
        assertEquals(0xff, frame[11].toInt() and 0xff)
        assertEquals(0x81, frame[12].toInt() and 0xff)
        assertEquals(0x00, frame[13].toInt() and 0xff)
        assertEquals(42, (((frame[14].toInt() and 0xff) shl 8) or (frame[15].toInt() and 0xff)) and 0xfff)
        assertEquals(0x0800, ((frame[16].toInt() and 0xff) shl 8) or (frame[17].toInt() and 0xff))
        assertTrue(frame.copyOfRange(18, frame.size).contentEquals(payload))
    }

    private fun networkConfig(
        status: VirtualNetworkStatus,
        addresses: Array<InetSocketAddress> = emptyArray(),
        routes: Array<VirtualNetworkRoute> = emptyArray()
    ) = VirtualNetworkConfig(
        ZeroTierManager.parseNetworkId(networkId)!!,
        0xaabbccddeeffL,
        "test network",
        status,
        VirtualNetworkType.NETWORK_TYPE_PRIVATE,
        2800,
        false,
        false,
        true,
        0,
        1L,
        addresses,
        routes,
        null
    )
}
