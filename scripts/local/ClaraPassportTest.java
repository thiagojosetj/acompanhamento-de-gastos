import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/** Synthetic validation only. No credential files, server or bank access. */
final class ClaraPassportTest {
    private static final String BTG = "11111111-1111-4111-8111-111111111111";
    private static final String RICO = "22222222-2222-4222-8222-222222222222";
    private static final String XP = "33333333-3333-4333-8333-333333333333";

    public static void main(String[] args) throws Exception {
        Map<String, String> selected = settings("synthetic-id", "synthetic-secret", BTG, "", XP);
        check(selected.equals(Map.of("CLARA_PASSPORT_ENABLED", "true", "CLARA_PASSPORT_CLIENT_ID", "synthetic-id",
                "CLARA_PASSPORT_CLIENT_SECRET", "synthetic-secret", "CLARA_PASSPORT_BTG", BTG, "CLARA_PASSPORT_XP", XP)));
        check(settings("synthetic-id", "synthetic-secret", "", RICO, "").size() == 4);
        check(settings("synthetic-id", "synthetic-secret", BTG, RICO, XP).size() == 6);

        for (String[] invalid : List.of(
                new String[]{"", "secret", BTG, "", ""},
                new String[]{"id", "secret with space", BTG, "", ""},
                new String[]{"id", "secret", "", "", ""},
                new String[]{"id", "secret", BTG, BTG, ""},
                new String[]{"id", "secret", "1-2-3-4-5", "", ""},
                new String[]{"id", "secret", BTG + " ", "", ""})) {
            expectFailure(() -> settings(invalid[0], invalid[1], invalid[2], invalid[3], invalid[4]));
        }

        char[][] fields = {"synthetic-id".toCharArray(), "synthetic-secret".toCharArray(),
                BTG.toCharArray(), "".toCharArray(), "".toCharArray()};
        var queue = new ArrayDeque<>(Arrays.asList(fields));
        check(ClaraLocal.readPassport(prompt -> queue.remove()).size() == 4);
        for (char[] field : fields) check(allZero(field));
        char[][] bad = {"synthetic-id".toCharArray(), "synthetic-secret".toCharArray(),
                BTG.toCharArray(), BTG.toCharArray(), "".toCharArray()};
        var invalidQueue = new ArrayDeque<>(Arrays.asList(bad));
        expectFailure(() -> ClaraLocal.readPassport(prompt -> invalidQueue.remove()));
        for (char[] field : bad) check(allZero(field));

        var inherited = new HashMap<>(Map.of("SystemRoot", "synthetic", "PATH", "untrusted",
                "CLARA_PASSPORT_CLIENT_ID", "inherited", "clara_passport_client_secret", "inherited",
                "CLARA_PASSPORT_ENABLED", "true", "CLARA_PASSPORT_BTG", BTG,
                "CLARA_SANDBOX_ENABLED", "true", "SPRING_PROFILES_ACTIVE", "remote",
                "CLARA_PASSPORT_MOBILE_ENABLED", "true", "CLARA_PASSPORT_MOBILE_HOST", "machine.example.ts.net"));
        ClaraLocal.restrictInheritedEnvironment(inherited);
        check(inherited.equals(Map.of("SystemRoot", "synthetic")));
        selectionChecks();
        System.out.println("Passport launcher synthetic checks passed.");
    }

    private static void selectionChecks() throws Exception {
        Path directory = Files.createTempDirectory("clara-selection-test-").toRealPath();
        Path file = directory.resolve("passport-selection.dpapi");
        Path database = directory.resolve("database.dpapi");
        var output = new ByteArrayOutputStream();
        try (var console = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            Files.writeString(database, "synthetic-database-sentinel");
            String padding = "x".repeat(40);
            var store = new ClaraLocal.PassportSelection(directory,
                    value -> Base64.getEncoder().encodeToString((padding + value).getBytes(StandardCharsets.US_ASCII)),
                    value -> new String(Base64.getDecoder().decode(value), StandardCharsets.US_ASCII).substring(padding.length()));
            var first = List.of("synthetic-id", "synthetic-secret", BTG, "", XP);
            choose(store, console, List.of(""), first);
            check(Files.notExists(file));
            choose(store, console, List.of("SIM"), first);
            check(store.load().equals(Map.of("CLARA_PASSPORT_BTG", BTG, "CLARA_PASSPORT_XP", XP)));
            String payload = new String(Base64.getDecoder().decode(Files.readString(file)), StandardCharsets.US_ASCII);
            check(payload.equals(padding + "selection-v1:" + BTG + "::" + XP));
            var reused = choose(store, console, List.of("USAR"), List.of("new-id", "new-secret"));
            check(reused.equals(settings("new-id", "new-secret", BTG, "", XP)));
            var edited = List.of("synthetic-id", "synthetic-secret", "", RICO, "");
            choose(store, console, List.of("EDITAR", "SIM"), edited);
            check(store.load().equals(Map.of("CLARA_PASSPORT_RICO", RICO)));
            choose(store, console, List.of("ESQUECER", ""), first);
            check(Files.notExists(file));
            Files.writeString(file, "invalid-format");
            choose(store, console, List.of("USAR", ""), first);
            check(Files.readString(file).equals("invalid-format"));
            String badVersion = Base64.getEncoder().encodeToString((padding + "selection-v2:" + BTG + "::" + XP)
                    .getBytes(StandardCharsets.US_ASCII));
            Files.writeString(file, badVersion);
            choose(store, console, List.of("USAR", ""), first);
            check(Files.readString(file).equals(badVersion));
            String duplicate = Base64.getEncoder().encodeToString((padding + "selection-v1:" + BTG + ":" + BTG + ":")
                    .getBytes(StandardCharsets.US_ASCII));
            Files.writeString(file, duplicate);
            choose(store, console, List.of("USAR", ""), first);
            check(Files.readString(file).equals(duplicate));
            Files.delete(file);
            choose(store, console, List.of("SIM"), first);
            var failing = new ClaraLocal.PassportSelection(directory, value -> { throw new java.io.IOException(); },
                    value -> { throw new java.io.IOException(); });
            byte[] prior = Files.readAllBytes(file);
            choose(failing, console, List.of("USAR", "SIM"), first);
            check(Arrays.equals(prior, Files.readAllBytes(file)));
            Files.delete(file);
            Files.createDirectory(file);
            choose(store, console, List.of("ESQUECER", "SIM"), first);
            check(Files.isDirectory(file));
            Files.delete(file);
            boolean linkCreated = false;
            try {
                Files.createSymbolicLink(file, database);
                linkCreated = true;
            } catch (java.io.IOException | UnsupportedOperationException unavailable) {
                System.out.println("Symbolic link creation unavailable for synthetic test.");
            }
            if (linkCreated) {
                choose(store, console, List.of("ESQUECER", "SIM"), first);
                check(Files.isSymbolicLink(file));
                Files.delete(file);
            }
            if (System.getProperty("os.name").startsWith("Windows")) {
                var nativeStore = new ClaraLocal.PassportSelection(directory, value -> dpapi(true, value), value -> dpapi(false, value));
                choose(nativeStore, console, List.of("SIM"), first);
                check(nativeStore.load().equals(Map.of("CLARA_PASSPORT_BTG", BTG, "CLARA_PASSPORT_XP", XP)));
                String encrypted = Files.readString(file);
                check(!encrypted.contains(BTG) && !encrypted.contains(XP));
                choose(nativeStore, console, List.of("ESQUECER", ""), first);
                check(Files.notExists(file));
            }
            check(Files.readString(database).equals("synthetic-database-sentinel"));
            String printed = output.toString(StandardCharsets.UTF_8);
            check(printed.contains("BTG, XP") && printed.contains("Selecao esquecida"));
            check(!printed.contains(BTG) && !printed.contains(RICO) && !printed.contains(XP));
            check(!printed.contains("synthetic-secret") && !printed.contains("new-secret"));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(database);
            Files.delete(directory);
        }
    }

    private static Map<String, String> choose(ClaraLocal.PassportSelection store, PrintStream output,
            List<String> lines, List<String> passwords) throws Exception {
        var choices = new ArrayDeque<>(lines);
        var fields = new ArrayDeque<>(passwords);
        var result = ClaraLocal.choosePassport(store, prompt -> choices.remove(), prompt -> fields.remove().toCharArray(), output);
        check(choices.isEmpty() && fields.isEmpty());
        return result;
    }

    private static String dpapi(boolean protect, String value) throws Exception {
        String encoded = Base64.getEncoder().encodeToString(ClaraLocal.selectionScript(protect).getBytes(StandardCharsets.UTF_16LE));
        Path powershell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        var process = new ProcessBuilder(powershell.toString(), "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            try (var input = process.getOutputStream()) {
                input.write((value + "\r\n").getBytes(StandardCharsets.US_ASCII));
            }
            check(process.waitFor(10, TimeUnit.SECONDS) && process.exitValue() == 0);
            return new String(process.getInputStream().readNBytes(4097), StandardCharsets.US_ASCII);
        } finally {
            process.destroyForcibly();
        }
    }

    private static Map<String, String> settings(String id, String secret, String btg, String rico, String xp) {
        return ClaraLocal.passportEnvironment(id.toCharArray(), secret.toCharArray(), btg.toCharArray(), rico.toCharArray(), xp.toCharArray());
    }

    private static boolean allZero(char[] field) {
        for (char character : field) if (character != '\0') return false;
        return true;
    }

    private static void expectFailure(Runnable action) {
        try { action.run(); }
        catch (IllegalStateException expected) { return; }
        throw new AssertionError("Expected validation failure");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Failed synthetic check");
    }
}
