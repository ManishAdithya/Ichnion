package dev.ichnion.api.monitor;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.IchnionProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/collections")
class CollectionController {

    record Request(@NotBlank @Size(max = 80) String name, @Size(max = 300) String description) {
    }

    record Item(UUID id, String name, String description, Instant createdAt, long monitorCount, long recentChanges) {
    }

    private static final String SELECT = """
            SELECT c.id, c.name, c.description, c.created_at,
                   (SELECT count(*) FROM collection_monitors cm WHERE cm.collection_id = c.id) AS monitor_count,
                   (SELECT count(*) FROM collection_monitors cm JOIN changes ch ON ch.monitor_id = cm.monitor_id
                    WHERE cm.collection_id = c.id AND ch.detected_at > now() - interval '7 days') AS recent_changes
            FROM collections c WHERE c.user_id = :user""";

    private final JdbcClient jdbc;
    private final MonitorService monitors;
    private final int limit;

    CollectionController(JdbcClient jdbc, MonitorService monitors, IchnionProperties properties) {
        this.jdbc = jdbc;
        this.monitors = monitors;
        this.limit = properties.limits().collectionsPerUser();
    }

    @GetMapping
    List<Item> list(@AuthenticationPrincipal CurrentUser user) {
        return jdbc.sql(SELECT + " ORDER BY c.name").param("user", user.id()).query(Item.class).list();
    }

    @GetMapping("/{id}")
    Item get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return jdbc.sql(SELECT + " AND c.id = :id").param("user", user.id()).param("id", id).query(Item.class).optional()
                .orElseThrow(() -> ApiException.notFound("Collection"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Item create(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Request body) {
        if (jdbc.sql("SELECT count(*) FROM collections WHERE user_id = ?").param(user.id()).query(Long.class).single() >= limit) {
            throw ApiException.conflict("COLLECTION_LIMIT", "You have reached the limit of " + limit + " collections");
        }
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO collections (id, user_id, name, description) VALUES (?, ?, ?, ?)")
                    .params(id, user.id(), body.name().strip(), MonitorService.blankToNull(body.description())).update();
        } catch (DuplicateKeyException e) {
            throw duplicate();
        }
        return get(user, id);
    }

    @PutMapping("/{id}")
    Item update(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @Valid @RequestBody Request body) {
        try {
            jdbc.sql("UPDATE collections SET name = ?, description = ?, updated_at = now() WHERE id = ? AND user_id = ?")
                    .params(body.name().strip(), MonitorService.blankToNull(body.description()), id, user.id()).update();
        } catch (DuplicateKeyException e) {
            throw duplicate();
        }
        return get(user, id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        if (jdbc.sql("DELETE FROM collections WHERE id = ? AND user_id = ?").params(id, user.id()).update() == 0) {
            throw ApiException.notFound("Collection");
        }
    }

    @PutMapping("/{id}/monitors/{monitorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void add(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @PathVariable UUID monitorId) {
        get(user, id);
        monitors.owned(user.id(), monitorId);
        jdbc.sql("INSERT INTO collection_monitors (collection_id, monitor_id) VALUES (?, ?) ON CONFLICT DO NOTHING")
                .params(id, monitorId).update();
    }

    @DeleteMapping("/{id}/monitors/{monitorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @PathVariable UUID monitorId) {
        get(user, id);
        jdbc.sql("DELETE FROM collection_monitors WHERE collection_id = ? AND monitor_id = ?").params(id, monitorId).update();
    }

    private static ApiException duplicate() {
        return ApiException.conflict("DUPLICATE_NAME", "You already have a collection with that name");
    }
}
