package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

class ManualCsvTest {
    private static final String HEADER = "id,date,description,amount_minor,kind\n";

    @Test
    void preservesValidEdgesWithoutExposingRowContentsInLogs() {
        String description = "Café da manhã".repeat(9) + "Fim";
        assertEquals(120, description.length());
        var rows = ManualCsv.parse(HEADER + "first,0001-01-01," + description + ",1,EXPENSE\n"
                + "last,9998-12-31,Venda,99999999999,INCOME");
        assertEquals("0001-01-01", rows.getFirst().date().toString());
        assertEquals(description, rows.getFirst().description());
        assertEquals("9998-12-31", rows.getLast().date().toString());
        assertEquals(99_999_999_999L, rows.getLast().amountMinor());
        assertEquals("Row[redacted]", rows.getFirst().toString());
        assertThrows(IllegalArgumentException.class,
                () -> ManualCsv.parse(HEADER + "first,2026-01-01," + description + "x,1,EXPENSE"));
        for (String date : new String[] {"0000-12-31", "9999-01-01"}) {
            assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(HEADER + "a," + date + ",Item,1,EXPENSE"));
        }
    }

    @Test
    void countsDataRowsSeparatelyFromTheHeaderAndOptionalFinalNewline() {
        var csv = new StringBuilder(HEADER);
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(HEADER));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(HEADER.stripTrailing()));
        for (int i = 0; i < 200; i++) {
            csv.append(i).append(",2026-01-01,Item,1,EXPENSE\n");
            if (i == 0 || i == 198) {
                assertEquals(i + 1, ManualCsv.parse(csv.toString()).size());
                assertEquals(i + 1, ManualCsv.parse(csv.substring(0, csv.length() - 1)).size());
            }
        }
        assertEquals(200, ManualCsv.parse(csv.toString()).size());
        assertEquals(200, ManualCsv.parse(csv.substring(0, csv.length() - 1)).size());
        csv.append("extra,2026-01-01,Item,1,EXPENSE");
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(csv.toString()));
        csv.append('\n');
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(csv.toString()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void enforcesUtf8ByteLimitWithOrWithoutDeclaredLength(boolean declared) {
        // The same 200 valid rows weigh 65,536 bytes without the final LF and 65,537 with it.
        var csv = new StringBuilder(HEADER);
        for (int i = 100; i < 300; i++) {
            csv.append(i).append(",2026-01-01,").append("漢".repeat(100))
                    .append(i < 199 ? "aa" : "a").append(",1,EXPENSE\n");
        }
        String exact = csv.substring(0, csv.length() - 1);
        String below = exact.replaceFirst("aa,1,EXPENSE", "a,1,EXPENSE");
        assertEquals(65_535, below.getBytes(StandardCharsets.UTF_8).length);
        assertEquals(65_536, exact.getBytes(StandardCharsets.UTF_8).length);
        assertEquals(65_537, csv.toString().getBytes(StandardCharsets.UTF_8).length);
        var service = mock(ManualCsvService.class);
        var controller = new ManualCsvController(service);
        controller.preview(request(below, declared), () -> "synthetic");
        verify(service).preview("synthetic", ManualCsv.parse(below));
        controller.preview(request(exact, declared), () -> "synthetic");
        verify(service).preview("synthetic", ManualCsv.parse(exact));
        var oversized = request(csv.toString(), declared);
        var error = assertThrows(ResponseStatusException.class, () -> controller.preview(oversized, () -> "synthetic"));
        assertEquals(413, error.getStatusCode().value());
        verifyNoMoreInteractions(service);
    }

    @Test
    void rejectsForbiddenCharactersEvenAtTheFirstCharacter() {
        String valid = HEADER + "a,2026-01-01,Item,1,EXPENSE";
        for (char forbidden : new char[] {'\r', '\0'}) {
            assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(forbidden + valid));
            assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(valid.replace("Item", "I" + forbidden + "tem")));
        }
    }

    private static MockHttpServletRequest request(String text, boolean declared) {
        var request = new MockHttpServletRequest() {
            @Override public long getContentLengthLong() { return declared ? super.getContentLengthLong() : -1L; }
        };
        request.setContentType("text/csv");
        request.setContent(text.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test void parsesExactSyntheticRows() {
        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\na,2026-02-28,Almoco,1234,EXPENSE\nb,2026-03-01,Salario,500000,INCOME\n");
        assertEquals(2, rows.size());
        assertEquals(1234, rows.get(0).amountMinor());
        assertEquals("Almoco", rows.get(0).description());
        assertNull(rows.getFirst().accountId());
    }

    @Test
    void parsesOneCanonicalAccountForTheEntireExtendedBatch() {
        UUID account = UUID.fromString("1234abcd-1234-4000-8000-123456789abc");
        String extended = "id,date,description,amount_minor,kind,account_id\n";
        var csv = new StringBuilder(extended);
        for (int i = 0; i < 200; i++) csv.append(i).append(",2026-01-01,Synthetic,1,EXPENSE,").append(account).append('\n');
        var rows = ManualCsv.parse(csv.toString());
        assertEquals(200, rows.size());
        assertTrue(rows.stream().allMatch(row -> account.equals(row.accountId())));
        assertEquals("Row[redacted]", rows.getFirst().toString());
        csv.append("extra,2026-01-01,Synthetic,1,EXPENSE,").append(account);
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(csv.toString()));
    }

    @Test
    void rejectsMixedDialectsAccountsAndNoncanonicalAccountIdentifiers() {
        String extended = "id,date,description,amount_minor,kind,account_id\n";
        String account = "1234abcd-1234-4000-8000-123456789abc";
        String first = "a,2026-01-01,Synthetic,1,EXPENSE";
        String second = "b,2026-01-01,Synthetic,1,EXPENSE";
        for (String invalid : new String[]{"", "1-2-3-4-5", account.toUpperCase(java.util.Locale.ROOT),
                " " + account, account + " ", account + ",extra"}) {
            assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(extended + first + "," + invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(HEADER + first + "," + account));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(extended + first));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(extended + first + "," + account + "\n" + second));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(extended + first + "," + account + "\n" + second + "," + UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse(extended.replace("account_id", "AccountId") + first + "," + account));
    }
    @Test void rejectsAmbiguousOrInvalidInput() {
        for (String row : new String[] {"a,2026-02-30,A,1,EXPENSE", "a,2026-01-01,A,1.5,EXPENSE", "a,2026-01-01,A,0,EXPENSE", "a,2026-01-01,A,100000000000,EXPENSE", "a,2026-01-01,\"A,B\",1,EXPENSE", "a,2026-01-01,A,1,UNKNOWN", "a,2026-01-01,A,01,EXPENSE"}) {
            assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse("id,date,description,amount_minor,kind\n" + row));
        }
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse("other\n"));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse("id,date,description,amount_minor,kind\n"));
        assertThrows(IllegalArgumentException.class, () -> ManualCsv.parse("id,date,description,amount_minor,kind\na,2026-01-01,A,1,EXPENSE\na,2026-01-01,A,1,EXPENSE"));
    }
}
