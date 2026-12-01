package io.github.sye1321.paylab.webhook;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebhookSignerTest {

    @Test
    void signerComputesDeterministicHmacSha256() {
        WebhookSigner signer = new WebhookSigner("secret-12345");
        long timestamp = 1700000000L;
        byte[] body = "{\"status\":\"SUCCEEDED\"}".getBytes(StandardCharsets.UTF_8);

        String sig1 = signer.sign(timestamp, body);
        String sig2 = signer.sign(timestamp, body);

        assertNotNull(sig1);
        assertEquals(64, sig1.length());
        assertEquals(sig1, sig2);
    }

    @Test
    void differentTimestampProducesDifferentSignature() {
        WebhookSigner signer = new WebhookSigner("secret-12345");
        byte[] body = "{\"status\":\"SUCCEEDED\"}".getBytes(StandardCharsets.UTF_8);

        String sig1 = signer.sign(1700000000L, body);
        String sig2 = signer.sign(1700000001L, body);

        assertNotEquals(sig1, sig2);
    }

    @Test
    void differentBodyProducesDifferentSignature() {
        WebhookSigner signer = new WebhookSigner("secret-12345");
        long timestamp = 1700000000L;
        byte[] body1 = "{\"status\":\"SUCCEEDED\"}".getBytes(StandardCharsets.UTF_8);
        byte[] body2 = "{\"status\":\"FAILED\"}".getBytes(StandardCharsets.UTF_8);

        String sig1 = signer.sign(timestamp, body1);
        String sig2 = signer.sign(timestamp, body2);

        assertNotEquals(sig1, sig2);
    }

    @Test
    void rejectsBlankSecret() {
        assertThrows(IllegalArgumentException.class, () -> new WebhookSigner(""));
        assertThrows(IllegalArgumentException.class, () -> new WebhookSigner("   "));
        assertThrows(IllegalArgumentException.class, () -> new WebhookSigner(null));
    }
}

