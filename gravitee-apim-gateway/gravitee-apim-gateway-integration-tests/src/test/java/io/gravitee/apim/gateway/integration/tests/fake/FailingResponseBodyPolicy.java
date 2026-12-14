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
package io.gravitee.apim.gateway.integration.tests.fake;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.api.http.HttpHeaderNames;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Replaces the response body with one that fails while the gateway sends it, as a streaming body source does when it
 * breaks. The body is set lazily, so the failure surfaces only once the gateway writes the response, not during the
 * response phase. Driven by request headers so one API covers every case:
 * <ul>
 *     <li>{@value #FAIL_HEADER}: {@value #BEFORE_HEAD} fails before the first byte, {@value #MID_BODY} after a first
 *     chunk; absent, the backend body passes through unchanged.</li>
 *     <li>{@value #FRAMING_HEADER}: {@value #CONTENT_LENGTH} announces a length the body never reaches; otherwise the
 *     body is chunked.</li>
 * </ul>
 * When the body is made to fail, the policy also registers an action on terminate, counted in {@link #TERMINATED}.
 */
public class FailingResponseBodyPolicy implements HttpPolicy {

    public static final String POLICY_ID = "failing-response-body";
    public static final String FAIL_HEADER = "X-Test-Fail";
    public static final String BEFORE_HEAD = "before-head";
    public static final String MID_BODY = "mid-body";
    public static final String FRAMING_HEADER = "X-Test-Framing";
    public static final String CONTENT_LENGTH = "content-length";
    public static final String PARTIAL_BODY = "partial body";
    public static final AtomicInteger TERMINATED = new AtomicInteger();

    @Override
    public String id() {
        return POLICY_ID;
    }

    @Override
    public Completable onResponse(HttpPlainExecutionContext ctx) {
        return Completable.fromRunnable(() -> {
            final String fail = ctx.request().headers().get(FAIL_HEADER);
            if (fail == null) {
                return;
            }
            ctx.addActionOnTerminate(this, terminateCtx -> Completable.fromRunnable(TERMINATED::incrementAndGet));
            if (CONTENT_LENGTH.equals(ctx.request().headers().get(FRAMING_HEADER))) {
                ctx.response().headers().set(HttpHeaderNames.CONTENT_LENGTH, "1000");
            } else {
                ctx.response().headers().remove(HttpHeaderNames.CONTENT_LENGTH);
            }
            final Flowable<Buffer> failure = Flowable.error(new IllegalStateException("Response body broken by the test policy"));
            final Flowable<Buffer> body = BEFORE_HEAD.equals(fail)
                ? failure
                : Flowable.just(Buffer.buffer(PARTIAL_BODY)).concatWith(failure);
            // The backend body is read first so that the backend exchange completes normally.
            ctx.response().chunks(ctx.response().chunks().ignoreElements().andThen(body));
        });
    }
}
