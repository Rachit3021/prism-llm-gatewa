
package com.prism.security;

// Imports Spring's annotation to register this class as a Spring-managed component.
import org.springframework.stereotype.Component;

// Imports Java's standard character encoding support.
import java.nio.charset.StandardCharsets;

// Imports Java's cryptographic hashing functionality.
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

// Converts the resulting hash bytes into a readable hexadecimal string.
import java.util.HexFormat;

// Tells Spring to create and manage an object of this class.
// Other Spring classes can then use it through dependency injection.
@Component
public class VirtualKeyHasher {

    // Converts the original API key into a one-way SHA-256 hash.
    // We store this hash in PostgreSQL instead of storing the original key.
    public String hash(String rawKey) {

        try {

            // Creates a SHA-256 hashing engine.
            // SHA-256 always produces a 256-bit (32-byte) hash.
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            // Converts the API key into bytes using UTF-8 encoding,
            // then calculates its SHA-256 hash.
            byte[] hashedBytes = digest.digest(
                    rawKey.getBytes(StandardCharsets.UTF_8)
            );

            // Converts the 32 hash bytes into a 64-character hexadecimal string.
            // This readable string can be stored in our key_hash database column.
            return HexFormat.of().formatHex(hashedBytes);

        } catch (NoSuchAlgorithmException exception) {

            // SHA-256 is a standard Java algorithm, so this should not normally happen.
            // If it does, we stop the operation and report an application-level error.
            throw new IllegalStateException(
                    "SHA-256 algorithm is not available",
                    exception
            );
        }
    }
}
