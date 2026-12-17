package org.jahia.modules.formidable.offline;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * The key a client is rate-limited on. An IPv4 address is its own key. An IPv6 address is cut to its /64 prefix: one
 * subscriber is normally given a whole /64, so keying on the full address would let a single client rotate through
 * billions of addresses and never meet a limit.
 *
 * <p>Pure; thread-safe. Only an address literal is ever parsed, never a host name, so there is no DNS lookup.</p>
 */
final class ClientAddress {

    private static final int PREFIX_BYTES = 8;

    private ClientAddress() {
    }

    /**
     * @param address the address the servlet container reports, may be {@code null}
     * @return the limiter key: the address, or its /64 prefix in hex followed by {@code /64} for IPv6
     */
    static String key(String address) {
        if (address == null || address.indexOf(':') < 0) {
            return String.valueOf(address);
        }
        try {
            // getByName on a literal containing ':' parses it as IPv6 and never queries a name server
            byte[] bytes = InetAddress.getByName(address).getAddress();
            if (bytes.length != 16) {
                return address;
            }
            StringBuilder prefix = new StringBuilder();
            for (int i = 0; i < PREFIX_BYTES; i++) {
                prefix.append(String.format("%02x", bytes[i] & 0xff));
            }
            return prefix + "/64";
        } catch (UnknownHostException e) {
            return address;
        }
    }
}
