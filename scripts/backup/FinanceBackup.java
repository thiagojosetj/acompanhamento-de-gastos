import java.io.Console;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Explicit, encrypted PostgreSQL backup. Requires Java 21 and an already running PostgreSQL Docker container. */
public final class FinanceBackup {
    private static final int MAX_DUMP = 64 * 1024 * 1024;
    private static final int SALT_SIZE = 16;
    private static final int NONCE_SIZE = 12;
    private static final int TAG_SIZE = 16;
    private static final int ITERATIONS = 600_000;
    private static final byte[] MAGIC = "GASTOS01".getBytes(StandardCharsets.US_ASCII);
    private static final int HEADER_SIZE = MAGIC.length + SALT_SIZE + NONCE_SIZE;
    private static final SecureRandom RANDOM = new SecureRandom();

    private FinanceBackup() { }

    public static void main(String[] args) {
        char[] passphrase = null;
        try {
            if (args.length != 9 || !("backup".equals(args[0]) || "restore".equals(args[0]))) {
                throw new IllegalArgumentException("Expected backup or restore and four named options");
            }
            Map<String, String> options = new HashMap<>();
            for (int i = 1; i < args.length; i += 2) {
                if (!args[i].startsWith("--") || options.putIfAbsent(args[i], args[i + 1]) != null) {
                    throw new IllegalArgumentException("Invalid or repeated option");
                }
            }
            String container = required(options, "--container");
            String user = required(options, "--db-user");
            if (!container.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}") || !user.matches("[A-Za-z_][A-Za-z0-9_]{0,62}")) {
                throw new IllegalArgumentException("Invalid container or database user");
            }
            boolean isBackup = "backup".equals(args[0]);
            String database = required(options, isBackup ? "--source-db" : "--target-db");
            if (!database.matches("[A-Za-z_][A-Za-z0-9_]{0,62}")) throw new IllegalArgumentException("Invalid database name");
            Path path = safePath(required(options, isBackup ? "--output" : "--input"), isBackup);
            passphrase = password(isBackup);
            if (isBackup) backup(container, user, database, path, passphrase);
            else restore(container, user, database, path, passphrase);
        } catch (Exception error) {
            // Do not print exception content: subprocess errors or paths can contain sensitive information.
            System.err.println("Backup operation failed; no sensitive details were logged. Review the documented requirements.");
            System.exit(1);
        } finally {
            if (passphrase != null) Arrays.fill(passphrase, '\0');
        }
    }

    private static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing option");
        return value;
    }

    private static Path safePath(String value, boolean isOutput) throws Exception {
        Process git = new ProcessBuilder("git", "rev-parse", "--show-toplevel").redirectError(ProcessBuilder.Redirect.DISCARD).start();
        limitRuntime(git);
        String rootText = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
        if (git.waitFor() != 0 || rootText.isEmpty()) throw new IllegalStateException("Run from repository");
        Path root = Path.of(rootText).toRealPath();
        Path expectedSource = root.resolve("scripts/backup/FinanceBackup.java").toRealPath();
        Path actualSource = Path.of(FinanceBackup.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();
        if (!Files.isSameFile(expectedSource, actualSource)) throw new IllegalStateException("Run from this tool's own repository");
        Path requested = Path.of(value).toAbsolutePath().normalize();
        Path real = isOutput ? requested.getParent().toRealPath().resolve(requested.getFileName()) : requested.toRealPath();
        if (real.startsWith(root)) throw new IllegalArgumentException("Backup files must be outside repository");
        if (!isOutput && !Files.isRegularFile(real, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException("Expected regular file");
        return real;
    }

    private static char[] password(boolean isBackup) {
        String supplied = System.getenv("GASTOS_BACKUP_PASSWORD");
        Console console = System.console();
        char[] result = supplied == null ? (console == null ? null : console.readPassword("Backup passphrase: ")) : supplied.toCharArray();
        if (result == null || result.length < 12) throw new IllegalArgumentException("Passphrase must have at least 12 characters");
        boolean onlyWhitespace = true;
        for (char character : result) if (!Character.isWhitespace(character)) onlyWhitespace = false;
        if (onlyWhitespace) throw new IllegalArgumentException("Passphrase must not be blank");
        if (supplied == null && isBackup) {
            char[] confirmation = console.readPassword("Confirm backup passphrase: ");
            if (confirmation == null || !Arrays.equals(result, confirmation)) {
                if (confirmation != null) Arrays.fill(confirmation, '\0');
                Arrays.fill(result, '\0');
                throw new IllegalArgumentException("Passphrases differ");
            }
            Arrays.fill(confirmation, '\0');
        }
        return result;
    }

    private static SecretKeySpec key(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }

    private static byte[] crypt(int mode, byte[] input, byte[] header, char[] password) throws Exception {
        byte[] salt = Arrays.copyOfRange(header, MAGIC.length, MAGIC.length + SALT_SIZE);
        byte[] nonce = Arrays.copyOfRange(header, MAGIC.length + SALT_SIZE, HEADER_SIZE);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key(password, salt), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(header);
        return cipher.doFinal(input);
    }

    private static Process docker(List<String> command) throws IOException {
        ProcessBuilder process = new ProcessBuilder(command);
        process.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process child = process.start();
        limitRuntime(child);
        return child;
    }

    private static void limitRuntime(Process child) {
        String configured = System.getenv("GASTOS_BACKUP_TIMEOUT_SECONDS");
        int seconds;
        try {
            seconds = configured == null ? 60 : Integer.parseInt(configured);
        } catch (NumberFormatException error) {
            child.destroyForcibly();
            throw new IllegalArgumentException("Invalid timeout");
        }
        if (seconds < 1 || seconds > 300) {
            child.destroyForcibly();
            throw new IllegalArgumentException("Invalid timeout");
        }
        CompletableFuture.runAsync(() -> {
            if (child.isAlive()) child.destroyForcibly();
        }, CompletableFuture.delayedExecutor(seconds, TimeUnit.SECONDS));
    }

    private static void backup(String container, String user, String database, Path path, char[] password) throws Exception {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) throw new IllegalArgumentException("Output already exists");
        Process dump = docker(List.of("docker", "exec", "-e", "PGPASSWORD", container, "pg_dump", "--no-password", "--format=custom", "--no-owner", "--no-acl", "-U", user, "-d", database));
        byte[] plaintext = dump.getInputStream().readNBytes(MAX_DUMP + 1);
        if (plaintext.length > MAX_DUMP) {
            dump.destroyForcibly();
            throw new IllegalStateException("Dump exceeds supported limit");
        }
        if (dump.waitFor() != 0 || plaintext.length == 0) throw new IllegalStateException("pg_dump failed");
        writeEncrypted(path, password, plaintext);
        System.out.println("Encrypted backup created. Test restoration regularly.");
    }

    /** Accept an in-memory custom dump from a trusted local launcher. Never replace the target. */
    public static void writeEncrypted(Path path, char[] password, byte[] plaintext) throws Exception {
        if (plaintext.length == 0 || plaintext.length > MAX_DUMP || password.length < 12)
            throw new IllegalArgumentException("Invalid dump or passphrase");
        byte[] salt = new byte[SALT_SIZE];
        byte[] nonce = new byte[NONCE_SIZE];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(nonce);
        byte[] header = ByteBuffer.allocate(HEADER_SIZE).put(MAGIC).put(salt).put(nonce).array();
        byte[] ciphertext;
        try {
            ciphertext = crypt(Cipher.ENCRYPT_MODE, plaintext, header, password);
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
        boolean created = false;
        try {
            Files.createFile(path);
            created = true;
            setPrivate(path);
            try (OutputStream output = Files.newOutputStream(path, StandardOpenOption.WRITE)) {
                output.write(header);
                output.write(ciphertext);
            }
        } catch (Exception error) {
            if (created) Files.deleteIfExists(path);
            throw error;
        }
    }

    private static void setPrivate(Path path) throws IOException {
        AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (acl != null) {
            AclEntry entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(Files.getOwner(path))
                    .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
            acl.setAcl(List.of(entry));
        } else {
            Files.setPosixFilePermissions(path, EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
        }
    }

    /** Authenticate the complete archive before any database is created. The caller clears the result. */
    public static byte[] readEncrypted(Path path, char[] password) throws Exception {
        long size = Files.size(path);
        if (size < HEADER_SIZE + TAG_SIZE || size > (long) HEADER_SIZE + MAX_DUMP + TAG_SIZE) throw new IllegalArgumentException("Invalid backup size");
        byte[] file;
        try (var input = Files.newInputStream(path)) {
            file = input.readNBytes(HEADER_SIZE + MAX_DUMP + TAG_SIZE + 1);
        }
        if (file.length != size) throw new IllegalArgumentException("Backup changed while reading");
        byte[] header = Arrays.copyOf(file, HEADER_SIZE);
        if (!Arrays.equals(MAGIC, Arrays.copyOf(header, MAGIC.length))) throw new IllegalArgumentException("Invalid backup format");
        return crypt(Cipher.DECRYPT_MODE, Arrays.copyOfRange(file, HEADER_SIZE, file.length), header, password);
    }

    private static void restore(String container, String user, String database, Path path, char[] password) throws Exception {
        byte[] plaintext = readEncrypted(path, password);
        try {
            // createdb must fail if the target exists; never replace or drop any database.
            Process create = docker(List.of("docker", "exec", "-e", "PGPASSWORD", container, "createdb", "--no-password", "--template=template0", "-U", user, database));
            if (create.waitFor() != 0) throw new IllegalStateException("Target must be a new database");
            Process restore = docker(List.of("docker", "exec", "-i", "-e", "PGPASSWORD", container, "pg_restore", "--no-password", "--exit-on-error", "--single-transaction", "--no-owner", "--no-acl", "-U", user, "-d", database));
            try (OutputStream input = restore.getOutputStream()) {
                input.write(plaintext);
            }
            if (restore.waitFor() != 0) throw new IllegalStateException("Restore failed; newly created database remains for inspection");
        } finally {
            Arrays.fill(plaintext, (byte) 0);
        }
        System.out.println("Restored into a newly created database. Validate data before use.");
    }
}
