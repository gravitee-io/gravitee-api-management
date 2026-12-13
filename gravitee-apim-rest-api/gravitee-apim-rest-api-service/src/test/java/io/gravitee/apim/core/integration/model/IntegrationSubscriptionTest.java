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
package io.gravitee.apim.core.integration.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IntegrationSubscriptionTest {

    @Test
    void should_record_the_identity_as_confirmed() {
        var subscription = IntegrationSubscription.oAuth("integration-id", Map.of("key", "value")).withIdentity(
            new IntegrationSubscription.Identity("registration-id", "access-request-id", "organization-id")
        );

        assertThat(subscription.metadataWithIdentity()).containsExactlyInAnyOrderEntriesOf(
            Map.of("key", "value", "registrationId", "registration-id", "accessRequestId", "access-request-id", "identityConfirmed", "true")
        );
    }

    @Test
    void should_drop_identity_keys_the_provider_sends_in_its_metadata() {
        var subscription = IntegrationSubscription.oAuth(
            "integration-id",
            Map.of("key", "value", "registrationId", "forged", "accessRequestId", "forged", "identityConfirmed", "true")
        );

        assertThat(subscription.metadataWithIdentity()).containsExactlyInAnyOrderEntriesOf(Map.of("key", "value"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { " " })
    void should_record_no_identity_without_registration(String registrationId) {
        var subscription = IntegrationSubscription.oAuth("integration-id", Map.of("key", "value")).withIdentity(
            new IntegrationSubscription.Identity(registrationId, "access-request-id", "organization-id")
        );

        assertThat(subscription.metadataWithIdentity()).containsExactlyInAnyOrderEntriesOf(Map.of("key", "value"));
    }

    @Test
    void should_record_the_registration_alone_when_no_access_request_is_returned() {
        var subscription = IntegrationSubscription.oAuth("integration-id", null).withIdentity(
            new IntegrationSubscription.Identity("registration-id", null, null)
        );

        assertThat(subscription.metadataWithIdentity()).containsExactlyInAnyOrderEntriesOf(
            Map.of("registrationId", "registration-id", "identityConfirmed", "true")
        );
    }

    @Test
    void should_keep_null_metadata_without_identity() {
        assertThat(IntegrationSubscription.oAuth("integration-id", null).metadataWithIdentity()).isNull();
    }
}
