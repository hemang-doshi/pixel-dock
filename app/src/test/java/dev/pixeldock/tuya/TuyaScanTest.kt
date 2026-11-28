package dev.pixeldock.tuya

import org.junit.Assert.assertEquals
import org.junit.Test

/** The unicast fallback probes every host in the phone's subnet; the range has to be exact. */
class TuyaScanTest {
    @Test fun subnetHostsCoversTheUsableRange() {
        val hosts = TuyaLan.subnetHosts("10.1.20.116", 19).toList()
        assertEquals(8190, hosts.size)
        assertEquals("10.1.0.1", hosts.first())
        assertEquals("10.1.31.254", hosts.last())
    }

    @Test fun slash24Has254Hosts() {
        val hosts = TuyaLan.subnetHosts("10.0.0.7", 24).toList()
        assertEquals(254, hosts.size)
        assertEquals("10.0.0.1", hosts.first())
        assertEquals("10.0.0.254", hosts.last())
    }

    @Test fun longToIpRoundTrips() {
        assertEquals("192.168.1.150", TuyaLan.longToIp(0xC0A80196))
    }
}
