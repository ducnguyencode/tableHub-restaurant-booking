package com.security;

import com.common.ApiException;

import java.nio.charset.StandardCharsets;

// BCrypt only looks at the first 72 BYTES. @Size counts characters, and one Vietnamese letter can take 2-3 bytes,
// so the byte length has to be checked separately.
public final class PasswordPolicy {

    private static final int BCRYPT_MAX_BYTES = 72;

    private PasswordPolicy() {
    }

    public static boolean fitsBcrypt(String rawPassword) {
        return rawPassword.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }

    public static void requireFitsBcrypt(String rawPassword) {
        if (!fitsBcrypt(rawPassword)) {
            throw ApiException.badRequest("PASSWORD_TOO_LONG",
                "Password must be at most " + BCRYPT_MAX_BYTES + " bytes (accented characters count as 2-3 bytes)");
        }
    }
}
