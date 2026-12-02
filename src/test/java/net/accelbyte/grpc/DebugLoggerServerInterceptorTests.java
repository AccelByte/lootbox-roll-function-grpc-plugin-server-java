// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The interceptor logs the method and the request and response header names. It must never log a
 * header value, since the authorization header carries the caller's access token, and never a
 * request or response message.
 */
public class DebugLoggerServerInterceptorTests {

    private static final String METHOD = "test.Service/Call";
    private static final String TOKEN = "Bearer secret-access-token";
    private static final String RESPONSE_VALUE = "secret-response-value";
    private static final String PAYLOAD = "secret-payload";

    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
    private static final Metadata.Key<String> RESPONSE_HEADER =
            Metadata.Key.of("x-response-header", Metadata.ASCII_STRING_MARSHALLER);

    private final Logger log = (Logger) LoggerFactory.getLogger(DebugLoggerServerInterceptor.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private DebugLoggerServerInterceptor interceptor;

    @BeforeEach
    void captureLogs() {
        // Created before capturing so that the constructor's "initialized" line is not counted.
        interceptor = new DebugLoggerServerInterceptor();
        logs.start();
        log.addAppender(logs);
    }

    @AfterEach
    void stopCapturing() {
        log.detachAppender(logs);
    }

    @Test
    void whenEnabledLogsHeaderNamesButNeverValuesOrMessages() {
        enable(true);

        runCall(false);

        assertEquals(List.of(
                "Request path: " + METHOD,
                "Request headers: [authorization]",
                "Response path: " + METHOD,
                "Response headers: [x-response-header]"), messages());
        for (String message : messages()) {
            assertFalse(message.contains(TOKEN), "a header value was logged: " + message);
            assertFalse(message.contains(RESPONSE_VALUE), "a header value was logged: " + message);
            assertFalse(message.contains(PAYLOAD), "a message was logged: " + message);
        }
    }

    @Test
    void whenEnabledLogsTheCancelledMethod() {
        enable(true);

        runCall(true);

        assertTrue(messages().contains("Call cancelled: " + METHOD), messages().toString());
    }

    @Test
    void whenDisabledLogsNothing() {
        enable(false);

        runCall(true);

        assertEquals(List.of(), messages());
    }

    private void enable(boolean enabled) {
        ReflectionTestUtils.setField(interceptor, "enabled", enabled);
    }

    /**
     * Runs one call through the interceptor: the request carries an access token, the handler sends
     * a response header and a message, and the client either completes or cancels the call.
     */
    @SuppressWarnings("unchecked")
    private void runCall(boolean cancel) {
        MethodDescriptor.Marshaller<String> marshaller = mock(MethodDescriptor.Marshaller.class);
        MethodDescriptor<String, String> method = MethodDescriptor.<String, String>newBuilder()
                .setType(MethodDescriptor.MethodType.UNARY)
                .setFullMethodName(METHOD)
                .setRequestMarshaller(marshaller)
                .setResponseMarshaller(marshaller)
                .build();
        ServerCall<String, String> call = mock(ServerCall.class);
        when(call.getMethodDescriptor()).thenReturn(method);

        ServerCallHandler<String, String> handler = (serverCall, requestHeaders) -> {
            Metadata responseHeaders = new Metadata();
            responseHeaders.put(RESPONSE_HEADER, RESPONSE_VALUE);
            serverCall.sendHeaders(responseHeaders);
            serverCall.sendMessage(PAYLOAD);
            return new ServerCall.Listener<String>() {
            };
        };

        Metadata requestHeaders = new Metadata();
        requestHeaders.put(AUTHORIZATION, TOKEN);
        ServerCall.Listener<String> listener = interceptor.interceptCall(call, requestHeaders, handler);
        listener.onMessage(PAYLOAD);
        if (cancel) {
            listener.onCancel();
        } else {
            listener.onHalfClose();
        }
    }

    private List<String> messages() {
        return logs.list.stream().map(ILoggingEvent::getFormattedMessage).collect(Collectors.toList());
    }
}
