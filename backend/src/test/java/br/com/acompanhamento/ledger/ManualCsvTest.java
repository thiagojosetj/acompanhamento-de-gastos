package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ManualCsvTest {
    @Test void parsesExactSyntheticRows() {
        var rows = ManualCsv.parse("id,date,description,amount_minor,kind\na,2026-02-28,Almoco,1234,EXPENSE\nb,2026-03-01,Salario,500000,INCOME\n");
        assertEquals(2, rows.size());
        assertEquals(1234, rows.get(0).amountMinor());
        assertEquals("Almoco", rows.get(0).description());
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
