package com.celzero.bravedns.zerotier

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroTierNetworkPolicyTest {
    @Test
    fun bothRestrictionsAllowOnlyUnmeteredWifi() {
        assertTrue(isZeroTierUnderlayAllowed(true, false, false, false, false))
        assertFalse(isZeroTierUnderlayAllowed(true, false, true, false, false))
        assertFalse(isZeroTierUnderlayAllowed(false, true, false, false, false))
        assertFalse(isZeroTierUnderlayAllowed(false, false, false, false, false))
    }

    @Test
    fun mobileAndMeteredWifiCanBeControlledIndependently() {
        assertFalse(isZeroTierUnderlayAllowed(false, true, true, false, true))
        assertTrue(isZeroTierUnderlayAllowed(false, true, true, true, false))
        assertFalse(isZeroTierUnderlayAllowed(true, false, true, true, false))
        assertTrue(isZeroTierUnderlayAllowed(true, false, true, true, true))
    }
}
