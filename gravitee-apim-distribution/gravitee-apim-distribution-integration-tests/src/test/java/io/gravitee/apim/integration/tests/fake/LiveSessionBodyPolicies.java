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
package io.gravitee.apim.integration.tests.fake;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainResponse;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.reactivex.rxjava3.core.Completable;
import java.util.Locale;

/**
 * The ways a policy can handle a body, on the request and on the response. The ones that change it put it in upper case.
 */
public final class LiveSessionBodyPolicies {

    private LiveSessionBodyPolicies() {}

    private static Buffer upperCase(final Buffer buffer) {
        return Buffer.buffer(buffer.toString().toUpperCase(Locale.ROOT));
    }

    public static class HeadersOnly implements HttpPolicy {

        @Override
        public String id() {
            return "headers-only";
        }

        @Override
        public Completable onRequest(final HttpPlainExecutionContext ctx) {
            return Completable.fromRunnable(() -> ctx.request().headers().set("X-Policy", "true"));
        }

        @Override
        public Completable onResponse(final HttpPlainExecutionContext ctx) {
            return Completable.fromRunnable(() -> ctx.response().headers().set("X-Policy", "true"));
        }
    }

    public static class ReadBody implements HttpPolicy {

        @Override
        public String id() {
            return "read-body";
        }

        @Override
        public Completable onRequest(final HttpPlainExecutionContext ctx) {
            return ctx.request().onBody(body -> body);
        }

        @Override
        public Completable onResponse(final HttpPlainExecutionContext ctx) {
            return ctx.response().onBody(body -> body);
        }
    }

    public static class ChangeBody implements HttpPolicy {

        @Override
        public String id() {
            return "change-body";
        }

        @Override
        public Completable onRequest(final HttpPlainExecutionContext ctx) {
            return ctx.request().onBody(body -> body.map(LiveSessionBodyPolicies::upperCase));
        }

        @Override
        public Completable onResponse(final HttpPlainExecutionContext ctx) {
            return ctx.response().onBody(body -> body.map(LiveSessionBodyPolicies::upperCase));
        }
    }

    public static class ChangeOnChunks implements HttpPolicy {

        @Override
        public String id() {
            return "change-on-chunks";
        }

        @Override
        public Completable onRequest(final HttpPlainExecutionContext ctx) {
            return ctx.request().onChunks(chunks -> chunks.map(LiveSessionBodyPolicies::upperCase));
        }

        @Override
        public Completable onResponse(final HttpPlainExecutionContext ctx) {
            return ctx.response().onChunks(chunks -> chunks.map(LiveSessionBodyPolicies::upperCase));
        }
    }

    /**
     * Ends before the first chunk flows.
     */
    public static class ChangeStream implements HttpPolicy {

        @Override
        public String id() {
            return "change-stream";
        }

        @Override
        public Completable onRequest(final HttpPlainExecutionContext ctx) {
            HttpPlainRequest request = ctx.request();
            return Completable.fromRunnable(() -> request.chunks(request.chunks().map(LiveSessionBodyPolicies::upperCase)));
        }

        @Override
        public Completable onResponse(final HttpPlainExecutionContext ctx) {
            HttpPlainResponse response = ctx.response();
            return Completable.fromRunnable(() -> response.chunks(response.chunks().map(LiveSessionBodyPolicies::upperCase)));
        }
    }
}
