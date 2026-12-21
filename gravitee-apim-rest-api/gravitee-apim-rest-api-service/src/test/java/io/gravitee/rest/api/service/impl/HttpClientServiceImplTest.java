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
package io.gravitee.rest.api.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.junit5.VertxExtension;
import io.vertx.junit5.VertxTestContext;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(VertxExtension.class)
@ExtendWith(MockitoExtension.class)
class HttpClientServiceImplTest {

    private static final String REMOTE_BODY = "internal-response-body";

    @Mock
    private Configuration configuration;

    private HttpServer server;
    private int port;

    @BeforeEach
    void setUp(Vertx vertx, VertxTestContext testContext) {
        when(configuration.getProperty(eq("httpClient.timeout"), eq(Integer.class), anyInt())).thenReturn(5000);
        server = vertx.createHttpServer();
        server
            .requestHandler(request -> request.response().setStatusCode(500).end(REMOTE_BODY))
            .listen(0)
            .onComplete(
                testContext.succeeding(httpServer -> {
                    port = httpServer.actualPort();
                    testContext.completeNow();
                })
            );
    }

    @AfterEach
    void tearDown(VertxTestContext testContext) {
        if (server == null) {
            testContext.completeNow();
            return;
        }
        server.close().onComplete(testContext.succeedingThenComplete());
    }

    @Test
    void should_not_include_the_remote_response_body_in_the_error(Vertx vertx) throws Exception {
        HttpClientServiceImpl client = new HttpClientServiceImpl(configuration, vertx);

        assertThatThrownBy(() -> client.request(HttpMethod.GET, "http://127.0.0.1:" + port + "/status", null, null, false))
            .isInstanceOf(TechnicalManagementException.class)
            .hasMessageNotContaining(REMOTE_BODY)
            .satisfies(error -> {
                assertThat(error.getCause()).isNotNull();
                assertThat(error.getCause().getMessage()).doesNotContain(REMOTE_BODY);
            });
    }
}
