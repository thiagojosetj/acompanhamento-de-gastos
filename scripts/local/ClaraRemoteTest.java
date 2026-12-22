import java.util.List;

/** Pure checks; no network or processes. */
final class ClaraRemoteTest {
    public static void main(String[] args) {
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

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
