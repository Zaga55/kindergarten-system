package ru.ithub.app;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ParentController {

    private static final Logger log = LoggerFactory.getLogger(ParentController.class);

    private static final RowMapper<Parent> ROW = (rs, rowNum) -> new Parent(
            rs.getLong("id"), rs.getString("full_name"), rs.getString("phone"));

    private final JdbcTemplate db;

    public ParentController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "parents-service");
    }

    @GetMapping("/parents")
    public List<Parent> all() {
        return db.query("SELECT * FROM parents ORDER BY id", ROW);
    }

    @GetMapping("/parents/{id}")
    public ResponseEntity<Parent> one(@PathVariable("id") long id) {
        List<Parent> found = db.query("SELECT * FROM parents WHERE id = ?", ROW, id);
        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(found.get(0));
    }

    @PostMapping("/parents")
    public ResponseEntity<?> create(@RequestBody ParentInput in) {
        if (in.fullName() == null || in.fullName().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "fullName обязателен"));
        }
        Long id = db.queryForObject(
                "INSERT INTO parents (full_name, phone) VALUES (?, ?) RETURNING id",
                Long.class, in.fullName(), in.phone());
        log.info("Сохранено: родитель, id={}", id);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new Parent(id, in.fullName(), in.phone()));
    }

    @PutMapping("/parents/{id}")
    public ResponseEntity<?> update(@PathVariable("id") long id, @RequestBody ParentInput in) {
        int rows = db.update("UPDATE parents SET full_name = ?, phone = ? WHERE id = ?",
                in.fullName(), in.phone(), id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(new Parent(id, in.fullName(), in.phone()));
    }

    @DeleteMapping("/parents/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id) {
        int rows = db.update("DELETE FROM parents WHERE id = ?", id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        log.info("Удалено: родитель, id={}", id);
        return ResponseEntity.noContent().build();
    }
}
