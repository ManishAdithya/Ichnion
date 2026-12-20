package dev.ichnion.common.aws;

import dev.ichnion.common.IchnionProperties;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.ses.SesClient;

/** Plain-text email through Amazon SES. Text only, so content from monitored pages cannot carry markup. */
@Component
public class Mailer {

    private final SesClient ses;
    private final String from;

    public Mailer(SesClient ses, IchnionProperties properties) {
        this.ses = ses;
        this.from = properties.aws().emailFrom();
    }

    /** Returns the SES message id. */
    public String send(String to, String subject, String text) {
        String oneLine = subject.replaceAll("\\s+", " ").strip();
        return ses.sendEmail(r -> r.source(from)
                .destination(d -> d.toAddresses(to))
                .message(m -> m.subject(s -> s.charset("UTF-8").data(oneLine))
                        .body(b -> b.text(t -> t.charset("UTF-8").data(text))))).messageId();
    }
}
