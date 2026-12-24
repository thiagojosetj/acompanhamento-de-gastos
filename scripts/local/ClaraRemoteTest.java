import java.util.List;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayDeque;

/** Pure checks; no network or processes. */
final class ClaraRemoteTest {
    public static void main(String[] args) {
        modes();
        check(ClaraLocal.validPrivateHost("machine.example.ts.net"));
        for (String host : List.of("127.0.0.1", "machine.example.ts.net.evil.invalid", "machine.example.ts.net:443",
                "foo_bar.example.ts.net", "-machine.example.ts.net", "https://machine.example.ts.net", "machine.example.ts.net/")) {
            check(!ClaraLocal.validPrivateHost(host));
        }
        String valid = "JSESSIONID=synthetic; Path=/; Secure; HttpOnly; SameSite=Strict";
        check(ClaraLocal.secureSessionCookie(List.of(valid)));
        check(ClaraLocal.remoteHttpReady(200, 401, List.of(valid)));
        check(!ClaraLocal.remoteHttpReady(200, 200, List.of(valid)));
        check(!ClaraLocal.remoteHttpReady(302, 401, List.of(valid)));
        for (int status : List.of(502, 503, 504)) check(ClaraLocal.transientGatewayStatus(status));
        for (int status : List.of(200, 302, 401, 403, 500)) check(!ClaraLocal.transientGatewayStatus(status));
        for (List<String> invalid : List.of(List.of(valid.replace("Secure; ", "")), List.of(valid.replace("HttpOnly; ", "")),
                List.of(valid.replace("SameSite=Strict", "SameSite=Lax")), List.of(valid, valid),
                List.of("other=1; Secure; HttpOnly; SameSite=Strict", "JSESSIONID=synthetic"),
                List.of(valid + "; SameSite=None"))) {
            check(!ClaraLocal.secureSessionCookie(invalid));
        }
        System.out.println("Verificacoes Java de URL, cookie e respostas HTTP passaram.");
    }

    private static void modes() {
        var banks = ClaraLocal.Mode.BANKS;
        var mobile = ClaraLocal.Mode.MOBILE;
        var combined = ClaraLocal.Mode.BANKS_MOBILE;
        for (var mode : ClaraLocal.Mode.values()) {
            check(ClaraLocal.Mode.parse(new String[]{mode.argument}) == mode);
            check(mode.mobile == (mode == mobile || mode == combined));
            check(mode.banks == (mode == banks || mode == combined));
            if (mode.mobile || mode.banks) {
                refuses(() -> ClaraLocal.Mode.parse(new String[]{mode.argument, "--no-browser"}));
            } else {
                check(ClaraLocal.Mode.parse(new String[]{mode.argument, "--no-browser"}) == mode);
            }
            if (mode != combined) {
                check(mode.mobilePassportEnvironment("machine.example.ts.net").isEmpty());
                check(mode.remoteArguments().equals(mode == mobile
                        ? List.of("--spring.profiles.active=remote") : mode == banks
                        ? List.of("--server.forward-headers-strategy=none") : List.of()));
            }
        }
        refuses(() -> ClaraLocal.Mode.parse(new String[]{}));
        refuses(() -> ClaraLocal.Mode.parse(new String[]{"banks-mobile", "--spring.profiles.active=remote"}));
        refuses(() -> ClaraLocal.Mode.parse(new String[]{"banks-mobile", "synthetic-id"}));
        refuses(() -> ClaraLocal.Mode.parse(new String[]{"remote,passport-mobile"}));
        check(combined.remoteArguments().equals(List.of("--spring.profiles.active=remote,passport-mobile",
                "--server.forward-headers-strategy=none", "--server.servlet.session.cookie.secure=true")));
        check(combined.mobilePassportEnvironment("machine.example.ts.net").equals(Map.of(
                "CLARA_PASSPORT_MOBILE_ENABLED", "true", "CLARA_PASSPORT_MOBILE_HOST", "machine.example.ts.net")));
        for (String host : List.of("", "Machine.example.ts.net", "https://machine.example.ts.net",
                "machine.example.ts.net:443", "machine.example.ts.net.", "127.0.0.1")) {
            refuses(() -> combined.mobilePassportEnvironment(host));
        }
        refuses(() -> combined.mobilePassportEnvironment(null));
        try (var output = new PrintStream(new ByteArrayOutputStream())) {
            var approved = new ArrayDeque<>(List.of("SIM", "SIM"));
            var prompts = new java.util.ArrayList<String>();
            ClaraLocal.confirmMode(combined, prompt -> { prompts.add(prompt); return approved.remove(); }, output);
            check(approved.isEmpty() && prompts.size() == 2 && prompts.get(0).contains("acesso privado")
                    && prompts.get(1).contains("leitura bancaria"));
            for (String denial : List.of("", "NAO", "sim")) {
                refuses(() -> ClaraLocal.confirmMode(combined, prompt -> denial, output));
                var secondDenied = new ArrayDeque<>(List.of("SIM", denial));
                refuses(() -> ClaraLocal.confirmMode(combined, prompt -> secondDenied.remove(), output));
                check(secondDenied.isEmpty());
            }
            for (var alone : List.of(mobile, banks)) {
                var only = new ArrayDeque<>(List.of("SIM"));
                ClaraLocal.confirmMode(alone, prompt -> only.remove(), output);
                check(only.isEmpty());
            }
        }
    }

    private static void refuses(Runnable attempt) {
        try { attempt.run(); }
        catch (IllegalStateException expected) { return; }
        throw new AssertionError("Expected refusal");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
