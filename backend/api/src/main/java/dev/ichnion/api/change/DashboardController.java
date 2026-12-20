package dev.ichnion.api.change;

import dev.ichnion.api.security.CurrentUser;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Every number is counted from stored rows at request time. */
@RestController
class DashboardController {

    record Totals(long activeMonitors, long totalMonitors, long checksCompleted, long checksFailed, long changesDetected,
                  long unreadNotifications) {
    }

    record Day(LocalDate day, long changes, long succeeded, long failed, long notifications, long emails) {
    }

    record CategoryCount(String category, long count) {
    }

    record Dashboard(int days, Totals totals, List<Day> daily, List<CategoryCount> categories) {
    }

    private final JdbcClient jdbc;

    DashboardController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/api/dashboard")
    Dashboard dashboard(@AuthenticationPrincipal CurrentUser user, @RequestParam(defaultValue = "30") int days) {
        int window = Math.max(7, Math.min(days, 90));
        Totals totals = jdbc.sql("""
                WITH mine AS (SELECT id, status FROM monitors WHERE user_id = :user),
                     jobs AS (SELECT status FROM monitoring_jobs WHERE monitor_id IN (SELECT id FROM mine)
                              AND finished_at >= current_date - (:days - 1) AND error_code IS DISTINCT FROM 'MONITOR_PAUSED')
                SELECT (SELECT count(*) FROM mine WHERE status = 'ACTIVE') AS active_monitors,
                       (SELECT count(*) FROM mine) AS total_monitors,
                       (SELECT count(*) FROM jobs WHERE status = 'SUCCEEDED') AS checks_completed,
                       (SELECT count(*) FROM jobs WHERE status = 'FAILED') AS checks_failed,
                       (SELECT count(*) FROM changes WHERE monitor_id IN (SELECT id FROM mine)
                               AND detected_at >= current_date - (:days - 1)) AS changes_detected,
                       (SELECT count(*) FROM notifications WHERE user_id = :user AND read_at IS NULL AND in_app) AS unread_notifications""")
                .param("user", user.id()).param("days", window).query(Totals.class).single();
        List<Day> daily = jdbc.sql("""
                WITH mine AS (SELECT id FROM monitors WHERE user_id = :user),
                     since AS (SELECT (current_date - (:days - 1))::timestamptz AS at),
                     c AS (SELECT detected_at::date AS day, count(*) AS n FROM changes
                           WHERE monitor_id IN (SELECT id FROM mine) AND detected_at >= (SELECT at FROM since) GROUP BY 1),
                     j AS (SELECT finished_at::date AS day, count(*) FILTER (WHERE status = 'SUCCEEDED') AS ok,
                                  count(*) FILTER (WHERE status = 'FAILED') AS bad FROM monitoring_jobs
                           WHERE monitor_id IN (SELECT id FROM mine) AND finished_at >= (SELECT at FROM since)
                             AND error_code IS DISTINCT FROM 'MONITOR_PAUSED' GROUP BY 1),
                     n AS (SELECT n.created_at::date AS day, count(*) FILTER (WHERE n.in_app) AS inapp,
                                  count(*) FILTER (WHERE e.status = 'SENT') AS emails
                           FROM notifications n LEFT JOIN email_deliveries e ON e.notification_id = n.id
                           WHERE n.user_id = :user AND n.created_at >= (SELECT at FROM since) GROUP BY 1)
                SELECT d::date AS day, coalesce(c.n, 0) AS changes, coalesce(j.ok, 0) AS succeeded, coalesce(j.bad, 0) AS failed,
                       coalesce(n.inapp, 0) AS notifications, coalesce(n.emails, 0) AS emails
                FROM generate_series(current_date - (:days - 1), current_date, interval '1 day') d
                LEFT JOIN c ON c.day = d::date LEFT JOIN j ON j.day = d::date LEFT JOIN n ON n.day = d::date ORDER BY d""")
                .param("user", user.id()).param("days", window).query(Day.class).list();
        List<CategoryCount> categories = jdbc.sql("""
                SELECT c.category, count(*) AS count FROM changes c JOIN monitors m ON m.id = c.monitor_id
                WHERE m.user_id = :user AND c.detected_at >= current_date - (:days - 1) GROUP BY 1 ORDER BY 2 DESC, 1""")
                .param("user", user.id()).param("days", window).query(CategoryCount.class).list();
        return new Dashboard(window, totals, daily, categories);
    }
}
