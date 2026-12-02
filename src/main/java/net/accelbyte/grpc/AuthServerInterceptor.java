package net.accelbyte.grpc;

import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.grpc.health.v1.HealthGrpc;
import lombok.extern.slf4j.Slf4j;
import net.accelbyte.sdk.core.AccelByteSDK;
import net.accelbyte.sdk.core.AccessTokenPayload;
import net.accelbyte.observability.Obs;

import org.apache.logging.log4j.util.Strings;
import org.lognet.springboot.grpc.GRpcGlobalInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;

import java.util.Objects;

@Slf4j
@GRpcGlobalInterceptor
@Order(20)
public class AuthServerInterceptor implements ServerInterceptor {

    @Value("${plugin.grpc.server.interceptor.auth.enabled:false}")
    private boolean enabled;
    private AccelByteSDK sdk;
    private String namespace;

    @Autowired
    public AuthServerInterceptor(
            AccelByteSDK sdk,
            @Value("${app.namespace}") String namespace) {

        this.sdk = sdk;

        this.namespace = namespace;

        log.info("AuthServerInterceptor initialized");
    }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(ServerCall<ReqT, RespT> call, Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {
        if (!enabled || Objects.equals(call.getMethodDescriptor().getServiceName(), HealthGrpc.SERVICE_NAME)) {
            return next.startCall(call, headers);
        }

        try {
            final String authHeader = headers.get(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER));
            if (authHeader == null) {
                throw new Exception("Auth header is null");
            }
            final String[] authTypeToken = authHeader.split(" ");
            if (authTypeToken.length != 2) {
                throw new Exception("Invalid auth header format");
            }
            final AccessTokenPayload tokenPayload = sdk.parseAccessToken(authTypeToken[1], true);
            if (tokenPayload == null) {
                throw new Exception("Auth token validation failed");
            }
            if (Strings.isBlank(tokenPayload.getExtendNamespace())
                    || !Objects.equals(tokenPayload.getExtendNamespace(), namespace)) {
                throw new Exception("Invalid extend namespace");
            }
        } catch (Exception e) {
            // A rejected token is an expected outcome, not a fault in the app.
            Obs.recordClientError(log, e, "call not authorized");
            unAuthorizedCall(call, e);

            // The call is closed: return a listener that ignores the request, so the service
            // method never runs for an unauthorized call.
            return new ServerCall.Listener<>() {};
        }

        return next.startCall(call, headers);
    }

    private <ReqT, RespT> void unAuthorizedCall(ServerCall<ReqT, RespT> call, Exception e) {
        // Empty trailers: the request headers carry the caller's token and must not be sent back.
        String message = String.format("Call not authorized: [%s]", e.getLocalizedMessage());
        call.close(Status.UNAUTHENTICATED.withDescription(message).withCause(e), new Metadata());
    }
}
