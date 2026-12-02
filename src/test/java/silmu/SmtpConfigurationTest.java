package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import jakarta.mail.MessagingException;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.actuate.autoconfigure.health.HealthContributorAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.mail.MailHealthContributorAutoConfiguration;
import org.springframework.boot.actuate.health.*;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class SmtpConfigurationTest {
    private ApplicationContextRunner configured() {
        return new ApplicationContextRunner().withInitializer(context -> {
            try {
                for (var source : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml")))
                    context.getEnvironment().getPropertySources().addLast(source);
            } catch (IOException ex) { throw new UncheckedIOException(ex); }
        }).withPropertyValues("SMTP_ENABLED=true");
    }

    @Test @Timeout(20)
    void slowServerGreetingIsAcceptedWithoutTheFormerFiveSecondFailure() throws Exception {
        try (var server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
             var executor = Executors.newSingleThreadExecutor()) {
            server.setSoTimeout(10000);
            var conversation = executor.submit(() -> {
                try (var socket = server.accept();
                     var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                     var out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII))) {
                    socket.setSoTimeout(10000);
                    Thread.sleep(6200);
                    out.write("220 localhost SMTP ready\r\n"); out.flush();
                    for (String command; (command = in.readLine()) != null;) {
                        if (command.startsWith("QUIT")) {
                            out.write("221 Goodbye\r\n"); out.flush(); break;
                        }
                        out.write(command.startsWith("EHLO") || command.startsWith("HELO")
                            ? "250 localhost\r\n" : "500 Unexpected command\r\n");
                        out.flush();
                    }
                }
                return null;
            });
            configured().withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
                .withPropertyValues("spring.mail.host=127.0.0.1", "spring.mail.port=" + server.getLocalPort(),
                    "spring.mail.username=", "spring.mail.password=",
                    "spring.mail.properties.mail.smtp.auth=false",
                    "spring.mail.properties.mail.smtp.starttls.enable=false",
                    "spring.mail.properties.mail.smtp.starttls.required=false",
                    "spring.mail.properties.mail.smtp.ssl.enable=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThatCode(() -> context.getBean(JavaMailSenderImpl.class).testConnection())
                        .doesNotThrowAnyException();
                });
            conversation.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void applicationHealthKeepsCheckingTheDatabaseWithoutOpeningSmtpConnections() throws Exception {
        var sender = mock(JavaMailSenderImpl.class);
        doThrow(new MessagingException("SMTP unavailable")).when(sender).testConnection();
        var databaseUp = new AtomicBoolean(true);
        configured().withConfiguration(AutoConfigurations.of(HealthContributorAutoConfiguration.class,
                HealthEndpointAutoConfiguration.class, MailHealthContributorAutoConfiguration.class))
            .withBean(JavaMailSenderImpl.class, () -> sender)
            .withBean("databaseHealthIndicator", HealthIndicator.class,
                () -> () -> databaseUp.get() ? Health.up().build() : Health.down().build())
            .run(context -> {
                var health = context.getBean(HealthEndpoint.class);
                assertThat(health.health().getStatus()).isEqualTo(Status.UP);
                databaseUp.set(false);
                assertThat(health.health().getStatus()).isEqualTo(Status.DOWN);
                verifyNoInteractions(sender);
            });
    }
}
