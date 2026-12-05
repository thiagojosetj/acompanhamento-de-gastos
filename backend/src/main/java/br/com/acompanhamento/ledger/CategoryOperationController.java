package br.com.acompanhamento.ledger;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class CategoryOperationController {
    private static final ObjectMapper JSON=new ObjectMapper(JsonFactory.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final CategoryOperationService service;
    public CategoryOperationController(CategoryOperationService service){this.service=service;}
    @PutMapping(value="/api/ledger-operations/{id}/category",consumes="application/json")
    public ResponseEntity<Void> apply(@PathVariable UUID id,HttpServletRequest request,Principal principal){try{service.apply(id,parse(GoalController.read(request)),principal);return ResponseEntity.noContent().build();}catch(IOException e){throw bad();}}
    @PutMapping(value="/api/ledger-operations/{id}/category-reservation",consumes="application/json")
    public ResponseEntity<Void> reserve(@PathVariable UUID id,HttpServletRequest request,Principal principal){try{service.reserve(id,parse(GoalController.read(request)),principal);return ResponseEntity.noContent().build();}catch(IOException e){throw bad();}}
    @GetMapping("/api/ledger-operations/{id}/category-reservation")
    public CategoryOperationService.Input reserved(@PathVariable UUID id,Principal principal){return service.reserved(id,principal);}
    static CategoryOperationService.Input parse(byte[] bytes){
        try{
            String raw=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode n=JSON.readTree(raw); if(n==null || !n.isObject() || n.size()!=5 || !n.has("action") || !n.get("action").isTextual()) throw bad();
            String action=n.get("action").textValue(); UUID category=id(n,"categoryId"),parent=id(n,"parentId"); Long revision=revision(n); String name=name(n);
            switch(action){
                case "CATEGORY_CREATE" -> {if(category!=null || revision!=null || name==null)throw bad();}
                case "CATEGORY_RENAME" -> {if(category==null || revision==null || name==null || parent!=null)throw bad();}
                case "CATEGORY_DELETE" -> {if(category==null || revision==null || name!=null || parent!=null)throw bad();}
                case "CATEGORY_PARENT" -> {if(category==null || revision==null || name!=null)throw bad();}
                default -> throw bad();
            }
            return new CategoryOperationService.Input(action,category,revision,name,parent);
        } catch(IOException | IllegalArgumentException e){throw bad();}
    }
    private static UUID id(JsonNode n,String key){JsonNode v=n.get(key);if(v==null)throw bad();if(v.isNull())return null;if(!v.isTextual())throw bad();return UUID.fromString(v.textValue());}
    private static Long revision(JsonNode n){JsonNode v=n.get("revision");if(v==null)throw bad();if(v.isNull())return null;if(!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<0 || v.longValue()==Long.MAX_VALUE)throw bad();return v.longValue();}
    private static String name(JsonNode n){JsonNode v=n.get("name");if(v==null)throw bad();if(v.isNull())return null;if(!v.isTextual() || v.textValue().isBlank() || v.textValue().strip().length()>80)throw bad();return v.textValue().strip();}
    private static ResponseStatusException bad(){return new ResponseStatusException(HttpStatus.BAD_REQUEST);}
}
