package ru.ithub.app;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@RestController
public class KidApplicationController {

    private static final Logger log = LoggerFactory.getLogger(KidApplicationController.class);
    private static final String CACHE_KEY = "kid-applications:all";

    private static final RowMapper<KidApplication> ROW = (rs, rowNum) -> new KidApplication(
            rs.getLong("id"), rs.getLong("parent_id"),
            rs.getString("child_name"), rs.getString("group_name"),
            rs.getInt("age"), rs.getBoolean("approved"));

    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final RestClient people;
    private final RestClient notify;

    public KidApplicationController(JdbcTemplate db, StringRedisTemplate redis,
            ObjectMapper json, @Value("${app.people-url}") String peopleUrl,
            @Value("${app.notify-url}") String notifyUrl) {
        this.db = db;
        this.redis = redis;
        this.json = json;
        this.people = RestClient.create(peopleUrl);
        this.notify = RestClient.create(notifyUrl);
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "service", "kid-applications-service");
    }

    @GetMapping("/kid-applications")
    public ResponseEntity<List<KidApplication>> all() throws Exception {
        String cached = redis.opsForValue().get(CACHE_KEY);
        if (cached != null) {
            List<KidApplication> list = json.readValue(
                    cached, new TypeReference<List<KidApplication>>() {});
            return ResponseEntity.ok().header("X-Cache", "HIT").body(list);
        }

        List<KidApplication> list = db.query(
                "SELECT * FROM kid_applications ORDER BY id", ROW);
        redis.opsForValue().set(CACHE_KEY, json.writeValueAsString(list), Duration.ofSeconds(30));
        return ResponseEntity.ok().header("X-Cache", "MISS").body(list);
    }

    @GetMapping("/kid-applications/{id}")
    public ResponseEntity<KidApplication> one(@PathVariable("id") long id) {
        List<KidApplication> found = db.query(
                "SELECT * FROM kid_applications WHERE id = ?", ROW, id);
        if (found.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(found.get(0));
    }

    @PostMapping("/kid-applications")
    public ResponseEntity<?> create(@RequestBody KidApplicationInput in) {
        if (in.childName() == null || in.childName().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "childName обязателен"));
        }

        try {
            people.get().uri("/parents/{id}", in.parentId()).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            return ResponseEntity.badRequest()
                    .body(Map.of("error", "родитель не найден: " + in.parentId()));
        } catch (RestClientException e) {
            log.error("Сервис parents-service недоступен: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", "parents-service недоступен"));
        }

        Long id = db.queryForObject(
                "INSERT INTO kid_applications (parent_id, child_name, group_name, age, approved) "
                        + "VALUES (?, ?, ?, ?, ?) RETURNING id",
                Long.class, in.parentId(), in.childName(), in.groupName(), in.age(), in.approved());

        redis.delete(CACHE_KEY);
        sendNotification("Новая запись — заявление #" + id + ": " + in.childName()
                + " (родитель id=" + in.parentId() + ")");
        log.info("Сохранено: заявление, id={}", id);
        return ResponseEntity.status(HttpStatus.CREATED).body(new KidApplication(
                id, in.parentId(), in.childName(), in.groupName(), in.age(), in.approved()));
    }

    @PutMapping("/kid-applications/{id}")
    public ResponseEntity<?> update(@PathVariable("id") long id,
            @RequestBody KidApplicationInput in) {
        int rows = db.update(
                "UPDATE kid_applications SET parent_id = ?, child_name = ?, "
                        + "group_name = ?, age = ?, approved = ? WHERE id = ?",
                in.parentId(), in.childName(), in.groupName(), in.age(), in.approved(), id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        redis.delete(CACHE_KEY);
        return ResponseEntity.ok(new KidApplication(
                id, in.parentId(), in.childName(), in.groupName(), in.age(), in.approved()));
    }

    @DeleteMapping("/kid-applications/{id}")
    public ResponseEntity<Void> delete(@PathVariable("id") long id) {
        int rows = db.update("DELETE FROM kid_applications WHERE id = ?", id);
        if (rows == 0) {
            return ResponseEntity.notFound().build();
        }
        redis.delete(CACHE_KEY);
        sendNotification("Удалено: заявление #" + id);
        return ResponseEntity.noContent().build();
    }

    private void sendNotification(String text) {
        try {
            notify.post().uri("/notify")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("message", text))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Уведомление не отправлено: {}", e.getMessage());
        }
    }
}
