package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ClientAddressTest {

    @Test
    void anIpv4AddressIsItsOwnKey() {
        assertEquals("203.0.113.9", ClientAddress.key("203.0.113.9"));
    }

    @Test
    void anIpv6AddressIsKeyedOnItsSlash64() {
        assertEquals(ClientAddress.key("2001:db8:1:2:aaaa:bbbb:cccc:dddd"), ClientAddress.key("2001:db8:1:2:1::9"));
        assertNotEquals(ClientAddress.key("2001:db8:1:2::1"), ClientAddress.key("2001:db8:1:3::1"));
        assertEquals("20010db800010002/64", ClientAddress.key("2001:db8:1:2::1"));
    }

    @Test
    void anUnreadableValueIsKeptAsIs() {
        assertEquals("null", ClientAddress.key(null));
        assertEquals("not:an:address:at:all:x", ClientAddress.key("not:an:address:at:all:x"));
    }
}
