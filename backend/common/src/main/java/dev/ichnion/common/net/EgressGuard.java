package dev.ichnion.common.net;

import dev.ichnion.common.net.FetchException.Code;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A forward proxy bound to loopback that every request for a user-submitted page goes through, whether it comes
 * from the HTTP client or from Chromium.
 *
 * <p>It resolves the host once, rejects it unless every address is public, and connects to one of those same
 * addresses. Because the check and the connection use a single DNS answer there is no window for rebinding. TLS
 * stays end to end between the client and the site, so certificates are still verified against the real host name.
 */
public class EgressGuard implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(EgressGuard.class);
    /** Marks replies written by the guard itself, so a refusal is not mistaken for the site's own 403. */
    static final String REPLY_HEADER = "x-ichnion-egress";

    private static final int MAX_HEAD_BYTES = 32 * 1024;
    private static final int MAX_CONNECTIONS = 128;
    private static final Set<String> HOP_HEADERS = Set.of(
            "host", "connection", "keep-alive", "upgrade", "http2-settings", "te", "trailer", "transfer-encoding",
            "content-length", "proxy-connection", "proxy-authorization");

    private final UrlPolicy policy;
    private final HostResolver resolver;
    private final int connectTimeoutMs;
    private final int idleTimeoutMs;
    private final long maxBytesPerConnection;
    private final ServerSocket server = new ServerSocket();
    private final Semaphore permits = new Semaphore(MAX_CONNECTIONS);

    public EgressGuard(UrlPolicy policy, HostResolver resolver, int connectTimeoutMs, int idleTimeoutMs,
                       long maxBytesPerConnection) throws IOException {
        this.policy = policy;
        this.resolver = resolver;
        this.connectTimeoutMs = connectTimeoutMs;
        this.idleTimeoutMs = idleTimeoutMs;
        this.maxBytesPerConnection = maxBytesPerConnection;
        server.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0));
        Thread.ofPlatform().daemon().name("egress-guard").start(this::acceptLoop);
    }

    public InetSocketAddress address() {
        return (InetSocketAddress) server.getLocalSocketAddress();
    }

    /** Resolves a host and returns its addresses if all of them are public. */
    public InetAddress[] resolvePublic(String host, int port) {
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (UnknownHostException e) {
            throw new FetchException(Code.DNS_FAILURE, "The host name " + host + " could not be found", e);
        }
        if (policy.isTrusted(host, port)) {
            return addresses;
        }
        for (InetAddress address : addresses) {
            // One private answer condemns the host: a mixed answer is how rebinding starts.
            if (!AddressPolicy.isPublic(address)) {
                log.warn("Blocked destination {} resolving to {}", host, address.getHostAddress());
                throw new FetchException(Code.BLOCKED_DESTINATION, "That host is not on the public internet");
            }
        }
        return addresses;
    }

    private Socket connect(String host, int port) throws IOException {
        // Re-applies the syntax rules too, because Chromium sends its sub-resource requests straight here.
        policy.validate((port == 443 ? "https://" : "http://") + host + (port == 443 || port == 80 ? "" : ":" + port));
        IOException last = new IOException("No address for " + host);
        for (InetAddress address : resolvePublic(host, port)) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(address, port), connectTimeoutMs);
                socket.setSoTimeout(idleTimeoutMs);
                return socket;
            } catch (IOException e) {
                socket.close();
                last = e;
            }
        }
        throw last;
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                Socket client = server.accept();
                if (!permits.tryAcquire()) {
                    client.close();
                    continue;
                }
                Thread.ofVirtual().start(() -> {
                    try (client) {
                        client.setSoTimeout(idleTimeoutMs);
                        handle(client);
                    } catch (IOException | RuntimeException e) {
                        log.debug("Egress connection ended: {}", e.toString());
                    } finally {
                        permits.release();
                    }
                });
            } catch (IOException e) {
                if (!server.isClosed()) {
                    log.warn("Egress guard accept failed", e);
                }
            }
        }
    }

    private void handle(Socket client) throws IOException {
        String[] lines = readHead(client.getInputStream()).split("\r\n");
        String[] request = lines[0].split(" ");
        if (request.length != 3) {
            reply(client, "400 Bad Request");
            return;
        }
        boolean tunnel = request[0].equals("CONNECT");
        if (!tunnel && !request[0].equals("GET") && !request[0].equals("HEAD")) {
            reply(client, "405 Method Not Allowed");
            return;
        }
        String host;
        int port;
        String originHead = null;
        try {
            if (tunnel) {
                int colon = request[1].lastIndexOf(':');
                host = request[1].substring(0, colon);
                port = Integer.parseInt(request[1].substring(colon + 1));
            } else {
                URI uri = URI.create(request[1]);
                host = uri.getHost();
                port = UrlPolicy.effectivePort(uri.getScheme(), uri.getPort());
                originHead = originHead(request[0], uri, lines);
            }
        } catch (RuntimeException e) {
            reply(client, "400 Bad Request");
            return;
        }

        Socket upstream;
        try {
            upstream = connect(host, port);
        } catch (FetchException e) {
            reply(client, "403 Forbidden");
            return;
        } catch (IOException e) {
            reply(client, "502 Bad Gateway");
            return;
        }
        try (upstream) {
            if (tunnel) {
                reply(client, null);
                Thread.ofVirtual().start(() -> {
                    try {
                        pipe(client.getInputStream(), upstream.getOutputStream());
                        upstream.shutdownOutput();
                    } catch (IOException e) {
                        closeQuietly(upstream);
                    }
                });
            } else {
                upstream.getOutputStream().write(originHead.getBytes(StandardCharsets.ISO_8859_1));
            }
            pipe(upstream.getInputStream(), client.getOutputStream());
        }
    }

    /** Absolute-form to origin-form. Host comes from the URL, and each connection carries exactly one request. */
    private static String originHead(String method, URI uri, String[] lines) {
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        StringBuilder out = new StringBuilder(method).append(' ').append(path);
        if (uri.getRawQuery() != null) {
            out.append('?').append(uri.getRawQuery());
        }
        out.append(" HTTP/1.1\r\nHost: ").append(uri.getRawAuthority()).append("\r\nConnection: close\r\n");
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0 && !HOP_HEADERS.contains(lines[i].substring(0, colon).strip().toLowerCase(Locale.ROOT))) {
                out.append(lines[i]).append("\r\n");
            }
        }
        return out.append("\r\n").toString();
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int b = in.read();
            if (b < 0 || head.size() >= MAX_HEAD_BYTES) {
                throw new IOException("Incomplete or oversized request head");
            }
            head.write(b);
            matched = b == "\r\n\r\n".charAt(matched) ? matched + 1 : b == '\r' ? 1 : 0;
        }
        return head.toString(StandardCharsets.ISO_8859_1);
    }

    private void pipe(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long total = 0;
        int n;
        while ((n = in.read(buffer)) >= 0) {
            total += n;
            if (total > maxBytesPerConnection) {
                throw new IOException("Connection exceeded its byte limit");
            }
            out.write(buffer, 0, n);
            out.flush();
        }
    }

    /** A null status opens a tunnel. */
    private static void reply(Socket client, String status) throws IOException {
        String head = status == null
                ? "HTTP/1.1 200 Connection Established\r\n\r\n"
                : "HTTP/1.1 " + status + "\r\n" + REPLY_HEADER + ": " + status.substring(0, 3) + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
        client.getOutputStream().write(head.getBytes(StandardCharsets.US_ASCII));
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Nothing useful to do.
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
