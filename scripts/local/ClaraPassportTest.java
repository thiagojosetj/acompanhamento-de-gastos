import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Synthetic validation only. No credential files, server or bank access. */
final class ClaraPassportTest {
    private static final String BTG = "11111111-1111-4111-8111-111111111111";
    private static final String RICO = "22222222-2222-4222-8222-222222222222";
    private static final String XP = "33333333-3333-4333-8333-333333333333";

    public static void main(String[] args) {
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
                "CLARA_SANDBOX_ENABLED", "true", "SPRING_PROFILES_ACTIVE", "remote"));
        ClaraLocal.restrictInheritedEnvironment(inherited);
        check(inherited.equals(Map.of("SystemRoot", "synthetic")));
        System.out.println("Passport launcher synthetic checks passed.");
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
