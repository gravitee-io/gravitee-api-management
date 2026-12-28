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
package io.gravitee.gateway.handlers.guardrail.policy;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.guardrail.Guardrail;
import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.resource.ai_model.api.ModelInvokeException;
import io.gravitee.resource.ai_model.api.ModelRequestTooLargeException;
import io.vertx.core.json.JsonObject;
import java.util.Locale;

/**
 * What the client gets when a Guardrail fails without deciding: a status and a message telling a request it can change
 * from a Guardrail it can only try again, never the detail of the error. An LLM call gets it in the error format of the
 * OpenAI API whatever the format it was made in, as the refusals of the guardrail policies: the LLM proxy writes its own
 * errors in the format of the caller.
 *
 * @author GraviteeSource Team
 */
final class GuardrailFailures {

    static final String REQUEST_TOO_LARGE_KEY = "GUARDRAIL_REQUEST_TOO_LARGE";
    static final String UNAVAILABLE_KEY = "GUARDRAIL_UNAVAILABLE";
    static final String FAILED_KEY = "GUARDRAIL_FAILED";

    private static final String INVALID_REQUEST_ERROR = "invalid_request_error";
    private static final String SERVER_ERROR = "server_error";

    private GuardrailFailures() {}

    /**
     * @param error what the Guardrail failed with, anything but an interruption.
     * @param phase the phase it failed on: only on the request is a content too large the client's to shorten.
     * @param apiType the type of the calling API, {@code null} when unknown.
     */
    static ExecutionFailure of(Throwable error, Guardrail.Phase phase, ApiType apiType) {
        if (error instanceof ModelRequestTooLargeException && phase == Guardrail.Phase.REQUEST) {
            return failure(
                HttpStatusCode.REQUEST_ENTITY_TOO_LARGE_413,
                REQUEST_TOO_LARGE_KEY,
                INVALID_REQUEST_ERROR,
                "The request is too large to be checked by a guardrail",
                error.getMessage(),
                apiType
            );
        }
        if (error instanceof ModelInvokeException) {
            return failure(
                HttpStatusCode.SERVICE_UNAVAILABLE_503,
                UNAVAILABLE_KEY,
                SERVER_ERROR,
                "A guardrail could not check this call",
                error.getMessage(),
                apiType
            );
        }
        // Its message is not written for the diagnostic, and may quote the exchange: only its name goes there.
        return failure(
            HttpStatusCode.INTERNAL_SERVER_ERROR_500,
            FAILED_KEY,
            SERVER_ERROR,
            "A guardrail failed on this call",
            error.getClass().getSimpleName(),
            apiType
        );
    }

    private static ExecutionFailure failure(int status, String key, String type, String message, String detail, ApiType apiType) {
        ExecutionFailure failure = new ExecutionFailure(status).key(key).cause(new GuardrailFailureException(detail));
        if (apiType != ApiType.LLM_PROXY) {
            return failure.message(message);
        }
        JsonObject error = new JsonObject().put("message", message).put("type", type).put("code", key.toLowerCase(Locale.ROOT));
        return failure.message(new JsonObject().put("error", error).encode()).contentType(MediaType.APPLICATION_JSON);
    }
}
