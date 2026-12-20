package io.github.ravindren_sm.openstream.provider

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Optional serial number and device ID: validated, sealed with the settings, and sent only when set. */
class DeviceIdentityTest {

    private val portal = "http://portal.example.test/stalker_portal/c/"
    private val mac = "00:1A:79:00:00:01"

    @Test fun `request carries sn and device_id only when set`() {
        val bare = StalkerRequests.profile(StalkerRequests.Context(portal, mac))
        assertFalse("sn=" in bare.url || "device_id=" in bare.url || "device_id2=" in bare.url)

        val full = StalkerRequests.Context(portal, mac, serial = "SN123", deviceId = "ABCDEF")
        for (req in listOf(StalkerRequests.handshake(full), StalkerRequests.profile(full))) {
            assertTrue("sn=SN123" in req.url)
            assertTrue("device_id=ABCDEF" in req.url)
            assertTrue("device_id2=ABCDEF" in req.url)
        }
    }

    @Test fun `settings round trip keeps serial and device id`() {
        val s = (PortalSettings.validate(portal, mac, " SN123 ", "ABCDEF") as PortalSettings.Result.Valid).settings
        val back = PortalSettings.fromBytes(s.toBytes())!!
        assertEquals("SN123", back.serial)
        assertEquals("ABCDEF", back.deviceId)
        assertFalse("SN123" in s.toString())
    }

    @Test fun `old settings without the fields still load`() {
        val old = """{"portalUrl":"$portal","mac":"$mac"}""".toByteArray()
        val s = PortalSettings.fromBytes(old)!!
        assertEquals("", s.serial)
        assertEquals("", s.deviceId)
    }

    @Test fun `bad serial is rejected`() {
        val r = PortalSettings.validate(portal, mac, "bad serial!", "")
        assertIs<PortalSettings.Result.Invalid>(r)
        assertTrue(PortalSettings.Problem.SERIAL_BAD in r.problems)
    }
}
