package io.github.sye1321.paylab.run;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebhookUrlValidatorTest {

    @Test
    void allowsConfiguredLocalhostTargets() {
        WebhookUrlValidator validator = new WebhookUrlValidator("localhost,127.0.0.1,::1");

        assertEquals("http://localhost:8081/webhook", validator.validate("http://localhost:8081/webhook"));
        assertEquals("http://127.0.0.1:9000/callback", validator.validate("http://127.0.0.1:9000/callback"));
        assertEquals("https://localhost/paylab", validator.validate("https://localhost/paylab"));
    }

    @Test
    void rejectsDisallowedHostsForSsrfProtection() {
        WebhookUrlValidator validator = new WebhookUrlValidator("localhost,127.0.0.1");

        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://169.254.169.254/latest/meta-data"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://evil.internal.network/"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://example.com/callback"));
    }

    @Test
    void rejectsNonHttpSchemes() {
        WebhookUrlValidator validator = new WebhookUrlValidator("localhost");

        assertThrows(IllegalArgumentException.class, () -> validator.validate("ftp://localhost/test"));
        assertThrows(IllegalArgumentException.class, () -> validator.validate("file:///etc/passwd"));
    }

    @Test
    void rejectsUserInfoInUrl() {
        WebhookUrlValidator validator = new WebhookUrlValidator("localhost");

        assertThrows(IllegalArgumentException.class, () -> validator.validate("http://user:pass@localhost:8080/webhook"));
    }
}

