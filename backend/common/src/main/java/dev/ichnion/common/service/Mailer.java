package dev.ichnion.common.service;

/** Plain-text email. Text only, so content from monitored pages cannot carry markup. */
public interface Mailer {

    /** The message was definitely not accepted, so sending it again is safe. */
    class Refused extends RuntimeException {
        public Refused(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }

    /** The message may or may not have been accepted. Sending it again could deliver it twice. */
    class Uncertain extends RuntimeException {
        public Uncertain(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }

    /** Returns the provider's message id. */
    String send(String to, String subject, String text);

    static String oneLine(String subject) {
        return subject.replaceAll("\\s+", " ").strip();
    }
}
