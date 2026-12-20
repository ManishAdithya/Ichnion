package dev.ichnion.api.security;

import dev.ichnion.common.engine.Hashing;
import java.security.SecureRandom;
import java.util.Base64;

/** Random secrets. Only their hashes are stored. */
public final class Tokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Tokens() {
    }

    public static String create(int bytes) {
        byte[] value = new byte[bytes];
        RANDOM.nextBytes(value);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    public static String hash(String token) {
        return Hashing.sha256(token);
    }
}
