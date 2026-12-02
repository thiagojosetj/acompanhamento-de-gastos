import br.com.acompanhamento.integration.credentials.CredentialCipher;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;

/** Synthetic backup probe: never reads or emits a real credential or key. */
public final class CredentialBackupProbe {
    private CredentialBackupProbe() { }
    public static void main(String[] args) throws Exception {
        var cipher = new CredentialCipher();
        var key = new SecretKeySpec(new byte[32], "AES");
        var source = UUID.fromString("10000000-0000-0000-0000-000000000001");
        byte[] expected = "synthetic-backup-credential".getBytes(StandardCharsets.UTF_8);
        if (args.length == 1 && "encrypt".equals(args[0])) {
            System.out.print(HexFormat.of().formatHex(cipher.encrypt(key, "owner-a", source, 42, expected)));
        } else if (args.length == 1 && "verify".equals(args[0])) {
            byte[] envelope = HexFormat.of().parseHex(new String(System.in.readAllBytes(), StandardCharsets.US_ASCII).trim());
            if (!java.util.Arrays.equals(expected, cipher.decrypt(key, "owner-a", source, 42, envelope))) {
                throw new IllegalStateException("Synthetic credential recovery failed");
            }
            System.out.print("ok");
        } else {
            throw new IllegalArgumentException("Invalid probe mode");
        }
    }
}
