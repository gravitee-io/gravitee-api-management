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
package io.gravitee.gamma.rest.resources.live_session;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.Mockito.when;

import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.gamma.rest.spring.ResourceContextConfiguration;
import io.gravitee.rest.api.model.EnvironmentEntity;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.ContextConfiguration;

@ContextConfiguration(classes = { ResourceContextConfiguration.class, LiveSessionsTestConfiguration.class })
abstract class AbstractLiveSessionResourceTest extends AbstractResourceTest {

    @Inject
    LiveSessionFixture fixture;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT_ID + "/live-sessions";
    }

    @BeforeEach
    void prepareEnvironment() {
        var environment = new EnvironmentEntity();
        environment.setId(ENVIRONMENT_ID);
        environment.setOrganizationId(ORGANIZATION);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT_ID)).thenReturn(environment);
        fixture.callsOrganizationId = ORGANIZATION;
        givenNow(NOW);
    }

    @AfterEach
    void resetStores() {
        fixture.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    static Map<String, Object> aRequest() {
        return new HashMap<>(Map.of("apiId", API_ID, "name", "Slow checkout", "duration", TEN_MINUTES, "includeBodies", true));
    }

    static Map<String, Object> aRequestWith(String property, Object value) {
        var request = aRequest();
        request.put(property, value);
        return request;
    }

    /** Filters on one criterion only, which may be a null list or hold a null. */
    static Map<String, Object> aRequestFiltering(String criterion, List<?> values) {
        var filters = new HashMap<String, Object>();
        filters.put(criterion, values);
        return aRequestWith("filters", filters);
    }

    static Map<String, Object> aRequestFiltering(Map<String, Object> filters) {
        return aRequestWith("filters", filters);
    }

    static Map<String, Object> aRequestWithout(String property) {
        var request = aRequest();
        request.remove(property);
        return request;
    }

    static void givenNow(Instant now) {
        TimeProvider.overrideClock(Clock.fixed(now, ZoneOffset.UTC));
    }

    Response start(Map<String, Object> request) {
        return start(json(request));
    }

    Response start(Entity<?> body) {
        return rootTarget().request().post(body);
    }

    void shouldHaveStartedNothing() {
        assertSoftly(softly -> {
            softly.assertThat(fixture.sessions.sessions()).as("sessions").isEmpty();
            softly.assertThat(fixture.overlay.published()).as("published").isEmpty();
            softly.assertThat(fixture.audits.storage()).as("audits").isEmpty();
        });
    }
}
