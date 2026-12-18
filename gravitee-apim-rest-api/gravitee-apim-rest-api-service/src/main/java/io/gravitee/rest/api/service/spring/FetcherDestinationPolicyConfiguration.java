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

import io.gravitee.fetcher.api.DestinationPolicy;
import io.gravitee.rest.api.service.sanitizer.FetcherDestinationPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Fetcher plugins are autowired by the Management API: this bean lets them check each destination, redirects
 * included, against the import settings and connect to the address that was checked.
 */
@Configuration
public class FetcherDestinationPolicyConfiguration {

    @Bean
    public DestinationPolicy fetcherDestinationPolicy(ImportConfiguration importConfiguration) {
        return FetcherDestinationPolicy.of(importConfiguration);
    }
}
