package br.com.acompanhamento.ledger;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {
    private final JdbcTemplate jdbc;

    public CategoryController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<Category> list(Principal principal) {
        return jdbc.query("SELECT id, name FROM manual_categories WHERE owner_id = ? ORDER BY name, id",
                (rs, row) -> new Category(rs.getObject("id", UUID.class), rs.getString("name")), principal.getName());
    }

    @PostMapping
    public ResponseEntity<Category> create(@RequestBody CategoryName input, Principal principal) {
        String name = validName(input.name());
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("INSERT INTO manual_categories (id, owner_id, name) VALUES (?, ?, ?)", id, principal.getName(), name);
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new Category(id, name));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Void> rename(@PathVariable UUID id, @RequestBody CategoryName input, Principal principal) {
        String name = validName(input.name());
        try {
            if (jdbc.update("UPDATE manual_categories SET name = ? WHERE id = ? AND owner_id = ?", name, id, principal.getName()) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Principal principal) {
        try {
            if (jdbc.update("DELETE FROM manual_categories WHERE id = ? AND owner_id = ?", id, principal.getName()) == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/transaction/{id}")
    @Transactional
    public ResponseEntity<Void> assign(@PathVariable UUID id, @RequestBody Assignment input, Principal principal) {
        if (input.revision() == null || input.revision() < 0 || input.revision() == Long.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<Long> revisions = jdbc.query("SELECT revision FROM manual_transactions WHERE id = ? AND owner_id = ? AND deleted_at IS NULL FOR UPDATE",
                (rs, row) -> rs.getLong("revision"), id, principal.getName());
        if (revisions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!revisions.get(0).equals(input.revision())) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if (input.categoryId() != null && jdbc.queryForObject(
                "SELECT count(*) FROM manual_categories WHERE id = ? AND owner_id = ?", Long.class, input.categoryId(), principal.getName()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            jdbc.update("UPDATE manual_transactions SET category_id = ?, revision = revision + 1 WHERE id = ? AND owner_id = ?",
                    input.categoryId(), id, principal.getName());
        } catch (DataIntegrityViolationException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return ResponseEntity.noContent().build();
    }

    private String validName(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 80) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return value.strip();
    }

    public record Category(UUID id, String name) { }
    public record CategoryName(String name) { }
    public record Assignment(UUID categoryId, Long revision) { }
}
