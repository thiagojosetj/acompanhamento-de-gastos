package br.com.acompanhamento.integration.credentials;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class CredentialCipherTest {
    private static final UUID SOURCE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OTHER = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final byte[] SECRET = "synthetic-credential-only".getBytes(StandardCharsets.UTF_8);
    private static final SecretKeySpec KEY = new SecretKeySpec(new byte[32], "AES");

    @Test
    void roundTripsAcrossInstancesWithDistinctRandomEnvelopes() {
        var first = new CredentialCipher();
        byte[] a = first.encrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET);
        byte[] b = first.encrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET);
        assertFalse(java.util.Arrays.equals(a, b));
        assertFalse(new String(a, StandardCharsets.ISO_8859_1).contains("synthetic-credential-only"));
        assertArrayEquals(SECRET, new CredentialCipher().decrypt(KEY, "synthetic-owner", SOURCE, 1, a));
    }

    @Test
    void rejectsTamperingWrongKeyAndDifferentOwnerSourceOrVersion() {
        var cipher = new CredentialCipher();
        byte[] envelope = cipher.encrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET);
        byte[] altered = envelope.clone();
        altered[altered.length - 1] ^= 1;
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", SOURCE, 1, altered));
        byte[] wrongBytes = new byte[32]; wrongBytes[0] = 1;
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(new SecretKeySpec(wrongBytes, "AES"), "synthetic-owner", SOURCE, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "another-owner", SOURCE, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-ownez", SOURCE, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "", SOURCE, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", OTHER, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", SOURCE, 2, envelope));
    }

    @Test
    void acceptsDocumentedMaximumSizes() {
        var cipher = new CredentialCipher();
        String owner = "x".repeat(256);
        byte[] secret = new byte[16384];
        secret[0] = 1;
        byte[] envelope = cipher.encrypt(KEY, owner, SOURCE, 1, secret);
        assertArrayEquals(secret, cipher.decrypt(KEY, owner, SOURCE, 1, envelope));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(KEY, owner + "x", SOURCE, 1, secret));
        byte[] minimal = cipher.encrypt(KEY, owner, SOURCE, 1, new byte[]{42});
        assertArrayEquals(new byte[]{42}, cipher.decrypt(KEY, owner, SOURCE, 1, minimal));
    }

    @Test
    void refusesUnrecognizedKeyImplementationsWithoutTouchingTheirStorage() {
        byte[] backing = new byte[32];
        backing[0] = 7;
        javax.crypto.SecretKey foreign = new javax.crypto.SecretKey() {
            private static final long serialVersionUID = 1L;
            public String getAlgorithm() { return "AES"; }
            public String getFormat() { return "RAW"; }
            public byte[] getEncoded() { return backing; }
        };
        assertThrows(CredentialCipher.CredentialException.class,
                () -> new CredentialCipher().encrypt(foreign, "synthetic-owner", SOURCE, 1, SECRET));
        assertEquals(7, backing[0]);
        byte[] matching = new byte[32];
        javax.crypto.SecretKey matchingForeign = new javax.crypto.SecretKey() {
            private static final long serialVersionUID = 1L;
            public String getAlgorithm() { return "AES"; }
            public String getFormat() { return "RAW"; }
            public byte[] getEncoded() { return matching; }
        };
        var cipher = new CredentialCipher();
        byte[] envelope = cipher.encrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET);
        assertThrows(CredentialCipher.CredentialException.class,
                () -> cipher.decrypt(matchingForeign, "synthetic-owner", SOURCE, 1, envelope));
    }

    @Test
    void rejectsMalformedInputsWithoutExposingSensitiveContents() {
        var cipher = new CredentialCipher();
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", SOURCE, 1, new byte[1]));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(KEY, "", SOURCE, 1, SECRET));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(new SecretKeySpec(new byte[16], "AES"), "synthetic-owner", SOURCE, 1, SECRET));
        byte[] unknownFormat = cipher.encrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET);
        unknownFormat[0] = 2;
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", SOURCE, 1, unknownFormat));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(KEY, "synthetic-owner", SOURCE, 0, SECRET));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(KEY, "synthetic-owner", SOURCE, 1, new byte[0]));
        assertThrows(CredentialCipher.CredentialException.class, () -> cipher.encrypt(KEY, "synthetic-owner", SOURCE, 1, new byte[16385]));
        var error = assertThrows(CredentialCipher.CredentialException.class, () -> cipher.decrypt(KEY, "synthetic-owner", SOURCE, 1, SECRET));
        assertFalse(error.toString().contains("synthetic-credential-only"));
        assertNull(error.getCause());
    }
}
