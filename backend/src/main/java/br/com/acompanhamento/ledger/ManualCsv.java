package br.com.acompanhamento.ledger;

import br.com.acompanhamento.domain.Transaction;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Restricted, explicitly documented CSV dialect; no quoted or multiline fields. */
final class ManualCsv {
    private static final String HEADER = "id,date,description,amount_minor,kind";
    private static final String ACCOUNT_HEADER = HEADER + ",account_id";
    private ManualCsv() { }

    static List<Row> parse(String csv) {
        if (csv == null || csv.length() > 65536 || csv.indexOf('\r') >= 0 || csv.indexOf('\0') >= 0) throw new IllegalArgumentException();
        String[] lines = csv.split("\n", -1);
        boolean withAccount = ACCOUNT_HEADER.equals(lines[0]);
        if (lines.length < 2 || !HEADER.equals(lines[0]) && !withAccount) throw new IllegalArgumentException();
        int end = lines.length;
        if (lines[end - 1].isEmpty()) end--;
        if (end < 2 || end > 201) throw new IllegalArgumentException();
        List<Row> result = new ArrayList<>();
        Set<String> identifiers = new HashSet<>();
        UUID accountId = null;
        for (int i = 1; i < end; i++) {
            String[] fields = lines[i].split(",", -1);
            if (fields.length != (withAccount ? 6 : 5) || !fields[0].matches("[A-Za-z0-9_-]{1,80}") || !identifiers.add(fields[0])
                    || fields[2].isBlank() || !fields[2].equals(fields[2].strip()) || fields[2].length() > 120
                    || fields[2].chars().anyMatch(c -> c < 32 || c == 127 || c == '"')
                    || !fields[1].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || !fields[3].matches("[1-9][0-9]{0,10}")) throw new IllegalArgumentException();
            try {
                if (withAccount) {
                    if (!fields[5].matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw new IllegalArgumentException();
                    UUID current = UUID.fromString(fields[5]);
                    if (accountId != null && !accountId.equals(current)) throw new IllegalArgumentException();
                    accountId = current;
                }
                LocalDate date = LocalDate.parse(fields[1]);
                long amount = Long.parseLong(fields[3]);
                if (date.getYear() < 1 || date.getYear() > 9998 || amount > 99999999999L) throw new IllegalArgumentException();
                result.add(new Row(fields[0], date, fields[2], amount, Transaction.Kind.valueOf(fields[4]), accountId));
            } catch (java.time.DateTimeException error) { throw new IllegalArgumentException(); }
        }
        return List.copyOf(result);
    }
    record Row(String id, LocalDate date, String description, long amountMinor, Transaction.Kind kind, UUID accountId) {
        Row(String id, LocalDate date, String description, long amountMinor, Transaction.Kind kind) {
            this(id, date, description, amountMinor, kind, null);
        }
        @Override public String toString() { return "Row[redacted]"; }
    }
}
