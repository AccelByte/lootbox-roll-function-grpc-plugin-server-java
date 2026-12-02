// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.grpc;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

/**
 * The interceptor closes a call whose handler threw, with a status that matches the exception, and
 * reports the exception once. It must not rethrow: the call is already closed, and gRPC would log
 * the exception a second time.
 */
public class ExceptionServerInterceptorTests {

    private final Logger log = (Logger) LoggerFactory.getLogger(ExceptionServerInterceptor.class);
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
    void anInvalidArgumentClosesTheCallAsInvalidArgumentAndWarns() {
        Status status = handle(ServerCall.Listener::onHalfClose, new IllegalArgumentException("bad quantity"));

        assertEquals(Status.Code.INVALID_ARGUMENT, status.getCode());
        assertEquals("bad quantity", status.getDescription());
        assertEquals(1, logs.list.size());
        assertEquals(Level.WARN, logs.list.get(0).getLevel());
        assertNull(logs.list.get(0).getThrowableProxy(), "a client error is logged without a stack trace");
    }

    @Test
    void anyOtherExceptionClosesTheCallAsUnknownAndLogsOneError() {
        Status status = handle(ServerCall.Listener::onHalfClose, new IllegalStateException("boom"));

        assertEquals(Status.Code.UNKNOWN, status.getCode());
        assertEquals(1, logs.list.size());
        assertEquals(Level.ERROR, logs.list.get(0).getLevel());
    }

    @Test
    void anExceptionFromOnReadyIsHandledTheSameWay() {
        Status status = handle(ServerCall.Listener::onReady, new IllegalStateException("boom"));

        assertEquals(Status.Code.UNKNOWN, status.getCode());
        assertEquals(1, logs.list.size());
        assertEquals(Level.ERROR, logs.list.get(0).getLevel());
    }

    /**
     * Runs one listener event whose handler throws {@code thrown}, asserts that the interceptor
     * neither rethrows nor closes the call twice, and returns the status the call was closed with.
     */
    @SuppressWarnings("unchecked")
    private Status handle(Consumer<ServerCall.Listener<Object>> event, RuntimeException thrown) {
        ServerCall<Object, Object> call = mock(ServerCall.class);
        ServerCall.Listener<Object> failing = new ServerCall.Listener<Object>() {
            @Override
            public void onHalfClose() {
                throw thrown;
            }

            @Override
            public void onReady() {
                throw thrown;
            }
        };
        ServerCallHandler<Object, Object> handler = (c, headers) -> failing;

        ServerCall.Listener<Object> listener =
                new ExceptionServerInterceptor().interceptCall(call, new Metadata(), handler);
        assertDoesNotThrow(() -> event.accept(listener), "the exception must not be rethrown");

        ArgumentCaptor<Status> status = ArgumentCaptor.forClass(Status.class);
        verify(call, times(1)).close(status.capture(), any(Metadata.class));
        return status.getValue();
    }
}
