package br.com.acompanhamento.integration.pluggy;

import static br.com.acompanhamento.integration.pluggy.PassportClient.Access.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PassportCheckConsoleTest {
    private static final String BTG = "aaaaaaaa-1101-4300-8000-000000000001";
    private static final String RICO = "bbbbbbbb-2202-4300-8000-000000000002";
    private static final String XP = "cccccccc-3303-4300-8000-000000000003";
    private static final String ID = "synthetic-id";
    private static final String SECRET = "synthetic-secret";
    private static final String OPTION = "--verificar-passport";

    @Test
    void interceptsCheckModeBeforeSpringAndRejectsAdditionalArguments() {
        assertFalse(PassportCheckConsole.handles(new String[0]));
        assertFalse(PassportCheckConsole.handles(new String[]{"--server.port=0"}));
        for (String[] args : List.of(new String[]{OPTION, SECRET}, new String[]{SECRET, OPTION},
                new String[]{OPTION + "=" + ID}, new String[]{OPTION, OPTION})) {
            assertTrue(PassportCheckConsole.handles(args));
            assertEquals(2, PassportCheckConsole.run(args));
        }
        assertTrue(PassportCheckConsole.handles(new String[]{OPTION}));
    }

    @Test
    void rejectsNetworkDebuggingBeforePromptingForInputs() {
        assertTrue(PassportCheckConsole.safeRuntime(key -> null));
        for (String option : List.of("jdk.httpclient.HttpClient.log", "jdk.internal.httpclient.debug",
                "jdk.internal.httpclient.hpack.debug", "jdk.internal.httpclient.hpack.log.level",
                "javax.net.debug", "jdk.internal.httpclient.disableHostnameVerification")) {
            assertFalse(PassportCheckConsole.safeRuntime(key -> option.equals(key) ? "requests,headers" : null));
            assertFalse(PassportCheckConsole.safeRuntime(key -> option.equals(key) ? "" : null));
        }
    }

    @Test
    void requiresExplicitConfirmationDistinctCanonicalIdsAndValidCredentialsBeforeAnyRequest() {
        for (List<String> answers : List.of(List.of(""), List.of("sim"), List.of(" SIM"), List.of("SIM", "", "", ""),
                List.of("SIM", "1-2-3-4-5"), List.of("SIM", " " + BTG),
                List.of("SIM", BTG, "", BTG.toUpperCase(Locale.ROOT)),
                List.of("SIM", "", RICO, "", ""), List.of("SIM", "", "", XP, ID, SECRET + " "),
                List.of("SIM", BTG, RICO, XP, ID, "a".repeat(513)))) {
            run(answers, 2, (bank, item, id, secret) -> fail("unexpected request"));
        }
    }

    @Test
    void endOfInputCancelsAtEveryPrompt() {
        List<String> full = List.of("SIM", BTG, RICO, XP, ID, SECRET);
        for (int size = 0; size < full.size(); size++) {
            run(full.subList(0, size), 2, (bank, item, id, secret) -> fail("unexpected request"));
        }
    }

    @Test
    void keepsProductsAndInstitutionsSeparateAndNeverEchoesInputs() {
        List<String> banks = new ArrayList<>();
        String output = run(List.of("SIM", BTG, RICO, XP, ID, SECRET), 0, (bank, item, id, secret) -> {
            assertTrue(ID.equals(id) && SECRET.equals(secret));
            banks.add(bank);
            return switch (bank) {
                case "btg" -> { assertEquals(UUID.fromString(BTG), item); yield BOTH; }
                case "rico" -> { assertEquals(UUID.fromString(RICO), item); yield CARD; }
                case "xp" -> { assertEquals(UUID.fromString(XP), item); yield ACCOUNT; }
                default -> fail();
            };
        });
        assertEquals(List.of("btg", "rico", "xp"), banks);
        assertTrue(output.contains("BTG PF • Permissão para conta e cartão."));
        assertTrue(output.contains("Rico Investimentos • Permissão para cartão."));
        assertTrue(output.contains("XP Banking • Permissão para conta."));
        assertTrue(output.contains("Não confirma a existência"));
    }

    @Test
    void callsOnlySelectedBankAndExplainsDenials() {
        for (var state : List.of(CONSENT, CONNECTION, TRY_LATER, UNAVAILABLE)) {
            AtomicInteger calls = new AtomicInteger();
            String output = run(List.of("SIM", "", RICO, "", ID, SECRET), 1, (bank, item, id, secret) -> {
                assertEquals("rico", bank);
                assertEquals(UUID.fromString(RICO), item);
                calls.incrementAndGet();
                return state;
            });
            assertEquals(1, calls.get());
            assertTrue(output.contains(switch (state) {
                case CONSENT -> "renove o consentimento";
                case CONNECTION -> "Confira a instituição";
                case TRY_LATER -> "Tente novamente";
                case UNAVAILABLE -> "Verificação indisponível";
                default -> throw new AssertionError();
            }));
            assertFalse(output.contains("Permissão para"));
        }
    }

    @Test
    void hidesUnexpectedErrorsWithoutDiscardingOtherResultsOrReportingFullSuccess() {
        String output = run(List.of("SIM", BTG, RICO, XP, ID, SECRET), 1, (bank, item, id, secret) -> {
            if ("rico".equals(bank)) throw new IllegalStateException(SECRET + item);
            return BOTH;
        });
        assertTrue(output.contains("BTG PF • Permissão"));
        assertTrue(output.contains("Rico Investimentos • Verificação indisponível"));
        assertTrue(output.contains("XP Banking • Permissão"));
    }

    @Test
    void skipsRemainingChecksAfterInterruption() {
        AtomicInteger calls = new AtomicInteger();
        try {
            String output = run(List.of("SIM", BTG, RICO, XP, ID, SECRET), 1, (bank, item, id, secret) -> {
                calls.incrementAndGet();
                Thread.currentThread().interrupt();
                return UNAVAILABLE;
            });
            assertTrue(output.contains("interrompida"));
            assertEquals(1, calls.get());
        } finally {
            Thread.interrupted();
        }
    }

    private String run(List<String> answers, int expected, PassportCheckConsole.Checker checker) {
        StringWriter out = new StringWriter();
        List<char[]> inputs = answers.stream().map(String::toCharArray).toList();
        var remaining = inputs.iterator();
        int code = PassportCheckConsole.execute(prompt -> remaining.hasNext() ? remaining.next() : null,
                new PrintWriter(out), checker);
        assertEquals(expected, code);
        assertFalse(remaining.hasNext());
        for (char[] input : inputs) assertArrayEquals(new char[input.length], input);
        for (String value : List.of(BTG, RICO, XP, ID, SECRET, "IllegalStateException")) {
            assertFalse(out.toString().contains(value));
        }
        return out.toString();
    }
}
