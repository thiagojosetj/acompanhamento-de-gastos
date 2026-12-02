package br.com.acompanhamento.ledger;

import br.com.acompanhamento.integration.credentials.CredentialCipher;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Synthetic-only preparation; caller must authenticate owner and protect externally supplied keys. */
@Repository
public class CredentialVaultRepository {
    private final JdbcTemplate jdbc;
    private final CredentialCipher cipher = new CredentialCipher();

    public CredentialVaultRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public boolean create(String owner, UUID source, long consentRevision, int keyVersion, SecretKey key, byte[] secret) {
        if (!lockSource(owner, source, consentRevision, true)) return false;
        Integer count = jdbc.queryForObject("SELECT count(*) FROM credential_envelopes WHERE owner_id = ? AND source_id = ?", Integer.class, owner, source);
        if (count == null || count != 0) return false;
        byte[] envelope = cipher.encrypt(key, owner, source, keyVersion, secret);
        if (!reserve(owner, source, keyVersion, envelope)) return false;
        return jdbc.update("INSERT INTO credential_envelopes (owner_id, source_id, key_version, revision, envelope) "
                + "SELECT owner_id, id, ?, 1, ? FROM reconciliation_sources WHERE owner_id = ? AND id = ? "
                + "AND local_consent_revision = ? AND local_consent_active AND local_consent_expires_at > clock_timestamp() "
                + "ON CONFLICT DO NOTHING", keyVersion, envelope, owner, source, consentRevision) == 1;
    }

    @Transactional
    public Optional<byte[]> load(String owner, UUID source, long consentRevision, int keyVersion, SecretKey key) {
        if (!lockSource(owner, source, consentRevision, true)) return Optional.empty();
        var stored = jdbc.query("SELECT c.envelope FROM credential_envelopes c JOIN reconciliation_sources s "
                + "ON s.owner_id = c.owner_id AND s.id = c.source_id WHERE c.owner_id = ? AND c.source_id = ? "
                + "AND c.key_version = ? AND c.disabled_at IS NULL AND s.local_consent_revision = ? "
                + "AND s.local_consent_active AND s.local_consent_expires_at > clock_timestamp()",
                (rs, row) -> rs.getBytes(1), owner, source, keyVersion, consentRevision);
        if (stored.isEmpty()) return Optional.empty();
        return Optional.of(cipher.decrypt(key, owner, source, keyVersion, stored.getFirst()));
    }

    @Transactional
    public boolean rotate(String owner, UUID source, long consentRevision, long credentialRevision,
                          int oldVersion, SecretKey oldKey, int newVersion, SecretKey newKey) {
        if (credentialRevision < 1 || oldVersion < 1 || newVersion <= oldVersion || !differentKeys(oldKey, newKey)) return false;
        if (!lockSource(owner, source, consentRevision, true)) return false;
        var stored = jdbc.query("SELECT envelope FROM credential_envelopes WHERE owner_id = ? AND source_id = ? "
                + "AND revision = ? AND key_version = ? AND disabled_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getBytes(1), owner, source, credentialRevision, oldVersion);
        if (stored.isEmpty()) return false;
        byte[] secret = cipher.decrypt(oldKey, owner, source, oldVersion, stored.getFirst());
        try {
            byte[] envelope = cipher.encrypt(newKey, owner, source, newVersion, secret);
            if (!reserve(owner, source, newVersion, envelope)) return false;
            return jdbc.update("UPDATE credential_envelopes c SET envelope = ?, key_version = ?, revision = c.revision + 1 "
                    + "FROM reconciliation_sources s WHERE c.owner_id = ? AND c.source_id = ? AND c.revision = ? "
                    + "AND c.key_version = ? AND c.disabled_at IS NULL AND s.owner_id = c.owner_id AND s.id = c.source_id "
                    + "AND s.local_consent_revision = ? AND s.local_consent_active AND s.local_consent_expires_at > clock_timestamp()",
                    envelope, newVersion, owner, source, credentialRevision, oldVersion, consentRevision) == 1;
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    @Transactional
    public boolean replaceDisabled(String owner, UUID source, long consentRevision, long credentialRevision,
                                   int newVersion, SecretKey newKey, byte[] newSecret) {
        if (credentialRevision < 1 || newVersion < 1 || !lockSource(owner, source, consentRevision, true)) return false;
        var previous = jdbc.query("SELECT key_version FROM credential_envelopes WHERE owner_id = ? AND source_id = ? "
                + "AND revision = ? AND disabled_at IS NOT NULL AND disabled_consent_revision < ? FOR UPDATE",
                (rs, row) -> rs.getInt(1), owner, source, credentialRevision, consentRevision);
        if (previous.isEmpty() || newVersion <= previous.getFirst()) return false;
        byte[] envelope = cipher.encrypt(newKey, owner, source, newVersion, newSecret);
        if (!reserve(owner, source, newVersion, envelope)) return false;
        return jdbc.update("UPDATE credential_envelopes c SET envelope = ?, key_version = ?, revision = c.revision + 1, "
                + "disabled_at = NULL, disabled_consent_revision = NULL FROM reconciliation_sources s "
                + "WHERE c.owner_id = ? AND c.source_id = ? AND c.revision = ? AND c.disabled_at IS NOT NULL "
                + "AND c.disabled_consent_revision < ? AND s.owner_id = c.owner_id AND s.id = c.source_id "
                + "AND s.local_consent_revision = ? AND s.local_consent_active AND s.local_consent_expires_at > clock_timestamp()",
                envelope, newVersion, owner, source, credentialRevision, consentRevision, consentRevision) == 1;
    }

    @Transactional
    public boolean disable(String owner, UUID source, long credentialRevision) {
        if (credentialRevision < 1 || !lockSource(owner, source, 0, false)) return false;
        return jdbc.update("UPDATE credential_envelopes c SET disabled_at = clock_timestamp(), revision = c.revision + 1, "
                + "disabled_consent_revision = s.local_consent_revision FROM reconciliation_sources s "
                + "WHERE c.owner_id = ? AND c.source_id = ? AND c.revision = ? AND c.disabled_at IS NULL "
                + "AND s.owner_id = c.owner_id AND s.id = c.source_id", owner, source, credentialRevision) == 1;
    }

    private boolean lockSource(String owner, UUID source, long revision, boolean requireConsent) {
        if (owner == null || owner.isBlank() || source == null || (requireConsent && revision < 0)) return false;
        String sql = "SELECT id FROM reconciliation_sources WHERE owner_id = ? AND id = ?";
        if (requireConsent) {
            return !jdbc.query(sql + " AND local_consent_revision = ? AND local_consent_active "
                    + "AND local_consent_expires_at > clock_timestamp() FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class),
                    owner, source, revision).isEmpty();
        }
        return !jdbc.query(sql + " FOR UPDATE", (rs, row) -> rs.getObject(1, UUID.class), owner, source).isEmpty();
    }

    private boolean reserve(String owner, UUID source, int version, byte[] envelope) {
        byte[] nonce = Arrays.copyOfRange(envelope, 1, 13);
        return jdbc.update("INSERT INTO credential_nonce_registry (key_version, nonce, owner_id, source_id) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT DO NOTHING", version, nonce, owner, source) == 1;
    }

    private static boolean differentKeys(SecretKey first, SecretKey second) {
        if (first == null || second == null || first.getClass() != SecretKeySpec.class || second.getClass() != SecretKeySpec.class) return false;
        byte[] a = first.getEncoded();
        byte[] b = second.getEncoded();
        try { return !MessageDigest.isEqual(a, b); }
        finally { Arrays.fill(a, (byte) 0); Arrays.fill(b, (byte) 0); }
    }
}
