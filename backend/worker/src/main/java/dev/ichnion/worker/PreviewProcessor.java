package dev.ichnion.worker;

import tools.jackson.databind.json.JsonMapper;
import dev.ichnion.common.engine.ExtractedContent;
import dev.ichnion.common.engine.ExtractedField;
import dev.ichnion.common.engine.JobField;
import dev.ichnion.common.engine.JobFieldExtractor;
import dev.ichnion.common.net.FetchException;
import dev.ichnion.worker.PageReader.Read;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads a page once so the user can see what a monitor would watch. */
@Component
class PreviewProcessor {

    private static final int PREVIEW_LINES = 200;

    private record Request(String url, String cssSelector, boolean renderJs, String kind) {
    }

    /** The shape the API passes through to the browser. */
    record Result(String finalUrl, String title, List<String> lines, int totalLines, String contentHash,
                  Map<JobField, ExtractedField> jobFields) {
    }

    private final JdbcClient jdbc;
    private final PageReader reader;
    private final JsonMapper json;
    private final JobFieldExtractor jobFields = new JobFieldExtractor();

    PreviewProcessor(JdbcClient jdbc, PageReader reader, JsonMapper json) {
        this.jdbc = jdbc;
        this.reader = reader;
        this.json = json;
    }

    void process(UUID id) {
        Request request = jdbc.sql("SELECT url, css_selector, render_js, kind FROM preview_requests WHERE id = ? AND status = 'PENDING'")
                .param(id).query(Request.class).optional().orElse(null);
        if (request == null) {
            return;
        }
        try {
            Read read = reader.read(request.url(), request.cssSelector(), request.renderJs());
            ExtractedContent content = read.content();
            Result result = new Result(read.page().finalUrl().toString(), content.title(),
                    content.lines().stream().limit(PREVIEW_LINES).toList(), content.lines().size(), content.contentHash(),
                    request.kind().equals("JOB") ? jobFields.extract(content.lines()) : Map.of());
            jdbc.sql("UPDATE preview_requests SET status = 'SUCCEEDED', result = ?::jsonb, updated_at = now() WHERE id = ?")
                    .params(json.writeValueAsString(result), id).update();
        } catch (FetchException e) {
            jdbc.sql("UPDATE preview_requests SET status = 'FAILED', error_code = ?, error_message = left(?, 500), updated_at = now() WHERE id = ?")
                    .params(e.code().name(), e.getMessage(), id).update();
        }
    }
}
