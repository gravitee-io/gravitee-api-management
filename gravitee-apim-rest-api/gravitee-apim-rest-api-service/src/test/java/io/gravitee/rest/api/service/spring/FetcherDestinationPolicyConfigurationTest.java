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
package io.gravitee.rest.api.service.spring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.fetcher.api.DestinationForbiddenException;
import io.gravitee.fetcher.api.DestinationPolicy;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

/**
 * Fetcher plugins receive the policy the way the Management API injects them: autowireBean on an instance it built.
 */
class FetcherDestinationPolicyConfigurationTest {

    @Test
    void should_give_fetchers_a_policy_built_from_the_import_settings() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("imports.allow-from-private", "false"));
            context.register(ImportConfiguration.class, FetcherDestinationPolicyConfiguration.class);
            context.refresh();
            var fetcher = new PluginFetcher();

            context.getAutowireCapableBeanFactory().autowireBean(fetcher);

            assertThat(fetcher.destinationPolicy).isNotNull();
            assertThatThrownBy(() -> fetcher.destinationPolicy.resolve(URI.create("http://127.0.0.1:18083/_node"))).isInstanceOf(
                DestinationForbiddenException.class
            );
        }
    }

    static class PluginFetcher {

        @Autowired(required = false)
        DestinationPolicy destinationPolicy;
    }
}
