package dev.ichnion.common.net;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.List;

/**
 * Decides whether an IP address is on the public internet, following the IANA special-purpose registries.
 * IPv6 is an allow-list: only global unicast (2000::/3), minus ranges that tunnel to or embed other addresses.
 */
public final class AddressPolicy {

    private record Range(byte[] prefix, int bits) {
        boolean contains(byte[] address) {
            int full = bits / 8;
            for (int i = 0; i < full; i++) {
                if (address[i] != prefix[i]) {
                    return false;
                }
            }
            int rest = bits % 8;
            if (rest == 0) {
                return true;
            }
            int mask = 0xFF << (8 - rest);
            return (address[full] & mask & 0xFF) == (prefix[full] & mask & 0xFF);
        }
    }

    private static final List<Range> BLOCKED_V4 = List.of(
            v4(0, 0, 0, 0, 8), v4(10, 0, 0, 0, 8), v4(100, 64, 0, 0, 10), v4(127, 0, 0, 0, 8),
            v4(168, 63, 129, 16, 32),                      // Azure platform endpoint, publicly numbered
            v4(169, 254, 0, 0, 16),                        // link-local, cloud metadata
            v4(172, 16, 0, 0, 12), v4(192, 0, 0, 0, 24), v4(192, 0, 2, 0, 24), v4(192, 88, 99, 0, 24),
            v4(192, 168, 0, 0, 16), v4(198, 18, 0, 0, 15), v4(198, 51, 100, 0, 24), v4(203, 0, 113, 0, 24),
            v4(224, 0, 0, 0, 4), v4(240, 0, 0, 0, 4));

    private static final Range GLOBAL_V6 = v6(0x2000, 0, 3);
    private static final List<Range> BLOCKED_V6 = List.of(
            v6(0x2001, 0x0000, 23),                        // protocol assignments, Teredo
            v6(0x2001, 0x0db8, 32),                        // documentation
            v6(0x2002, 0x0000, 16),                        // 6to4 embeds an IPv4 address
            v6(0x3fff, 0x0000, 20));                       // documentation

    private AddressPolicy() {
    }

    public static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            return BLOCKED_V4.stream().noneMatch(r -> r.contains(bytes));
        }
        // Java already turns IPv4-mapped IPv6 addresses into Inet4Address.
        return address instanceof Inet6Address
                && GLOBAL_V6.contains(bytes)
                && BLOCKED_V6.stream().noneMatch(r -> r.contains(bytes));
    }

    private static Range v4(int a, int b, int c, int d, int bits) {
        return new Range(new byte[] {(byte) a, (byte) b, (byte) c, (byte) d}, bits);
    }

    private static Range v6(int first, int second, int bits) {
        byte[] bytes = new byte[16];
        bytes[0] = (byte) (first >> 8);
        bytes[1] = (byte) first;
        bytes[2] = (byte) (second >> 8);
        bytes[3] = (byte) second;
        return new Range(bytes, bits);
    }
}
