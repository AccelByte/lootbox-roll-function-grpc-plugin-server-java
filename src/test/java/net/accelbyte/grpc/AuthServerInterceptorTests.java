// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.grpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;
import io.grpc.health.v1.HealthGrpc;
import java.util.concurrent.atomic.AtomicBoolean;
import net.accelbyte.sdk.core.AccelByteSDK;
import net.accelbyte.sdk.core.AccessTokenPayload;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * The interceptor lets a call through only with a valid access token for the app's namespace. A
 * rejected call is closed once as UNAUTHENTICATED, without echoing the caller's headers back, and
 * the service method never runs for it.
 */
public class AuthServerInterceptorTests {

    private static final String NAMESPACE = "my-namespace";
    private static final String SERVICE_METHOD = "test.Service/Call";
    private static final String HEALTH_METHOD = HealthGrpc.SERVICE_NAME + "/Check";
    private static final Metadata.Key<String> AUTHORIZATION =
            Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);

    private final AccelByteSDK sdk = mock(AccelByteSDK.class);
    private final AtomicBoolean serviceMethodRan = new AtomicBoolean();
    private AuthServerInterceptor interceptor;
    private ServerCall<String, String> call;

    @BeforeEach
    void setUp() {
        interceptor = new AuthServerInterceptor(sdk, NAMESPACE);
        ReflectionTestUtils.setField(interceptor, "enabled", true);
    }

    @Test
    void aValidTokenForTheNamespaceReachesTheServiceMethod() {
        AccessTokenPayload payload = payload(NAMESPACE);
        when(sdk.parseAccessToken("good-token", true)).thenReturn(payload);

        intercept(SERVICE_METHOD, "Bearer good-token");

        assertTrue(serviceMethodRan.get());
        verify(call, never()).close(any(Status.class), any(Metadata.class));
    }

    @Test
    void aMissingHeaderIsRejected() {
        intercept(SERVICE_METHOD, null);

        assertRejected();
    }

    @Test
    void aMalformedHeaderIsRejected() {
        intercept(SERVICE_METHOD, "Bearer");

        assertRejected();
    }

    @Test
    void aTokenTheSdkRejectsIsRejected() {
        when(sdk.parseAccessToken("bad-token", true)).thenReturn(null);

        intercept(SERVICE_METHOD, "Bearer bad-token");

        assertRejected();
    }

    @Test
    void aTokenThatFailsToParseIsRejected() {
        when(sdk.parseAccessToken("expired-token", true)).thenThrow(new RuntimeException("token expired"));

        intercept(SERVICE_METHOD, "Bearer expired-token");

        assertRejected();
    }

    @Test
    void aTokenForAnotherNamespaceIsRejected() {
        AccessTokenPayload payload = payload("other-namespace");
        when(sdk.parseAccessToken("other-token", true)).thenReturn(payload);

        intercept(SERVICE_METHOD, "Bearer other-token");

        assertRejected();
    }

    @Test
    void healthChecksNeedNoToken() {
        intercept(HEALTH_METHOD, null);

        assertTrue(serviceMethodRan.get());
    }

    @Test
    void whenDisabledEveryCallReachesTheServiceMethod() {
        ReflectionTestUtils.setField(interceptor, "enabled", false);

        intercept(SERVICE_METHOD, null);

        assertTrue(serviceMethodRan.get());
    }

    private void assertRejected() {
        assertFalse(serviceMethodRan.get(), "the service method ran for a rejected call");
        ArgumentCaptor<Status> status = ArgumentCaptor.forClass(Status.class);
        ArgumentCaptor<Metadata> trailers = ArgumentCaptor.forClass(Metadata.class);
        verify(call, times(1)).close(status.capture(), trailers.capture());
        assertEquals(Status.Code.UNAUTHENTICATED, status.getValue().getCode());
        assertNull(trailers.getValue().get(AUTHORIZATION), "the caller's token was sent back in the trailers");
    }

    private static AccessTokenPayload payload(String extendNamespace) {
        AccessTokenPayload payload = mock(AccessTokenPayload.class);
        when(payload.getExtendNamespace()).thenReturn(extendNamespace);
        return payload;
    }

    /** Runs one unary call through the interceptor, including the request that follows the headers. */
    @SuppressWarnings("unchecked")
    private void intercept(String fullMethodName, String authorization) {
        MethodDescriptor.Marshaller<String> marshaller = mock(MethodDescriptor.Marshaller.class);
        MethodDescriptor<String, String> method = MethodDescriptor.<String, String>newBuilder()
                .setType(MethodDescriptor.MethodType.UNARY)
                .setFullMethodName(fullMethodName)
                .setRequestMarshaller(marshaller)
                .setResponseMarshaller(marshaller)
                .build();
        call = mock(ServerCall.class);
        when(call.getMethodDescriptor()).thenReturn(method);

        Metadata headers = new Metadata();
        if (authorization != null) {
            headers.put(AUTHORIZATION, authorization);
        }
        ServerCallHandler<String, String> serviceMethod = (serverCall, requestHeaders) -> {
            serviceMethodRan.set(true);
            return new ServerCall.Listener<String>() {
            };
        };

        ServerCall.Listener<String> listener = interceptor.interceptCall(call, headers, serviceMethod);
        listener.onMessage("request");
        listener.onHalfClose();
    }
}
