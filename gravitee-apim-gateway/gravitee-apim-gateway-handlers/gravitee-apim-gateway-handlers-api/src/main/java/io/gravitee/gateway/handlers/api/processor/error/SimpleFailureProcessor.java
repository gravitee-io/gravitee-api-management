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
package io.gravitee.gateway.handlers.api.processor.error;

import static io.gravitee.gateway.api.ExecutionContext.ATTR_FAILURE_ATTRIBUTE;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.http.HttpHeadersValues;
import io.gravitee.common.http.MediaType;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Response;
import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.api.processor.ProcessorFailure;
import io.gravitee.gateway.core.invoker.V3InvokerAttributes;
import io.gravitee.gateway.core.processor.AbstractProcessor;
import io.netty.handler.codec.http.HttpResponseStatus;
import java.util.List;
import java.util.function.BooleanSupplier;
import lombok.CustomLog;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class SimpleFailureProcessor extends AbstractProcessor<ExecutionContext> {

    /**
     * Code for an unknown caller / application
     */
    private static final String APPLICATION_NAME_ANONYMOUS = "1";

    private static final ObjectMapper mapper = new ObjectMapper();

    @Override
    public void handle(ExecutionContext context) {
        final ProcessorFailure failure = (ProcessorFailure) context.getAttribute(ATTR_FAILURE_ATTRIBUTE);

        // If no application has been associated to the request (for example in case security chain cannot be processed
        // correctly) set the default application to track it.
        if (context.request().metrics().getApplication() == null) {
            context.request().metrics().setApplication(APPLICATION_NAME_ANONYMOUS);
        }

        if (isResponseHeadSent(context)) {
            log.debug("Failure after the response head was sent: {} - {}", failure.key(), failure.message());
            handleLateFailure(context, failure);
        } else {
            handleFailure(context, failure);
        }
        next.handle(context);
    }

    private static boolean isResponseHeadSent(final ExecutionContext context) {
        return (
            context.getAttribute(V3InvokerAttributes.ATTR_INTERNAL_V3_RESPONSE_HEAD_SENT) instanceof BooleanSupplier headSent &&
            headSent.getAsBoolean()
        );
    }

    /**
     * Records a failure that can no longer be answered, the response head being already sent.
     */
    protected void handleLateFailure(final ExecutionContext context, final ProcessorFailure failure) {
        reportFailure(context, failure);
    }

    private static void reportFailure(final ExecutionContext context, final ProcessorFailure failure) {
        context.request().metrics().setErrorKey(failure.key());
        String existingMessage = context.request().metrics().getMessage();
        if (existingMessage == null) {
            context.request().metrics().setMessage(failure.message());
        } else if (failure.message() != null && !failure.message().equals(existingMessage)) {
            // Combine generic failure message with detailed reason from policy,
            // e.g. "Unauthorized" + "Signed JWT rejected: Invalid signature"
            //    -> "Unauthorized (Signed JWT rejected: Invalid signature)"
            context.request().metrics().setMessage(failure.message() + " (" + existingMessage + ")");
        }
    }

    protected void handleFailure(final ExecutionContext context, final ProcessorFailure failure) {
        final Response response = context.response();

        reportFailure(context, failure);

        response.status(failure.statusCode());
        response.reason(HttpResponseStatus.valueOf(response.status()).reasonPhrase());
        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);

        if (failure.message() != null) {
            final List<MediaType> acceptMediaTypes = MediaType.parseMediaTypes(context.request().headers().getAll(HttpHeaderNames.ACCEPT));
            MediaType.sortByQualityValue(acceptMediaTypes);

            Buffer payload;
            String contentType;

            if (
                acceptMediaTypes != null &&
                (acceptMediaTypes.contains(MediaType.MEDIA_APPLICATION_JSON) || acceptMediaTypes.contains(MediaType.MEDIA_ALL))
            ) {
                // Write error as json when accepted by the client.
                contentType = MediaType.APPLICATION_JSON;

                if (failure.contentType() != null && failure.contentType().equalsIgnoreCase(MediaType.APPLICATION_JSON)) {
                    // Message is already json string.
                    payload = Buffer.buffer(failure.message());
                } else {
                    try {
                        String contentAsJson = mapper.writeValueAsString(new ProcessorFailureAsJson(failure));
                        payload = Buffer.buffer(contentAsJson);
                    } catch (JsonProcessingException jpe) {
                        // There is a problem with json. Just return the content in text/plain.
                        contentType = MediaType.TEXT_PLAIN;
                        payload = Buffer.buffer(failure.message());
                    }
                }
            } else {
                // Fallback to text/plain error.
                contentType = MediaType.TEXT_PLAIN;
                payload = Buffer.buffer(failure.message());
            }

            // Drop any Transfer-Encoding inherited from upstream: the error body replaces the backend
            // body and the Content-Length set below is incompatible with chunked framing (RFC 7230 §3.3.3).
            response.headers().remove(HttpHeaderNames.TRANSFER_ENCODING);
            response.headers().set(HttpHeaderNames.CONTENT_LENGTH, Integer.toString(payload.length()));
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, contentType);
            response.write(payload);
        }
    }
}
