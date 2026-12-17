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
package io.gravitee.gateway.reactive.core.tracing;

import io.gravitee.node.api.opentelemetry.redaction.Redactor;
import io.opentelemetry.sdk.resources.Resource;
import java.nio.charset.Charset;
import org.jspecify.annotations.Nullable;

/**
 * What the OpenTelemetry log of a body says besides its content.
 *
 * @param id the id the span events carry instead of the body
 * @param traceId the trace of the span whose event is the first to carry the id
 * @param spanId that span
 * @param charset the charset of the body
 * @param declaredSize the {@code Content-Length}, announced and never measured: only told for a body that is not sent
 */
public record LiveSessionBodyLog(
    Origin origin,
    String id,
    Side side,
    String traceId,
    String spanId,
    Charset charset,
    @Nullable Long declaredSize
) {
    /**
     * Shared by all the bodies of a live session.
     *
     * @param resource the resource of the spans of the session
     * @param redactor the redaction rules of the session
     */
    public record Origin(Resource resource, Redactor redactor, @Nullable String apiId, @Nullable String environmentId) {}

    public enum Side {
        REQUEST("request", LiveSessionBodyCapture.ATTR_HTTP_REQUEST_BODY),
        RESPONSE("response", LiveSessionBodyCapture.ATTR_HTTP_RESPONSE_BODY);

        private final String label;
        private final String redactionName;

        Side(final String label, final String redactionName) {
            this.label = label;
            this.redactionName = redactionName;
        }

        String label() {
            return label;
        }

        /** The name the redaction rules on this body are written for. */
        String redactionName() {
            return redactionName;
        }
    }
}
