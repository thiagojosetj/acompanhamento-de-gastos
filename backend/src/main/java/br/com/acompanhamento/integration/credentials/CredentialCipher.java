package br.com.acompanhamento.integration.credentials;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Experimental encryption primitive; does not provide key custody or authorization. */
public final class CredentialCipher {
    private static final int MAX_SECRET = 16384;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final byte FORMAT = 1;
    private final SecureRandom random = new SecureRandom();

    public byte[] encrypt(SecretKey key, String owner, UUID source, int version, byte[] secret) {
        validate(key, owner, source, version);
        if (secret == null || secret.length == 0 || secret.length > MAX_SECRET) throw new CredentialException();
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(context(owner, source, version));
            byte[] encrypted = cipher.doFinal(secret);
            return ByteBuffer.allocate(1 + NONCE_BYTES + encrypted.length).put(FORMAT).put(nonce).put(encrypted).array();
        } catch (GeneralSecurityException error) {
            throw new CredentialException();
        }
    }

    public byte[] decrypt(SecretKey key, String owner, UUID source, int version, byte[] envelope) {
        validate(key, owner, source, version);
        if (envelope == null || envelope.length < 1 + NONCE_BYTES + TAG_BYTES + 1
                || envelope.length > 1 + NONCE_BYTES + TAG_BYTES + MAX_SECRET || envelope[0] != FORMAT) {
            throw new CredentialException();
        }
        try {
            byte[] nonce = Arrays.copyOfRange(envelope, 1, 1 + NONCE_BYTES);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            cipher.updateAAD(context(owner, source, version));
            return cipher.doFinal(envelope, 1 + NONCE_BYTES, envelope.length - 1 - NONCE_BYTES);
        } catch (GeneralSecurityException error) {
            throw new CredentialException();
        }
    }

    private static void validate(SecretKey key, String owner, UUID source, int version) {
        if (key == null || key.getClass() != javax.crypto.spec.SecretKeySpec.class
                || !"AES".equalsIgnoreCase(key.getAlgorithm()) || owner == null || owner.isBlank()
                || owner.length() > 256 || source == null || version < 1) throw new CredentialException();
        byte[] encoded = key.getEncoded();
        if (encoded == null) throw new CredentialException();
        try {
            if (encoded.length != 32) throw new CredentialException();
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    private static byte[] context(String owner, UUID source, int version) {
        ByteBuffer data = ByteBuffer.allocate(1 + 4 + 4 + owner.length() * 2 + 16);
        data.put(FORMAT).putInt(version).putInt(owner.length());
        for (int index = 0; index < owner.length(); index++) data.putChar(owner.charAt(index));
        return data.putLong(source.getMostSignificantBits()).putLong(source.getLeastSignificantBits()).array();
    }

    public static final class CredentialException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        CredentialException() { super("Credential operation failed"); }
    }
}
