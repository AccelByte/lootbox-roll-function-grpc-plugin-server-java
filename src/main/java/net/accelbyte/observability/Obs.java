// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.observability;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.MDC;

/**
 * Helpers for spans, error reporting and keeping the trace across threads.
 *
 * <p>Logging is plain SLF4J. The javaagent puts {@code trace_id} and {@code span_id} on the MDC
 * while a span is current, and {@code logback-spring.xml} writes them on every line, so any log
 * line written while handling a request is correlated with its trace without extra code.
 */
public final class Obs {

    // MDC key for the error message on a WARN line written by recordClientError.
    static final String LOG_FIELD_ERROR = "error";

    private Obs() {}

    /**
     * Starts a manual span. Name it {@code [package.]Type.Method} with the proto method name, so
     * every language's version of the app produces the same span names. Make it current with
     * try-with-resources and end it in a finally block:
     *
     * <pre>{@code
     * Span span = Obs.startSpan("MyService.MyMethod");
     * try (Scope scope = span.makeCurrent()) {
     *     ...
     * } finally {
     *     span.end();
     * }
     * }</pre>
     */
    public static Span startSpan(String name) {
        return startSpan(name, SpanKind.INTERNAL);
    }

    public static Span startSpan(String name, SpanKind kind) {
        return Telemetry.tracer().spanBuilder(name).setSpanKind(kind).startSpan();
    }

    /** The current span, for adding attributes to a span the agent started. */
    public static Span currentSpan() {
        return Span.current();
    }

    /**
     * Reports a fault: marks the current span as an error with {@code msg} as its description,
     * records the exception and its type on the span, and writes exactly one ERROR log line.
     *
     * <p>Report an error once, where it is handled. Code that only wraps and rethrows an error
     * must not report it too, or one failure turns into several log lines.
     *
     * @param msg a constant message; put variable detail in {@code fields}
     * @param fields extra log fields, which must also be listed in logback-spring.xml
     */
    public static void recordError(Logger log, Throwable t, String msg, Map<String, String> fields) {
        Span span = Span.current();
        span.setStatus(StatusCode.ERROR, msg);
        if (t != null) {
            span.recordException(t);
            span.setAttribute(Telemetry.ERROR_TYPE, t.getClass().getName());
        }

        try (MdcFields ignored = MdcFields.put(fields)) {
            log.error(msg, t);
        }
    }

    public static void recordError(Logger log, Throwable t, String msg) {
        recordError(log, t, msg, Map.of());
    }

    /**
     * Reports an expected outcome caused by the caller, such as a resource that does not exist or
     * a request that is not authorized. The span status is left unset, because the app worked as
     * designed, and one WARN line is written with the error message and no stack trace.
     */
    public static void recordClientError(
            Logger log, Throwable t, String msg, Map<String, String> fields) {
        Span span = Span.current();
        Map<String, String> logFields = new HashMap<>(fields == null ? Map.of() : fields);
        if (t != null) {
            span.addEvent(msg, Attributes.of(Telemetry.ERROR_TYPE, t.getClass().getName()));
            logFields.put(LOG_FIELD_ERROR, String.valueOf(t.getMessage()));
        } else {
            span.addEvent(msg);
        }

        try (MdcFields ignored = MdcFields.put(logFields)) {
            log.warn(msg);
        }
    }

    public static void recordClientError(Logger log, Throwable t, String msg) {
        recordClientError(log, t, msg, Map.of());
    }

    /**
     * Keeps the caller's trace for work that runs on another thread, so spans and log lines from
     * that work belong to the same trace:
     *
     * <pre>{@code
     * executor.execute(Obs.detach(() -> publishEvent(event)));
     * }</pre>
     */
    public static Runnable detach(Runnable task) {
        return Context.current().wrap(task);
    }

    public static <T> Callable<T> detach(Callable<T> task) {
        return Context.current().wrap(task);
    }

    /** Wraps an executor so every task submitted to it keeps the submitting thread's trace. */
    public static Executor detach(Executor executor) {
        return Context.taskWrapping(executor);
    }

    /** Puts fields on the MDC for one try-with-resources block, then restores the previous values. */
    private static final class MdcFields implements AutoCloseable {
        private final Map<String, String> previous = new HashMap<>();

        private MdcFields(Map<String, String> fields) {
            fields.forEach((key, value) -> {
                previous.put(key, MDC.get(key));
                MDC.put(key, value);
            });
        }

        static MdcFields put(Map<String, String> fields) {
            return new MdcFields(fields == null ? Map.of() : fields);
        }

        @Override
        public void close() {
            previous.forEach((key, value) -> {
                if (value == null) {
                    MDC.remove(key);
                } else {
                    MDC.put(key, value);
                }
            });
        }
    }
}
