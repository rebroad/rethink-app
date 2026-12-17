package com.celzero.bravedns.zerotier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroTierVpnRoutesTest {
    @Test
    fun `authorized enabled networks expose assigned addresses to Android VPN`() {
        val first = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            assignedAddresses = listOf("192.168.192.7/24")
        )
        val second = ZeroTierNetworkState(
            networkId = "8056c2e21c000002",
            configurationStatus = "OK",
            assignedAddresses = listOf("172.22.229.130/16")
        )

        assertEquals(
            listOf("172.22.229.130/16", "192.168.192.7/24"),
            zeroTierVpnAddresses(listOf(first, second)).map { it.cidr }
        )
        assertEquals(
            listOf("172.22.229.130/16"),
            zeroTierVpnAddresses(listOf(first.copy(enabled = false), second)).map { it.cidr }
        )
    }

    @Test
    fun `denied malformed and invalid-prefix addresses are not exposed`() {
        val network = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            assignedAddresses = listOf("192.168.192.7/24", "bad-address", "10.0.0.1/99")
        )
        val denied = network.copy(configurationStatus = "ACCESS DENIED")

        assertEquals(listOf("192.168.192.7/24"), zeroTierVpnAddresses(listOf(network)).map { it.cidr })
        assertEquals(emptyList<ZeroTierVpnAddress>(), zeroTierVpnAddresses(listOf(denied)))
    }

    @Test
    fun `default route is included only when an authorized network advertises it`() {
        val network = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            assignedAddresses = listOf("192.168.192.7/24")
        )

        assertEquals(
            listOf("192.168.192.0/24"),
            zeroTierVpnRoutes(listOf(network)).map { it.cidr }
        )
        assertEquals(
            listOf("192.168.192.0/24", "0.0.0.0/0"),
            zeroTierVpnRoutes(listOf(network.copy(routes = listOf("0.0.0.0/0@100"))))
                .map { it.cidr }
        )
    }

    @Test
    fun `lockdown accepts only configured authorized default routes for the destination family`() {
        val network = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            routes = listOf("0.0.0.0/0=192.168.192.3@100", "::/0@100")
        )

        assertEquals(
            false,
            zeroTierHasConfiguredDefaultRoute(listOf(network), emptySet(), 32)
        )
        assertEquals(
            true,
            zeroTierHasConfiguredDefaultRoute(listOf(network), setOf(network.networkId), 32)
        )
        assertEquals(
            true,
            zeroTierHasConfiguredDefaultRoute(listOf(network), setOf(network.networkId), 128)
        )
        assertEquals(
            false,
            zeroTierHasConfiguredDefaultRoute(listOf(network.copy(enabled = false)), setOf(network.networkId), 32)
        )
        assertEquals(
            false,
            zeroTierHasConfiguredDefaultRoute(listOf(network.copy(configurationStatus = "ACCESS DENIED")), setOf(network.networkId), 32)
        )
    }

    @Test
    fun `dns can use a configured ipv4 exit when no ipv6 exit is advertised`() {
        val ipv4Only = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            routes = listOf("0.0.0.0/0@100")
        )

        assertTrue(
            zeroTierHasConfiguredDefaultRouteForAnyAddressFamily(
                listOf(ipv4Only),
                setOf(ipv4Only.networkId)
            )
        )
        assertTrue(zeroTierHasConfiguredDefaultRoute(listOf(ipv4Only), setOf(ipv4Only.networkId), 32))
        assertFalse(zeroTierHasConfiguredDefaultRoute(listOf(ipv4Only), setOf(ipv4Only.networkId), 128))
        assertFalse(zeroTierHasConfiguredDefaultRouteForAnyAddressFamily(listOf(ipv4Only), emptySet()))
    }

    @Test
    fun `unauthorized network does not contribute routes or assigned prefixes`() {
        val denied = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "ACCESS DENIED",
            assignedAddresses = listOf("192.168.192.7/24"),
            routes = listOf("0.0.0.0/0@0")
        )

        assertEquals(emptyList<ZeroTierVpnRoute>(), zeroTierVpnRoutes(listOf(denied)))
    }

    @Test
    fun `managed route policy can suppress routes without removing assigned interface address`() {
        val network = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            assignedAddresses = listOf("192.168.192.7/24"),
            routes = listOf("10.0.0.0/8@100"),
            routedDestinations = emptyList()
        )

        assertEquals(listOf("192.168.192.7/24"), zeroTierVpnAddresses(listOf(network)).map { it.cidr })
        assertEquals(emptyList<ZeroTierVpnRoute>(), zeroTierVpnRoutes(listOf(network)))
        assertEquals(
            emptyList<ZeroTierVpnAddress>(),
            zeroTierVpnAddresses(listOf(network.copy(managedAddresses = emptyList())))
        )
    }

    @Test
    fun `independent networks contribute routes and disabling one preserves the other`() {
        val first = ZeroTierNetworkState(
            networkId = "8056c2e21c000001",
            configurationStatus = "OK",
            assignedAddresses = listOf("192.168.192.7/24")
        )
        val second = ZeroTierNetworkState(
            networkId = "8056c2e21c000002",
            configurationStatus = "OK",
            assignedAddresses = listOf("10.10.0.7/24")
        )
        assertEquals(
            setOf("192.168.192.0/24", "10.10.0.0/24"),
            zeroTierVpnRoutes(listOf(first, second)).map { it.cidr }.toSet()
        )
        assertEquals(
            listOf("10.10.0.0/24"),
            zeroTierVpnRoutes(listOf(first.copy(enabled = false), second)).map { it.cidr }
        )
    }

    @Test
    fun `duplicate targets choose lowest metric then network id`() {
        val routes = zeroTierVpnRoutes(
            listOf(
                ZeroTierNetworkState(
                    networkId = "ffffffffffffffff",
                    configurationStatus = "OK",
                    routes = listOf("10.0.0.0/24@5")
                ),
                ZeroTierNetworkState(
                    networkId = "8056c2e21c000001",
                    configurationStatus = "OK",
                    routes = listOf("10.0.0.0/24@5")
                ),
                ZeroTierNetworkState(
                    networkId = "0000000000000001",
                    configurationStatus = "OK",
                    routes = listOf("10.0.0.0/24@10")
                )
            )
        )

        assertEquals(1, routes.size)
        assertEquals("8056c2e21c000001", routes.single().networkId)
    }
}
