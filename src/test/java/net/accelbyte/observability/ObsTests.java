// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public class ObsTests {

    @RegisterExtension
    static final OpenTelemetryExtension otel = OpenTelemetryExtension.create();

    private final Logger log = (Logger) LoggerFactory.getLogger(ObsTests.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        log.addAppender(logs);
    }

    @AfterEach
    void stopCapturing() {
        log.detachAppender(logs);
    }

    @Test
    void recordErrorMarksTheSpanAndLogsOnce() {
        Span span = Obs.startSpan("Test.Fault");
        try (Scope scope = span.makeCurrent()) {
            Obs.recordError(log, new IllegalStateException("boom"), "operation failed",
                    Map.of("ags.user.id", "user-1"));
        } finally {
            span.end();
        }

        SpanData data = otel.getSpans().get(0);
        assertEquals(StatusCode.ERROR, data.getStatus().getStatusCode());
        assertEquals("operation failed", data.getStatus().getDescription());
        assertEquals("java.lang.IllegalStateException", data.getAttributes().get(Telemetry.ERROR_TYPE));
        assertEquals("exception", data.getEvents().get(0).getName());

        assertEquals(1, logs.list.size());
        ILoggingEvent line = logs.list.get(0);
        assertEquals(Level.ERROR, line.getLevel());
        assertEquals("user-1", line.getMDCPropertyMap().get("ags.user.id"));
        assertNull(MDC.get("ags.user.id"), "fields must not leak past the log line");
    }

    @Test
    void recordClientErrorLeavesTheSpanUnsetAndWarns() {
        Span span = Obs.startSpan("Test.ClientError");
        try (Scope scope = span.makeCurrent()) {
            Obs.recordClientError(log, new IllegalArgumentException("item not found"), "item not found");
        } finally {
            span.end();
        }

        assertEquals(StatusCode.UNSET, otel.getSpans().get(0).getStatus().getStatusCode());
        assertEquals(1, logs.list.size());
        ILoggingEvent line = logs.list.get(0);
        assertEquals(Level.WARN, line.getLevel());
        assertNull(line.getThrowableProxy(), "an expected outcome is logged without a stack trace");
        assertEquals("item not found", line.getMDCPropertyMap().get(Obs.LOG_FIELD_ERROR));
    }
}
