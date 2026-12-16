package dev.whooslizi.wristnav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GadgetbridgeLinkTest {
    @Test fun macNormalization() {
        assertEquals("AA:BB:CC:DD:EE:FF", GadgetbridgeLink.normalizeMac(" aa-bb-cc-dd-ee-ff "))
        assertEquals("AA:BB:CC:DD:EE:FF", GadgetbridgeLink.normalizeMac("aabbccddeeff"))
        assertTrue(GadgetbridgeLink.isMac(GadgetbridgeLink.normalizeMac("aa:bb:cc:dd:ee:ff")))
        assertFalse(GadgetbridgeLink.isMac(GadgetbridgeLink.normalizeMac("band")))
    }
}
