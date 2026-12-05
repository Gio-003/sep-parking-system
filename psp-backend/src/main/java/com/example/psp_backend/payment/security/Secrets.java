package com.example.psp_backend.payment.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Poređenje tajni u konstantnom vremenu, preko SHA-256 (iste dužine bez obzira na ulaz). */
final class Secrets {

    private Secrets() {
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 nije dostupan", e);
        }
    }

    static boolean equal(String a, String b) {
        return MessageDigest.isEqual(sha256(a), sha256(b));
    }
}
