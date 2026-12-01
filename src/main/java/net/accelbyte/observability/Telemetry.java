// Copyright (c) 2026 AccelByte Inc. All Rights Reserved.
// This is licensed software from AccelByte Inc, for limitations
// and restrictions contact your company contract manager.

package net.accelbyte.observability;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Tracer;

/**
 * The app's tracer and the single definition site of every span attribute key it uses.
 *
 * <p>There is no SDK setup here: the app runs under the OpenTelemetry javaagent
 * ({@code -javaagent:aws-opentelemetry-agent.jar}), which owns the tracer provider, the exporter,
 * the propagators and the resource, and traces gRPC, HTTP and AGS SDK calls by itself. Building an
 * SDK in the app as well would export every span twice. The app depends on
 * {@code opentelemetry-api} only.
 *
 * <p>Without the agent, {@link #tracer()} returns a tracer that records nothing.
 */
public final class Telemetry {

    private Telemetry() {}

    // One instrumentation scope for the whole app, named after the app, so every manual span can
    // be found under one name.
    private static final String SCOPE =
            System.getenv().getOrDefault("OTEL_SERVICE_NAME", "extend-app-lootbox-roll");

    public static Tracer tracer() {
        return GlobalOpenTelemetry.getTracer(SCOPE);
    }

    // ---- OpenTelemetry semantic conventions ----------------------------------------------

    public static final AttributeKey<String> ERROR_TYPE = AttributeKey.stringKey("error.type");

    public static final AttributeKey<String> DB_SYSTEM_NAME =
            AttributeKey.stringKey("db.system.name");
    public static final AttributeKey<String> DB_OPERATION_NAME =
            AttributeKey.stringKey("db.operation.name");
    public static final AttributeKey<String> DB_COLLECTION_NAME =
            AttributeKey.stringKey("db.collection.name");

    // deployment.environment.name, service.version and the app type are resource attributes,
    // set from the environment by the startup script rather than by the app.

    // ---- ags.*: AGS platform identity -----------------------------------------------------

    public static final AttributeKey<String> AGS_NAMESPACE = AttributeKey.stringKey("ags.namespace");
    public static final AttributeKey<String> AGS_STUDIO_NAMESPACE =
            AttributeKey.stringKey("ags.studio_namespace");
    public static final AttributeKey<String> AGS_PUBLISHER_NAMESPACE =
            AttributeKey.stringKey("ags.publisher_namespace");
    public static final AttributeKey<String> AGS_USER_ID = AttributeKey.stringKey("ags.user.id");
    public static final AttributeKey<String> AGS_SESSION_ID =
            AttributeKey.stringKey("ags.session.id");

    /**
     * The AGS {@code X-Ab-TraceID}. It is not the OpenTelemetry trace ID and is never written as
     * the {@code trace_id} log field.
     */
    public static final AttributeKey<String> AGS_TRACE_ID = AttributeKey.stringKey("ags.trace_id");

    // ---- extend.*: this app's domain --------------------------------------------------------

    public static final AttributeKey<String> EXTEND_OPERATION =
            AttributeKey.stringKey("extend.operation");

    // Add keys for the entities this app owns here, named extend.<entity>.<field>.
}
