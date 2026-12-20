package dev.ichnion.common.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.ichnion.common.IchnionProperties.Smtp;
import dev.ichnion.common.IchnionProperties.SmtpSecurity;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Talks to a scripted SMTP server. What matters is telling "no" apart from "maybe". */
class SmtpMailerTest {

    private ServerSocket server;
    private final StringBuffer received = new StringBuffer();
    private volatile String recipientReply = "250 ok";
    private volatile boolean hangUpAfterData;

    @BeforeEach
    void start() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread.ofVirtual().start(() -> {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    converse(client);
                } catch (IOException e) {
                    // The test closed the server or the client left.
                }
            }
        });
    }

    @AfterEach
    void stop() throws IOException {
        server.close();
    }

    private void converse(Socket client) throws IOException {
        var in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
        say(client, "220 test");
        String line;
        while ((line = in.readLine()) != null) {
            received.append(line).append('\n');
            if (line.startsWith("RCPT")) {
                say(client, recipientReply);
            } else if (line.equals("DATA")) {
                say(client, "354 go on");
                while (!(line = in.readLine()).equals(".")) {
                    received.append(line).append('\n');
                }
                if (hangUpAfterData) {
                    return;
                }
                say(client, "250 queued");
            } else {
                say(client, "250 ok");
            }
        }
    }

    private static void say(Socket client, String reply) throws IOException {
        client.getOutputStream().write((reply + "\r\n").getBytes(StandardCharsets.US_ASCII));
    }

    private Mailer mailer(SmtpSecurity security) {
        return new SmtpMailer(new Smtp("127.0.0.1", server.getLocalPort(), "", "", security), "Ichnion <no-reply@ichnion.test>");
    }

    @Test
    void sendsPlainTextAndKeepsTheSubjectOnOneLine() {
        assertThat(mailer(SmtpSecurity.NONE).send("a@mail.test", "Price\r\nBcc: victim@mail.test", "Now $5")).isNotBlank();
        assertThat(received.toString()).contains("RCPT TO:<a@mail.test>", "Subject: Price Bcc: victim@mail.test", "text/plain", "Now $5")
                .doesNotContain("RCPT TO:<victim@mail.test>").doesNotContain("\nBcc:");
    }

    @Test
    void aRejectedRecipientOrUnreachableServerCanBeRetried() throws IOException {
        recipientReply = "550 no such user";
        assertThatThrownBy(() -> mailer(SmtpSecurity.NONE).send("a@mail.test", "s", "t")).isInstanceOf(Mailer.Refused.class);
        Mailer unreachable = mailer(SmtpSecurity.NONE);
        server.close();
        assertThatThrownBy(() -> unreachable.send("a@mail.test", "s", "t")).isInstanceOf(Mailer.Refused.class);
    }

    @Test
    void aConnectionLostAfterTheMessageWasHandedOverIsUncertain() {
        hangUpAfterData = true;
        assertThatThrownBy(() -> mailer(SmtpSecurity.NONE).send("a@mail.test", "s", "t")).isInstanceOf(Mailer.Uncertain.class);
    }

    @Test
    void neverFallsBackToAnUnencryptedConnection() {
        assertThatThrownBy(() -> mailer(SmtpSecurity.STARTTLS).send("a@mail.test", "s", "secret")).isInstanceOf(RuntimeException.class);
        assertThat(received.toString()).doesNotContain("secret").doesNotContain("MAIL FROM");
    }
}
