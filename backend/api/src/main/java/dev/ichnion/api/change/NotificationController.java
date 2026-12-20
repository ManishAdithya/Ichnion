package dev.ichnion.api.change;

import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.api.web.PageResult;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {

    record Item(UUID id, String type, String title, String body, boolean important, UUID monitorId, UUID changeId, Instant readAt,
                Instant createdAt, String emailStatus) {
    }

    private final JdbcClient jdbc;

    NotificationController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    PageResult<Item> list(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue = "false") boolean unread,
                          @RequestParam(defaultValue = "false") boolean important,
                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size) {
        String where = " WHERE n.user_id = :user AND n.in_app AND (NOT :unread OR n.read_at IS NULL) AND (NOT :important OR n.important)";
        Map<String, Object> params = Map.of("user", user.id(), "unread", unread, "important", important,
                "limit", PageResult.size(size), "offset", PageResult.offset(page, size));
        long total = jdbc.sql("SELECT count(*) FROM notifications n" + where).params(params).query(Long.class).single();
        List<Item> items = jdbc.sql("""
                SELECT n.id, n.type, n.title, n.body, n.important, n.monitor_id, n.change_id, n.read_at, n.created_at, e.status AS email_status
                FROM notifications n LEFT JOIN email_deliveries e ON e.notification_id = n.id""" + where
                + " ORDER BY n.created_at DESC LIMIT :limit OFFSET :offset").params(params).query(Item.class).list();
        return new PageResult<>(items, total, page, PageResult.size(size));
    }

    @GetMapping("/unread-count")
    Map<String, Long> unread(@AuthenticationPrincipal CurrentUser user) {
        return Map.of("count", jdbc.sql("SELECT count(*) FROM notifications WHERE user_id = ? AND read_at IS NULL AND in_app")
                .param(user.id()).query(Long.class).single());
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        mark(user, id, "coalesce(read_at, now())");
    }

    @PostMapping("/{id}/unread")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unread(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        mark(user, id, "NULL");
    }

    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll(@AuthenticationPrincipal CurrentUser user) {
        jdbc.sql("UPDATE notifications SET read_at = now() WHERE user_id = ? AND read_at IS NULL").param(user.id()).update();
    }

    private void mark(CurrentUser user, UUID id, String readAtSql) {
        if (jdbc.sql("UPDATE notifications SET read_at = " + readAtSql + " WHERE id = ? AND user_id = ?")
                .params(id, user.id()).update() == 0) {
            throw ApiException.notFound("Notification");
        }
    }
}
