#!/bin/sh

# Tracing configuration for the OpenTelemetry javaagent. Every value can be overridden from the
# environment. Tracing stays off until OTEL_EXPORTER_OTLP_ENDPOINT points at a collector, so the
# app never fails or logs export errors because no collector is running.
export OTEL_SERVICE_NAME="${OTEL_SERVICE_NAME:-extend-app-lootbox-roll}"
export OTEL_PROPAGATORS="${OTEL_PROPAGATORS:-tracecontext,baggage,b3multi}"
export OTEL_TRACES_SAMPLER="${OTEL_TRACES_SAMPLER:-parentbased_always_on}"
export OTEL_EXPORTER_OTLP_PROTOCOL="${OTEL_EXPORTER_OTLP_PROTOCOL:-grpc}"
export OTEL_METRICS_EXPORTER="${OTEL_METRICS_EXPORTER:-none}"
export OTEL_LOGS_EXPORTER="${OTEL_LOGS_EXPORTER:-none}"
# An OTLP endpoint means the collector accepts OTLP, so use it even when the platform still asks for
# zipkin, which drops span links and span kinds.
if [ -n "$OTEL_EXPORTER_OTLP_ENDPOINT" ]; then
    export OTEL_TRACES_EXPORTER=otlp
else
    export OTEL_TRACES_EXPORTER="${OTEL_TRACES_EXPORTER:-none}"
fi

# Resource attributes every span carries: the app type, the namespace the app is deployed to, and
# the version and environment when they are set.
RESOURCE_ATTRIBUTES="extend.app.type=function-override"
[ -n "$AB_NAMESPACE" ] && RESOURCE_ATTRIBUTES="$RESOURCE_ATTRIBUTES,ags.namespace=$AB_NAMESPACE"
[ -n "$APP_VERSION" ] && RESOURCE_ATTRIBUTES="$RESOURCE_ATTRIBUTES,service.version=$APP_VERSION"
[ -n "$DEPLOYMENT_ENVIRONMENT" ] && RESOURCE_ATTRIBUTES="$RESOURCE_ATTRIBUTES,deployment.environment.name=$DEPLOYMENT_ENVIRONMENT"
export OTEL_RESOURCE_ATTRIBUTES="${OTEL_RESOURCE_ATTRIBUTES:+$OTEL_RESOURCE_ATTRIBUTES,}$RESOURCE_ATTRIBUTES"

exec java -javaagent:aws-opentelemetry-agent.jar $JAVA_OPTS -jar app.jar
