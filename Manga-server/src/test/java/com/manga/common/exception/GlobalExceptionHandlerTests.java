package com.manga.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void doesNotWriteJsonAfterAnEventStreamHasDisconnected() throws IOException {
        var response = new MockHttpServletResponse();
        response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
        response.flushBuffer();
        assertThat(handler.handleIoException(new IOException("closed"), response)).isNull();
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @Test
    void unrelatedIoFailuresStillReportAnError() {
        var response = new MockHttpServletResponse();
        assertThat(handler.handleIoException(new IOException("failed"), response).getStatusCode().is5xxServerError()).isTrue();
    }
}
