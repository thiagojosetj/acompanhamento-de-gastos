import java.util.Arrays;
import java.util.List;

class ClaraSandboxTest {
    private static final String ITEM = "00000000-0000-4000-8000-000000000042";
    private static int checked;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Sandbox launcher contract");
        checked++;
    }

    private static void reject(String item, String id, String secret) {
        try {
            ClaraPreview.sandboxSettings(item, id, secret);
            throw new AssertionError("Unexpected acceptance");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage() == null);
        }
    }

    public static void main(String[] args) {
        var demo = ClaraPreview.bankEnvironment("test-owner", null);
        check("sandbox-demo".equals(demo.get("SPRING_PROFILES_ACTIVE")));
        check("test-owner".equals(demo.get("CLARA_SANDBOX_OWNER")));
        check(demo.size() == 3);
        String fake = "synthetic-only-001";
        var settings = ClaraPreview.sandboxSettings(ITEM, "test-app", fake);
        check(!settings.toString().contains(fake) && !settings.toString().contains(ITEM));
        var sandbox = ClaraPreview.bankEnvironment("other-owner", settings);
        check(!sandbox.containsKey("SPRING_PROFILES_ACTIVE"));
        check("other-owner".equals(sandbox.get("CLARA_SANDBOX_OWNER")));
        check("true".equals(sandbox.get("CLARA_SANDBOX_ENABLED")));
        check(ITEM.equals(sandbox.get("CLARA_SANDBOX_ITEM_ID")));
        check("test-app".equals(sandbox.get("CLARA_SANDBOX_CLIENT_ID")));
        check(fake.equals(sandbox.get("CLARA_SANDBOX_CLIENT_SECRET")));
        check(sandbox.size() == 5);
        for (String value : List.of("", "  ", "space here", "a\nb", "a\u0000b", "$" + "{env}", "#{expr}", "z".repeat(513))) {
            reject(ITEM, value, fake);
            reject(ITEM, fake, value);
        }
        reject("bad-id", "test-app", fake);
        reject("0-0-0-0-1", "test-app", fake);
        var inputs = List.of(ITEM.toCharArray(), "test-app".toCharArray(), fake.toCharArray());
        var input = inputs.iterator();
        var read = ClaraPreview.readSettings(prompt -> input.next());
        check(fake.equals(ClaraPreview.bankEnvironment("test", read).get("CLARA_SANDBOX_CLIENT_SECRET")));
        for (var value : inputs) check(Arrays.equals(value, new char[value.length]));
        try {
            ClaraPreview.readSettings(prompt -> null);
            throw new AssertionError("End of input accepted");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage() == null);
        }
        System.out.println("Sandbox launcher checks passed: " + checked);
    }
}
