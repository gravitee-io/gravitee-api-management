/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.gateway.reactive.handlers.api.v4;

import io.gravitee.common.utils.SizeUtils;
import io.gravitee.gateway.handlers.api.ApiReactorHandlerFactory;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodyBudget;
import io.gravitee.gateway.reactive.core.tracing.LiveSessionBodySender;
import io.gravitee.node.opentelemetry.OpenTelemetryFactory;
import io.gravitee.node.opentelemetry.configuration.OpenTelemetryConfiguration;
import io.opentelemetry.sdk.logs.export.LogRecordExporter;
import lombok.AccessLevel;
import lombok.CustomLog;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.core.env.Environment;

/**
 * Creates the sender of the bodies captured by the live sessions from the configuration of the gateway.
 */
@CustomLog
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LiveSessionBodySenderFactory {

    /**
     * Read here rather than on {@link OpenTelemetryConfiguration}, which gives it a default: a gateway that does not set it
     * would send bodies to an endpoint nobody chose.
     */
    static final String LOGS_ENDPOINT_PROPERTY = "services.opentelemetry.exporter.logsEndpoint";
    static final int DEFAULT_BODY_MAX_SIZE = 1024 * 1024;

    /**
     * @return {@code null} when the gateway has nowhere to send the bodies: the live sessions then capture none
     */
    public static @Nullable LiveSessionBodySender create(
        final Environment environment,
        final OpenTelemetryConfiguration openTelemetryConfiguration,
        final OpenTelemetryFactory openTelemetryFactory
    ) {
        String logsEndpoint = environment.getProperty(LOGS_ENDPOINT_PROPERTY);
        if (!openTelemetryConfiguration.isTracesEnabled() || logsEndpoint == null || logsEndpoint.isBlank()) {
            return null;
        }
        LogRecordExporter exporter;
        try {
            exporter = openTelemetryFactory.createLogRecordExporter();
        } catch (RuntimeException e) {
            // Not the value, which can hold credentials: the gateway must start, the calls do not depend on the live sessions
            log.warn("Invalid {}: the live sessions will not capture the bodies", LOGS_ENDPOINT_PROPERTY);
            return null;
        }
        int maxSize = bodyMaxSize(environment.getProperty(ApiReactorHandlerFactory.REPORTERS_LOGGING_MAX_SIZE_PROPERTY));
        var budget = LiveSessionBodyBudget.fromConfiguration(environment.getProperty(LiveSessionBodyBudget.MAX_MEMORY_PROPERTY), maxSize);
        return new LiveSessionBodySender(exporter, budget, maxSize);
    }

    /**
     * Same rules as the payload logging max size, except that no limit falls back to a default rather than sending a body
     * of any size.
     */
    static int bodyMaxSize(final @Nullable String reportersLoggingMaxSize) {
        try {
            int maxSize = Math.toIntExact(SizeUtils.toBytes(reportersLoggingMaxSize));
            return maxSize < 0 ? DEFAULT_BODY_MAX_SIZE : maxSize;
        } catch (ArithmeticException | NumberFormatException e) {
            return DEFAULT_BODY_MAX_SIZE;
        }
    }
}
