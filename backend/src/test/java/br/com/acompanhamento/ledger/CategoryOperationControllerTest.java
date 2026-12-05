package br.com.acompanhamento.ledger;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class CategoryOperationControllerTest {
    private CategoryOperationService.Input parse(String value){return CategoryOperationController.parse(value.getBytes(StandardCharsets.UTF_8));}
    @Test void preservesExplicitNullAndRejectsAmbiguousInputs(){
        String valid="{\"action\":\"CATEGORY_PARENT\",\"categoryId\":\"00000000-0000-4000-8000-000000000001\",\"revision\":0,\"name\":null,\"parentId\":null}";
        assertNull(parse(valid).parentId());
        for(String invalid:new String[]{valid.replace("\"revision\":0","\"revision\":1.5"),valid.replace("\"revision\":0","\"revision\":\"1\""),valid.replace(",\"parentId\":null",""),valid.replace("\"parentId\":null","\"parentId\":null,\"parentId\":null"),valid.replace("\"name\":null","\"name\":\"extra\"")}) assertThrows(ResponseStatusException.class,()->parse(invalid));
    }
}
