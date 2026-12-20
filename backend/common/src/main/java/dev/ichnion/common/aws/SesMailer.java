package dev.ichnion.common.aws;

import dev.ichnion.common.service.Mailer;
import java.net.ConnectException;
import java.net.UnknownHostException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.ses.model.SesException;

/** Sends through Amazon SES. */
public class SesMailer implements Mailer {

    private final SesClient ses;
    private final String from;

    public SesMailer(SesClient ses, String from) {
        this.ses = ses;
        this.from = from;
    }

    @Override
    public String send(String to, String subject, String text) {
        try {
            return ses.sendEmail(r -> r.source(from)
                    .destination(d -> d.toAddresses(to))
                    .message(m -> m.subject(s -> s.charset("UTF-8").data(Mailer.oneLine(subject)))
                            .body(b -> b.text(t -> t.charset("UTF-8").data(text))))).messageId();
        } catch (SesException e) {
            throw new Refused(e);
        } catch (SdkClientException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConnectException || cause instanceof UnknownHostException) {
                    throw new Refused(e);
                }
            }
            throw new Uncertain(e);
        }
    }
}
