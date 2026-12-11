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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpHeadersValues;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.ResponseTemplate;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.api.Response;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.api.http.HttpHeaders;
import io.gravitee.gateway.api.processor.ProcessorFailure;
import io.gravitee.gateway.core.invoker.V3InvokerAttributes;
import io.gravitee.gateway.core.processor.AbstractProcessor;
import io.gravitee.gateway.handlers.api.processor.error.templates.ResponseTemplateBasedFailureProcessor;
import io.gravitee.reporter.api.http.Metrics;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Yann TAVERNIER (yann.tavernier at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class SimpleFailureProcessorTest {

    public static final String FAILURE_KEY = "failureKey";
    public static final int FAILURE_CODE = 400;
    SimpleFailureProcessor cut;

    @Mock
    private AbstractProcessor<ExecutionContext> processorNext;

    @Mock
    private ExecutionContext executionContext;

    @Mock
    private ProcessorFailure processorFailure;

    @Mock
    private Request request;

    @Mock
    private Response response;

    @Mock
    private HttpHeaders requestHeaders;

    @Mock
    private HttpHeaders responseHeaders;

    private Metrics metrics;

    @BeforeEach
    void setUp() {
        cut = new SimpleFailureProcessor();
        cut.handler(processorNext);
        metrics = Metrics.on(System.currentTimeMillis()).build();
        when(request.metrics()).thenReturn(metrics);
        //        when(request.headers()).thenReturn(requestHeaders);
        lenient().when(request.headers()).thenReturn(requestHeaders);
        when(response.headers()).thenReturn(responseHeaders);
        lenient().when(response.status()).thenReturn(FAILURE_CODE);
        when(executionContext.request()).thenReturn(request);
        when(executionContext.response()).thenReturn(response);
        when(processorFailure.key()).thenReturn(FAILURE_KEY);
        when(processorFailure.statusCode()).thenReturn(FAILURE_CODE);
    }

    @Test
    @DisplayName("Should handle failure without message")
    void shouldHandleFailureWithoutFailureMessage() {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        assertThat(metrics.getMessage()).isNull();
        verify(response).status(FAILURE_CODE);
        verify(response).reason("Bad Request");
        verify(responseHeaders).set(HttpHeaderNames.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);
        verify(processorNext).handle(executionContext);
    }

    @Test
    @DisplayName("Should handle failure with message and without ACCEPT header")
    void shouldHandleFailureWithFailureMessageWithoutAcceptAcceptHeader() {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        final String failureMessage = "Message";
        when(processorFailure.message()).thenReturn(failureMessage);

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        assertThat(metrics.getMessage()).isEqualTo(failureMessage);
        verify(response).status(FAILURE_CODE);
        verify(response).reason("Bad Request");
        verify(responseHeaders).set(HttpHeaderNames.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);
        verify(processorNext).handle(executionContext);
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_LENGTH, Integer.toString(failureMessage.length()));
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_TYPE, MediaType.TEXT_PLAIN);
        verify(response).write(any());
    }

    @ParameterizedTest
    @DisplayName("Should handle failure with message and ACCEPT header, failure content type json")
    @CsvSource(value = { "application/json, application/json", "*/*, application/json" })
    void shouldHandleFailureWithAcceptHeader(String acceptHeader, String expectedContentType) {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        final String failureMessage = "Message";
        when(processorFailure.message()).thenReturn(failureMessage);
        when(processorFailure.contentType()).thenReturn(MediaType.APPLICATION_JSON);
        when(requestHeaders.getAll(HttpHeaderNames.ACCEPT)).thenReturn(List.of(acceptHeader));

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        verify(response).status(FAILURE_CODE);
        verify(response).reason("Bad Request");
        verify(responseHeaders).set(HttpHeaderNames.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);
        verify(processorNext).handle(executionContext);
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_LENGTH, Integer.toString(failureMessage.length()));
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_TYPE, expectedContentType);
        verify(response).write(any());
    }

    @ParameterizedTest
    @DisplayName("Should handle failure with message and ACCEPT header, failure content type json")
    @CsvSource(
        value = { "application/json|application/json", "*/*|application/json", "text/html,application/json;q=0.9|application/json" },
        delimiter = '|'
    )
    void shouldHandleFailureWithAcceptHeaderFailureNoContentType(String acceptHeader, String expectedContentType) {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        final String failureMessage = "Message";
        when(processorFailure.message()).thenReturn(failureMessage);
        when(requestHeaders.getAll(HttpHeaderNames.ACCEPT)).thenReturn(List.of(acceptHeader));

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        verify(response).status(FAILURE_CODE);
        verify(response).reason("Bad Request");
        verify(responseHeaders).set(HttpHeaderNames.CONNECTION, HttpHeadersValues.CONNECTION_CLOSE);
        verify(processorNext).handle(executionContext);
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_LENGTH, "44");
        verify(responseHeaders).set(HttpHeaderNames.CONTENT_TYPE, expectedContentType);
        verify(response).write(any());
    }

    @ParameterizedTest
    @DisplayName("Should answer the failure only while the response head has not been sent")
    @ValueSource(booleans = { true, false })
    @MockitoSettings(strictness = Strictness.LENIENT)
    void shouldOnlyAnswerTheFailureWhileTheResponseHeadHasNotBeenSent(boolean headSent) {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        when(executionContext.getAttribute(V3InvokerAttributes.ATTR_INTERNAL_V3_RESPONSE_HEAD_SENT)).thenReturn(
            (BooleanSupplier) () -> headSent
        );
        when(processorFailure.message()).thenReturn("Client closed request");

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        assertThat(metrics.getMessage()).isEqualTo("Client closed request");
        verify(response, times(headSent ? 0 : 1)).status(FAILURE_CODE);
        verify(response, times(headSent ? 0 : 1)).write(any());
        verify(processorNext).handle(executionContext);
    }

    @ParameterizedTest
    @DisplayName("Should record after the response head only what the matching response template propagates")
    @CsvSource({ "failureKey, true, failureKey", "failureKey, false,", "DEFAULT, true, failureKey", "DEFAULT, false," })
    @MockitoSettings(strictness = Strictness.LENIENT)
    void shouldFollowTheMatchingResponseTemplateAfterTheResponseHead(String templateKey, boolean propagate, String expectedErrorKey) {
        var templated = templatedProcessor(templateKey, propagate);
        givenFailure(true);

        templated.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(expectedErrorKey);
        assertThat(metrics.getMessage()).isNull();
        verify(response, never()).status(anyInt());
        verify(processorNext).handle(executionContext);
    }

    @Test
    @DisplayName("Should record the failure after the response head when no response template matches")
    @MockitoSettings(strictness = Strictness.LENIENT)
    void shouldRecordTheFailureAfterTheResponseHeadWhenNoResponseTemplateMatches() {
        var templated = templatedProcessor("anotherKey", false);
        givenFailure(true);

        templated.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        assertThat(metrics.getMessage()).isEqualTo("Client closed request");
        verify(response, never()).status(anyInt());
        verify(processorNext).handle(executionContext);
    }

    @ParameterizedTest
    @DisplayName("Should fall back to the wildcard response template when the Accept header cannot be parsed")
    @ValueSource(booleans = { true, false })
    @MockitoSettings(strictness = Strictness.LENIENT)
    void shouldFallBackToTheWildcardTemplateOnAnUnparsableAcceptHeader(boolean headSent) {
        var templated = templatedProcessor(FAILURE_KEY, true);
        givenFailure(headSent);
        when(requestHeaders.getAll(HttpHeaderNames.ACCEPT)).thenReturn(List.of("garbage, text/html"));

        templated.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        verify(response, times(headSent ? 0 : 1)).status(FAILURE_CODE);
        verify(processorNext).handle(executionContext);
    }

    private ResponseTemplateBasedFailureProcessor templatedProcessor(String templateKey, boolean propagateErrorKeyToLogs) {
        var template = new ResponseTemplate();
        template.setStatusCode(FAILURE_CODE);
        template.setPropagateErrorKeyToLogs(propagateErrorKeyToLogs);
        var processor = new ResponseTemplateBasedFailureProcessor(Map.of(templateKey, Map.of("*/*", template)));
        processor.handler(processorNext);
        return processor;
    }

    private void givenFailure(boolean headSent) {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        when(executionContext.getAttribute(V3InvokerAttributes.ATTR_INTERNAL_V3_RESPONSE_HEAD_SENT)).thenReturn(
            (BooleanSupplier) () -> headSent
        );
        when(processorFailure.message()).thenReturn("Client closed request");
    }

    @Test
    @DisplayName("Should combine generic failure message with detailed policy message")
    void shouldCombineGenericAndDetailedMessages() {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        final String policyDetailedMessage = "Signed JWT rejected: Invalid signature";
        final String genericFailureMessage = "Unauthorized";
        // Simulate JWT policy setting detailed message before SimpleFailureProcessor runs
        metrics.setMessage(policyDetailedMessage);
        when(processorFailure.message()).thenReturn(genericFailureMessage);

        cut.handle(executionContext);

        assertThat(metrics.getErrorKey()).isEqualTo(FAILURE_KEY);
        // Should combine: "Unauthorized (Signed JWT rejected: Invalid signature)"
        assertThat(metrics.getMessage()).isEqualTo("Unauthorized (Signed JWT rejected: Invalid signature)");
        verify(processorNext).handle(executionContext);
    }

    @Test
    @DisplayName("Should not duplicate message when failure message equals existing message")
    void shouldNotDuplicateWhenMessagesMatch() {
        when(executionContext.getAttribute(ExecutionContext.ATTR_PREFIX + "failure")).thenReturn(processorFailure);
        final String sameMessage = "Unauthorized";
        metrics.setMessage(sameMessage);
        when(processorFailure.message()).thenReturn(sameMessage);

        cut.handle(executionContext);

        assertThat(metrics.getMessage()).isEqualTo("Unauthorized");
        verify(processorNext).handle(executionContext);
    }
}
