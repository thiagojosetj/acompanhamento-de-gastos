package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class BudgetOperationControllerTest {
    private BudgetOperationService.Input parse(String json) { return BudgetOperationController.parse(json.getBytes(StandardCharsets.UTF_8)); }
    @Test void distinguishesZeroFromRemovalAndRejectsAmbiguousInputs() {
        String body="{\"month\":\"2026-12\",\"categoryId\":\"00000000-0000-4000-8000-000000000001\",\"amountMinor\":0,\"revision\":null}";
        assertEquals(0L,parse(body).amountMinor());
        assertNull(parse(body.replace("\"amountMinor\":0,\"revision\":null","\"amountMinor\":null,\"revision\":0")).amountMinor());
        for(String invalid:new String[]{body.replace("\"amountMinor\":0","\"amountMinor\":1.5"),body.replace("\"amountMinor\":0","\"amountMinor\":\"1\""),body.replace("\"amountMinor\":0","\"amountMinor\":null"),body.replace("2026-12","2026-13"),body.replace("\"revision\":null","\"revision\":null,\"revision\":0"),body.replace("\"revision\":null","\"revision\":9223372036854775807")}) assertThrows(ResponseStatusException.class,()->parse(invalid));
    }
}
