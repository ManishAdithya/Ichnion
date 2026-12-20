package dev.ichnion.common.net;

import dev.ichnion.common.net.FetchException.Code;
import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Syntax-level URL rules. Runs without network access, so the API can use it. Passing here is not enough to
 * connect: {@link EgressGuard} checks the resolved address at connect time.
 */
public class UrlPolicy {

    private static final int MAX_LENGTH = 2048;
    private static final List<String> INTERNAL_SUFFIXES = List.of(
            "localhost", "local", "internal", "intranet", "lan", "corp", "home", "home.arpa", "localdomain",
            "test", "example", "invalid", "onion");
    /** Dotted, decimal, octal and hexadecimal spellings of an IPv4 address. */
    private static final String NUMERIC_HOST = "(0x[0-9a-f]*|[0-9]+)(\\.(0x[0-9a-f]*|[0-9]+))*\\.?";

    private final Set<String> trustedAuthorities;

    /** @param trustedAuthorities "host:port" entries that skip the checks. For local fixture sites only. */
    public UrlPolicy(Set<String> trustedAuthorities) {
        this.trustedAuthorities = Set.copyOf(trustedAuthorities);
    }

    /** Returns the normalised URI (lower-case ASCII host, no fragment) or throws. */
    public URI validate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid("Enter a URL");
        }
        String value = raw.strip();
        if (value.length() > MAX_LENGTH) {
            throw invalid("The URL is longer than " + MAX_LENGTH + " characters");
        }
        if (value.chars().anyMatch(c -> c <= 0x20 || c == 0x7F || c == '\\')) {
            throw invalid("The URL contains spaces, control characters or backslashes");
        }
        URI uri;
        try {
            uri = toAsciiHost(value);
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw invalid("That is not a valid URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw invalid("Only http:// and https:// URLs can be monitored");
        }
        if (uri.getRawUserInfo() != null) {
            throw invalid("URLs with a username or password are not supported");
        }
        if (uri.getHost() == null) {
            throw invalid("The URL has no valid host name");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        if (!isTrusted(host, effectivePort(scheme, port))) {
            checkHost(host);
            if (port != -1 && port != 80 && port != 443) {
                throw new FetchException(Code.BLOCKED_DESTINATION, "Only ports 80 and 443 can be monitored");
            }
        }
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        return URI.create(scheme + "://" + host + (port == -1 ? "" : ":" + port) + path + query);
    }

    public boolean isTrusted(String host, int port) {
        return trustedAuthorities.contains(host.toLowerCase(Locale.ROOT) + ":" + port);
    }

    public static int effectivePort(String scheme, int port) {
        return port != -1 ? port : scheme.equalsIgnoreCase("https") ? 443 : 80;
    }

    private static void checkHost(String host) {
        if (host.startsWith("[") || host.matches(NUMERIC_HOST)) {
            throw new FetchException(Code.BLOCKED_DESTINATION, "Use a domain name, not an IP address");
        }
        String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        if (!name.contains(".") || INTERNAL_SUFFIXES.stream().anyMatch(s -> name.endsWith("." + s))) {
            throw new FetchException(Code.BLOCKED_DESTINATION, "That host is not on the public internet");
        }
    }

    /** java.net.URI rejects Unicode hosts, so convert the authority to punycode first. */
    private static URI toAsciiHost(String value) throws URISyntaxException {
        int start = value.indexOf("://");
        if (start < 0) {
            return new URI(value);
        }
        start += 3;
        int end = start;
        while (end < value.length() && "/?#".indexOf(value.charAt(end)) < 0) {
            end++;
        }
        String authority = value.substring(start, end);
        if (!authority.startsWith("[") && authority.chars().anyMatch(c -> c > 0x7F)) {
            int colon = authority.lastIndexOf(':');
            String host = colon < 0 ? authority : authority.substring(0, colon);
            authority = IDN.toASCII(host) + (colon < 0 ? "" : authority.substring(colon));
        }
        return new URI(new URI(value.substring(0, start) + authority + value.substring(end)).toASCIIString());
    }

    private static FetchException invalid(String message) {
        return new FetchException(Code.INVALID_URL, message);
    }
}
