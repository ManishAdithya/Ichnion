package dev.ichnion.common.net;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** DNS lookup, separated so tests can simulate rebinding. */
@FunctionalInterface
public interface HostResolver {
    InetAddress[] resolve(String host) throws UnknownHostException;
}
