package dev.ichnion.common.service;

import dev.ichnion.common.IchnionProperties;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.MimeMessage;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.Properties;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.util.MailConnectException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

/** Sends through any SMTP provider, for installations without Amazon SES. */
public class SmtpMailer implements Mailer {

    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();
    private final String from;

    public SmtpMailer(IchnionProperties.Smtp smtp, String from) {
        this.from = from;
        boolean authenticate = smtp.username() != null && !smtp.username().isBlank();
        sender.setHost(smtp.host());
        sender.setPort(smtp.port());
        sender.setDefaultEncoding("UTF-8");
        if (authenticate) {
            sender.setUsername(smtp.username());
            sender.setPassword(smtp.password());
        }
        Properties mail = sender.getJavaMailProperties();
        mail.put("mail.smtp.auth", String.valueOf(authenticate));
        mail.put("mail.smtp.connectiontimeout", "10000");
        mail.put("mail.smtp.timeout", "15000");
        mail.put("mail.smtp.writetimeout", "15000");
        switch (smtp.security()) {
            case STARTTLS -> {
                // Required, not merely offered: otherwise an attacker on the path could strip the encryption.
                mail.put("mail.smtp.starttls.enable", "true");
                mail.put("mail.smtp.starttls.required", "true");
                mail.put("mail.smtp.ssl.checkserveridentity", "true");
            }
            case TLS -> {
                mail.put("mail.smtp.ssl.enable", "true");
                mail.put("mail.smtp.ssl.checkserveridentity", "true");
            }
            case NONE -> {
                // For a mail catcher on the same machine.
            }
        }
    }

    @Override
    public String send(String to, String subject, String text) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(Mailer.oneLine(subject));
            helper.setText(text);
            sender.send(message);
            return message.getMessageID();
        } catch (MessagingException e) {
            throw new Refused(e);
        } catch (MailException e) {
            throw refused(e) ? new Refused(e) : new Uncertain(e);
        }
    }

    /** True when the server answered no, or was never reached. */
    private static boolean refused(MailException e) {
        if (chain(e)) {
            return true;
        }
        if (e instanceof MailSendException failure) {
            for (Exception each : failure.getMessageExceptions()) {
                if (chain(each)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean chain(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            // A code below 400 means the connection died with no answer, perhaps after the message was accepted.
            if (cause instanceof SMTPSendFailedException failure && failure.getReturnCode() < 400) {
                return false;
            }
            if (cause instanceof SendFailedException || cause instanceof AuthenticationFailedException
                    || cause instanceof MailConnectException || cause instanceof ConnectException
                    || cause instanceof UnknownHostException) {
                return true;
            }
        }
        return false;
    }
}
