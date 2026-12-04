package com.celzero.bravedns.zerotier

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroTierNetworkPolicyTest {
    @Test
    fun bothRestrictionsAllowOnlyUnmeteredWifi() {
        assertTrue(isZeroTierUnderlayAllowed(true, false, false, true, true, false, false))
        assertFalse(isZeroTierUnderlayAllowed(true, false, true, true, true, false, false))
        assertFalse(isZeroTierUnderlayAllowed(false, true, false, true, true, false, false))
        assertFalse(isZeroTierUnderlayAllowed(false, false, false, true, true, false, false))
    }

    @Test
    fun mobileAndMeteredWifiCanBeControlledIndependently() {
        assertFalse(isZeroTierUnderlayAllowed(false, true, true, true, true, false, true))
        assertTrue(isZeroTierUnderlayAllowed(false, true, true, true, true, true, false))
        assertFalse(isZeroTierUnderlayAllowed(true, false, true, true, true, true, false))
        assertTrue(isZeroTierUnderlayAllowed(true, false, true, true, true, true, true))
    }

    @Test
    fun rejectsCellularNetworksWithoutValidatedInternet() {
        assertFalse(isZeroTierUnderlayAllowed(false, true, false, false, true, true, false))
        assertFalse(isZeroTierUnderlayAllowed(false, true, false, true, false, true, false))
        assertTrue(isZeroTierUnderlayAllowed(false, true, false, true, true, true, false))
    }
}
