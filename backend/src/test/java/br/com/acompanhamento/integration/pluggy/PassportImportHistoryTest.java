package br.com.acompanhamento.integration.pluggy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PassportImportHistoryTest {
    @Test
    void onlyUnambiguousDirectionAndKindPairsAreCompatible() {
        var kinds = List.of("EXPENSE", "INCOME", "INVOICE_PAYMENT", "CARD_PURCHASE", "OWN_TRANSFER", "INVESTMENT_MOVEMENT");
        for (var kind : kinds) {
            assertEquals(List.of("EXPENSE", "INVOICE_PAYMENT").contains(kind), PassportImportHistory.compatible(false, "DEBIT", kind));
            assertEquals("INCOME".equals(kind), PassportImportHistory.compatible(false, "CREDIT", kind));
            assertEquals("CARD_PURCHASE".equals(kind), PassportImportHistory.compatible(true, "DEBIT", kind));
            assertFalse(PassportImportHistory.compatible(true, "CREDIT", kind));
        }
        assertFalse(PassportImportHistory.compatible(false, "DEBIT", null));
        assertFalse(PassportImportHistory.compatible(false, "UNKNOWN", "INCOME"));
    }

    @Test
    void avoidsDatabaseAccessForEmptyBatches() {
        var jdbc = mock(JdbcTemplate.class);
        var service = new PassportImportHistory(jdbc);
        assertTrue(service.compare("synthetic", List.of()).isEmpty());
        assertTrue(service.compare("synthetic", List.of(new PassportClient.Account("test", false, List.of(), 2))).isEmpty());
        verifyNoInteractions(jdbc);
    }
}
