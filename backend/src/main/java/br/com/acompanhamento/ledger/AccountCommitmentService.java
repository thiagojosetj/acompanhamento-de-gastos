package br.com.acompanhamento.ledger;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AccountCommitmentService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;
    public AccountCommitmentService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public String commitment(String owner, UUID operation, byte[] body, boolean createKey) {
        if (createKey) {
            byte[] generated = new byte[32]; RANDOM.nextBytes(generated);
            jdbc.update("INSERT INTO account_commitment_keys (owner_id, key_id, secret) VALUES (?, ?, ?) ON CONFLICT (owner_id) DO NOTHING", owner, UUID.randomUUID(), generated);
        }
        var keys = jdbc.query("SELECT key_id, secret FROM account_commitment_keys WHERE owner_id = ?", (rs, n) -> new Key(rs.getObject(1, UUID.class), rs.getBytes(2)), owner);
        if (keys.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keys.get(0).secret(), "HmacSHA256"));
            mac.update("account-operation-v1".getBytes(StandardCharsets.US_ASCII));
            mac.update((byte) 0);
            mac.update(owner.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            mac.update(operation.toString().getBytes(StandardCharsets.US_ASCII));
            mac.update((byte) 0);
            return keys.get(0).id().toString().replace("-", "") + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException error) { throw new IllegalStateException(error); }
    }
    private record Key(UUID id, byte[] secret) { }
}
