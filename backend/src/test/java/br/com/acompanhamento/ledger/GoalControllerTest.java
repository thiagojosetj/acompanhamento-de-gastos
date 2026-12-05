package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class GoalControllerTest {
    private GoalOperationService.Input parse(String json) { return GoalController.parse(json.getBytes(StandardCharsets.UTF_8)); }
    @Test void distinguishesUnknownFromZeroAndAcceptsExactLargeValues() {
        var unknown = parse("{\"action\":\"GOAL_CREATE\",\"name\":\"Meta\",\"targetMinor\":\"9007199254740993\",\"deadline\":null,\"progressMinor\":null,\"progressDate\":null,\"archived\":false}");
        assertEquals(9007199254740993L, unknown.targetMinor()); assertNull(unknown.progressMinor());
        var zero = parse("{\"action\":\"GOAL_CREATE\",\"name\":\"Meta\",\"targetMinor\":\"1\",\"deadline\":\"2028-02-29\",\"progressMinor\":\"0\",\"progressDate\":\"2026-12-05\",\"archived\":false}");
        assertEquals(0L, zero.progressMinor());
    }
    @Test void rejectsAmbiguousOrInvalidValues() {
        String base = "{\"action\":\"GOAL_CREATE\",\"name\":\"Meta\",\"targetMinor\":\"1\",\"deadline\":null,\"progressMinor\":null,\"progressDate\":null,\"archived\":false}";
        for (String bad : new String[]{base.replace("\"1\"", "1.5"), base.replace("\"1\"", "\"0\""), base.replace("\"deadline\":null", "\"deadline\":\"2026-02-29\""), base.replace("\"progressMinor\":null", "\"progressMinor\":\"0\""), base.replace("\"archived\":false", "\"archived\":false,\"archived\":true")}) assertThrows(ResponseStatusException.class, () -> parse(bad));
    }
}
