package com.celzero.bravedns.zerotier

import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroTierUnderlaySelectionTest {
    private val wifi = ZeroTierUnderlayCandidate("wifi", isWifi = true, isCellular = false, allowed = true)
    private val cellular = ZeroTierUnderlayCandidate("cellular", isWifi = false, isCellular = true, allowed = true)

    @Test
    fun hotStandbyOffUsesOnlyPreferredNetwork() {
        assertEquals(listOf("wifi"), selectZeroTierUnderlays(listOf(wifi, cellular), mobileHotStandby = false))
    }

    @Test
    fun hotStandbyOnKeepsCellularBehindWifi() {
        assertEquals(listOf("wifi", "cellular"), selectZeroTierUnderlays(listOf(wifi, cellular), mobileHotStandby = true))
    }

    @Test
    fun ineligibleCellularIsNotSelectedAsStandby() {
        val inactiveCellular = cellular.copy(allowed = false)
        assertEquals(listOf("wifi"), selectZeroTierUnderlays(listOf(wifi, inactiveCellular), mobileHotStandby = true))
    }

    @Test
    fun cellularPrimaryDoesNotAddAnotherStandby() {
        assertEquals(listOf("cellular"), selectZeroTierUnderlays(listOf(cellular, wifi), mobileHotStandby = true))
    }
}
