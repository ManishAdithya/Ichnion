package dev.ichnion.api.monitor;

import com.fasterxml.jackson.annotation.JsonRawValue;
import dev.ichnion.api.security.CurrentUser;
import dev.ichnion.api.security.Guard;
import dev.ichnion.api.web.ApiException;
import dev.ichnion.common.Correlation;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.aws.MessageQueue;
import dev.ichnion.common.aws.MessageQueue.Queue;
import dev.ichnion.common.aws.MessageQueue.Type;
import dev.ichnion.common.model.Enums.MonitorKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Asks a worker to read a page once. The API itself never connects to a submitted address. */
@RestController
@RequestMapping("/api/previews")
class PreviewController {

    record Request(@NotBlank @Size(max = 2048) String url, @Size(max = 500) String cssSelector, boolean renderJs,
                   @NotNull MonitorKind kind) {
    }

    /** @param result JSON written by the worker */
    record Preview(UUID id, String status, @JsonRawValue String result, String errorCode, String errorMessage) {
    }

    private final MonitorService monitors;
    private final MessageQueue queue;
    private final JdbcClient jdbc;
    private final Guard guard;
    private final int perHour;

    PreviewController(MonitorService monitors, MessageQueue queue, JdbcClient jdbc, Guard guard, IchnionProperties properties) {
        this.monitors = monitors;
        this.queue = queue;
        this.jdbc = jdbc;
        this.guard = guard;
        this.perHour = properties.limits().previewsPerHour();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, UUID> create(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Request body) {
        String url = monitors.checkSource(body.url(), body.cssSelector(), body.renderJs());
        guard.limit("preview", user.id(), perHour, Duration.ofHours(1));
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO preview_requests (id, user_id, url, css_selector, render_js, kind) VALUES (?, ?, ?, ?, ?, ?)")
                .params(id, user.id(), url, MonitorService.blankToNull(body.cssSelector()), body.renderJs(), body.kind().name()).update();
        queue.send(Queue.INTERACTIVE, Type.PREVIEW, id, Correlation.current(), Duration.ZERO);
        return Map.of("id", id);
    }

    @GetMapping("/{id}")
    Preview get(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return jdbc.sql("SELECT id, status, result::text AS result, error_code, error_message FROM preview_requests WHERE id = ? AND user_id = ?")
                .params(id, user.id()).query(Preview.class).optional().orElseThrow(() -> ApiException.notFound("Preview"));
    }
}
