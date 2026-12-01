package io.github.sye1321.paylab;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CorrelationLoggingFilterTest {

    private final CorrelationLoggingFilter filter = new CorrelationLoggingFilter();

    @Test
    void generatesCorrelationIdWhenMissing() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        filter.doFilterInternal(request, response, chain);

        String correlationId = response.getHeader(CorrelationLoggingFilter.CORRELATION_ID_HEADER);
        assertNotNull(correlationId);
        assertNull(MDC.get(CorrelationLoggingFilter.CORRELATION_ID_MDC_KEY)); // MDC cleared after request
    }

    @Test
    void preservesExistingCorrelationId() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationLoggingFilter.CORRELATION_ID_HEADER, "custom-corr-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            assertEquals("custom-corr-123", MDC.get(CorrelationLoggingFilter.CORRELATION_ID_MDC_KEY));
            ((HttpServletResponse) res).setStatus(200);
        };

        filter.doFilterInternal(request, response, chain);

        assertEquals("custom-corr-123", response.getHeader(CorrelationLoggingFilter.CORRELATION_ID_HEADER));
        assertNull(MDC.get(CorrelationLoggingFilter.CORRELATION_ID_MDC_KEY));
    }
}

