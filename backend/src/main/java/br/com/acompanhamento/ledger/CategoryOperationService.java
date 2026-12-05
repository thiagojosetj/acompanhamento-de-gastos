package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CategoryOperationService {
    private final JdbcTemplate jdbc; private final CategoryController categories;
    public CategoryOperationService(JdbcTemplate jdbc, CategoryController categories) { this.jdbc=jdbc; this.categories=categories; }
    public record Input(String action, UUID categoryId, Long revision, String name, UUID parentId) { @Override public String toString(){return "Input[redacted]";} }
    private static String text(Object v) {return v==null?null:v.toString();}
    private static final String PAYLOAD="jsonb_build_object('categoryId',?::text,'revision',?::bigint,'name',?::text,'parentId',?::text)";
    @Transactional public void reserve(UUID id, Input input, Principal principal) {
        String owner=principal.getName(); LedgerOperationController.lock(jdbc,owner,id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "category");
        LedgerOperationController.rejectLegacyRequest(jdbc, owner, id);
        var previous=jdbc.query("SELECT status,action,payload = "+PAYLOAD+" FROM ledger_operations WHERE owner_id=? AND id=?",(rs,n)->"APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3),text(input.categoryId()),input.revision(),input.name(),text(input.parentId()),owner,id);
        if(!previous.isEmpty()){if(!previous.get(0))throw new ResponseStatusException(HttpStatus.CONFLICT);return;}
        jdbc.update("INSERT INTO category_operation_reservations(owner_id,operation_id,action,category_id,revision,name,parent_id) VALUES (?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",owner,id,input.action(),input.categoryId(),input.revision(),input.name(),input.parentId());
        Boolean same=jdbc.queryForObject("SELECT action=? AND category_id IS NOT DISTINCT FROM ?::uuid AND revision IS NOT DISTINCT FROM ?::bigint AND name IS NOT DISTINCT FROM ?::text AND parent_id IS NOT DISTINCT FROM ?::uuid FROM category_operation_reservations WHERE owner_id=? AND operation_id=?",Boolean.class,input.action(),text(input.categoryId()),input.revision(),input.name(),text(input.parentId()),owner,id);
        if(!Boolean.TRUE.equals(same))throw new ResponseStatusException(HttpStatus.CONFLICT);
    }
    public Input reserved(UUID id, Principal principal){
        var rows=jdbc.query("SELECT action,category_id,revision,name,parent_id FROM category_operation_reservations WHERE owner_id=? AND operation_id=?",(rs,n)->new Input(rs.getString(1),rs.getObject(2,UUID.class),rs.getObject(3,Long.class),rs.getString(4),rs.getObject(5,UUID.class)),principal.getName(),id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return rows.get(0);
    }
    @Transactional public void apply(UUID id, Input input, Principal principal){
        String owner=principal.getName(); LedgerOperationController.lock(jdbc,owner,id);
        LedgerOperationController.rejectOtherReservations(jdbc, owner, id, "category");
        var previous=jdbc.query("SELECT status,action,payload = "+PAYLOAD+" FROM ledger_operations WHERE owner_id=? AND id=?",(rs,n)->"APPLIED".equals(rs.getString(1)) && input.action().equals(rs.getString(2)) && rs.getBoolean(3),text(input.categoryId()),input.revision(),input.name(),text(input.parentId()),owner,id);
        if(!previous.isEmpty()){if(!previous.get(0))throw new ResponseStatusException(HttpStatus.CONFLICT);return;}
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM manual_transactions WHERE owner_id=? AND request_id=?)",Boolean.class,owner,id)))throw new ResponseStatusException(HttpStatus.CONFLICT);
        Boolean reserved=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM category_operation_reservations WHERE owner_id=? AND operation_id=? AND action=? AND category_id IS NOT DISTINCT FROM ?::uuid AND revision IS NOT DISTINCT FROM ?::bigint AND name IS NOT DISTINCT FROM ?::text AND parent_id IS NOT DISTINCT FROM ?::uuid)",Boolean.class,owner,id,input.action(),text(input.categoryId()),input.revision(),input.name(),text(input.parentId()));
        if(!Boolean.TRUE.equals(reserved))throw new ResponseStatusException(HttpStatus.CONFLICT);
        categories.lockOwner(owner);
        try {
            if("CATEGORY_CREATE".equals(input.action())) {
                categories.validateParent(owner,id,input.parentId());
                jdbc.update("INSERT INTO manual_categories(id,owner_id,name,parent_id) VALUES (?,?,?,?)",id,owner,input.name(),input.parentId());
            } else {
                var revisions=jdbc.query("SELECT revision FROM manual_categories WHERE owner_id=? AND id=? FOR UPDATE",(rs,n)->rs.getLong(1),owner,input.categoryId());
                if(revisions.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                if(!revisions.get(0).equals(input.revision()))throw new ResponseStatusException(HttpStatus.CONFLICT);
                switch(input.action()){
                    case "CATEGORY_RENAME" -> categories.rename(input.categoryId(),new CategoryController.CategoryName(input.name(),null),principal);
                    case "CATEGORY_DELETE" -> categories.delete(input.categoryId(),principal);
                    case "CATEGORY_PARENT" -> categories.changeParent(input.categoryId(),new CategoryController.ParentChange(input.parentId()),principal);
                    default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
            }
        } catch(DataIntegrityViolationException e){throw new ResponseStatusException(HttpStatus.CONFLICT);}
        jdbc.update("INSERT INTO ledger_operations(owner_id,id,status,action,transaction_id,payload) VALUES (?,?,'APPLIED',?,NULL,"+PAYLOAD+")",owner,id,input.action(),text(input.categoryId()),input.revision(),input.name(),text(input.parentId()));
        jdbc.update("DELETE FROM category_operation_reservations WHERE owner_id=? AND operation_id=?",owner,id);
    }
}
