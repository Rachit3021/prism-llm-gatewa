
package com.prism.security;

// JUnit 5 annotation used to identify test methods.
import org.junit.jupiter.api.Test;

// Imports assertions to compare expected and actual results.
import static org.junit.jupiter.api.Assertions.*;

// Tests the VirtualKeyHasher class.
class VirtualKeyHasherTest {

    // Creates an object of VirtualKeyHasher.
    // We don't need Spring to start for this simple unit test.
    private final VirtualKeyHasher hasher = new VirtualKeyHasher();

    // TEST 1: Same API key should always produce the same hash.
    @Test
    void sameKeyShouldProduceSameHash() {

        // Arrange: prepare one API key.
        String apiKey = "prism_live_test123";

        // Act: hash the same key twice.
        String firstHash = hasher.hash(apiKey);
        String secondHash = hasher.hash(apiKey);

        // Assert: both results should be identical.
        assertEquals(firstHash, secondHash);
    }

    // TEST 2: Different API keys should produce different hashes.
    @Test
    void differentKeysShouldProduceDifferentHashes() {

        // Arrange: prepare two different API keys.
        String firstKey = "prism_live_test123";
        String secondKey = "prism_live_test456";

        // Act: hash both API keys.
        String firstHash = hasher.hash(firstKey);
        String secondHash = hasher.hash(secondKey);

        // Assert: hashes should not be identical.
        assertNotEquals(firstHash, secondHash);
    }

    // TEST 3: SHA-256 hash should contain exactly 64 characters.
    @Test
    void hashShouldContain64Characters() {

        // Arrange: prepare a sample API key.
        String apiKey = "prism_live_test123";

        // Act: generate the hash.
        String hash = hasher.hash(apiKey);

        // Assert: 32 bytes are represented by 64 hexadecimal characters.
        assertEquals(64, hash.length());
    }
}
