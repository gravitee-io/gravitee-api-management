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
package io.gravitee.gateway.handlers.api.runtimeoverlay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.reactive.handlers.api.v4.Api;
import io.gravitee.gateway.reactive.handlers.api.v4.NativeApi;
import io.gravitee.gateway.reactor.ReactableApi;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DefaultRuntimeOverlayRegistryTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(10));
    private static final Instant DEPLOYED_AT = NOW.minus(Duration.ofHours(1));
    private static final String ENV = "env-1";
    private static final RuntimeOverlayKind<TestPayload> TEST = new RuntimeOverlayKind<>("test", TestPayload.class);
    private static final RuntimeOverlayKind<TestPayload> NATIVE = new RuntimeOverlayKind<>("native", TestPayload.class);

    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };
    private final Map<String, ReactableApi<?>> deployedApis = new ConcurrentHashMap<>();
    private final CountingContributor contributor = new CountingContributor();
    private final DefaultRuntimeOverlayRegistry registry = new DefaultRuntimeOverlayRegistry(
        clock,
        List.of(contributor),
        deployedApis::get,
        Runnable::run
    );

    @Nested
    class Build {

        @Test
        void should_return_nothing_and_ask_no_contributor_without_overlay() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            var contributions = registry.activeFor(api.getId());

            // Then
            assertThat(contributions).isEmpty();
            assertThat(contributor.asked).isZero();
        }

        @Test
        void should_build_the_contribution_when_the_overlay_arrives_for_a_deployed_api() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            deploy("session-1", "api-1");

            // Then
            assertThat(contributor.built).hasSize(1);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_build_the_contribution_when_the_api_is_deployed_after_the_overlay() {
            // Given
            deploy("session-1", "api-1");

            // When
            var api = deployApi("api-1", DEPLOYED_AT);

            // Then
            assertThat(contributor.built).hasSize(1);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_never_build_on_a_request() {
            // Given
            deploy("session-1", "api-1");

            // When
            var contributions = registry.activeFor("api-1");

            // Then
            assertThat(contributions).isEmpty();
            assertThat(contributor.asked).isZero();
        }

        @Test
        void should_serve_the_same_contribution_to_every_request() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            var first = registry.activeFor(api.getId());
            var second = registry.activeFor(api.getId());

            // Then
            assertThat(contributor.asked).isEqualTo(1);
            assertThat(first).containsExactly(contributor.built.getFirst());
            assertThat(second).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_serve_concurrent_requests_the_held_contribution() throws Exception {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");
            var start = new CountDownLatch(1);
            var requests = IntStream.range(0, 16)
                .mapToObj(i ->
                    CompletableFuture.supplyAsync(() -> {
                        await(start);
                        return registry.activeFor(api.getId());
                    })
                )
                .toList();

            // When
            start.countDown();

            // Then
            for (var request : requests) {
                assertThat(request.get(5, TimeUnit.SECONDS)).containsExactly(contributor.built.getFirst());
            }
            assertThat(contributor.asked).isEqualTo(1);
        }

        @Test
        void should_ask_the_contributor_once_when_it_gives_nothing_for_the_api() {
            // Given
            contributor.appliesTo = api -> false;
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            deploy("session-1", "api-1");
            registry.apiDeployed(api);

            // Then
            assertThat(registry.activeFor(api.getId())).isEmpty();
            assertThat(contributor.asked).isEqualTo(1);
        }

        @Test
        void should_return_nothing_for_an_overlay_of_a_kind_without_contributor() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            registry.deploy(ENV, "api-1", NATIVE, new RuntimeOverlay<>("session-1", new TestPayload()), EXPIRES_AT);

            // Then
            assertThat(registry.activeFor(api.getId())).isEmpty();
            assertThat(contributor.asked).isZero();
        }

        @Test
        void should_return_nothing_for_an_expired_overlay() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            now.set(EXPIRES_AT);

            // Then
            assertThat(registry.activeFor(api.getId())).isEmpty();
        }

        @Test
        void should_not_build_an_overlay_already_expired_when_deployed() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            registry.deploy(ENV, "api-1", TEST, new RuntimeOverlay<>("session-1", new TestPayload()), NOW.minusSeconds(1));

            // Then
            assertThat(registry.activeFor(api.getId())).isEmpty();
            assertThat(contributor.asked).isZero();
        }

        @Test
        void should_ask_a_failing_contributor_once_per_deployment() {
            // Given
            contributor.failure = new IllegalStateException("tracer creation failed");
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            deploy("session-1", "api-1");
            registry.apiDeployed(api);

            // Then
            assertThat(registry.activeFor(api.getId())).isEmpty();
            assertThat(contributor.asked).isEqualTo(1);
            assertThat(registry.heldContributionCount()).isZero();
        }

        @Test
        void should_ask_a_failing_contributor_again_for_a_newer_deployment() {
            // Given
            contributor.failure = new IllegalStateException("tracer creation failed");
            deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");
            contributor.failure = null;

            // When
            var api = deployApi("api-1", DEPLOYED_AT.plusSeconds(60));

            // Then
            assertThat(contributor.asked).isEqualTo(2);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_not_ask_a_contributor_of_another_api_type() {
            // Given
            var nativeContributor = new NativeApiContributor();
            var nativeRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(nativeContributor), deployedApis::get, Runnable::run);
            var api = deployApi("api-1", DEPLOYED_AT);

            // When
            nativeRegistry.deploy(ENV, "api-1", NATIVE, new RuntimeOverlay<>("session-1", new TestPayload()), EXPIRES_AT);

            // Then
            assertThat(nativeRegistry.activeFor(api.getId())).isEmpty();
            assertThat(nativeContributor.asked).isZero();
        }
    }

    @Nested
    class Redeploy {

        @Test
        void should_replace_the_contribution_for_a_newer_deployment_and_release_the_old_one() {
            // Given
            deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            var api = deployApi("api-1", DEPLOYED_AT.plusSeconds(60));

            // Then
            assertThat(contributor.built).hasSize(2);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.get(1));
            assertThat(contributor.released).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_keep_the_contribution_for_an_update_of_the_same_deployment() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            registry.apiDeployed(api);

            // Then
            assertThat(contributor.built).hasSize(1);
            assertThat(contributor.released).isEmpty();
        }

        @Test
        void should_keep_the_contribution_for_an_older_deployment() {
            // Given
            deployApi("api-1", DEPLOYED_AT.plusSeconds(60));
            deploy("session-1", "api-1");

            // When
            registry.apiDeployed(api("api-1", DEPLOYED_AT));

            // Then
            assertThat(contributor.built).hasSize(1);
            assertThat(contributor.released).isEmpty();
        }

        @Test
        void should_build_once_for_an_api_without_deployment_date() {
            // Given
            var api = deployApi("api-1", null);
            deploy("session-1", "api-1");

            // When
            registry.apiDeployed(api);

            // Then
            assertThat(contributor.asked).isEqualTo(1);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_rebuild_for_a_dated_deployment_after_an_undated_one() {
            // Given
            deployApi("api-1", null);
            deploy("session-1", "api-1");

            // When
            var api = deployApi("api-1", DEPLOYED_AT);

            // Then
            assertThat(contributor.built).hasSize(2);
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getLast());
            assertThat(contributor.released).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_serve_the_held_contribution_to_a_reactor_of_an_older_deployment() {
            // Given
            deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");
            deployApi("api-1", DEPLOYED_AT.plusSeconds(60));

            // When
            var contributions = registry.activeFor("api-1");

            // Then
            assertThat(contributions).containsExactly(contributor.built.getLast());
        }
    }

    @Nested
    class Release {

        @Test
        void should_release_the_contribution_on_undeploy() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            registry.undeploy(ENV, TEST.name(), "session-1");

            // Then
            assertThat(contributor.released).containsExactlyElementsOf(contributor.built);
            assertThat(registry.heldContributionCount()).isZero();
            assertThat(registry.activeFor(api.getId())).isEmpty();
        }

        @Test
        void should_ignore_the_undeploy_of_an_unknown_overlay() {
            // When
            registry.undeploy(ENV, TEST.name(), "unknown");

            // Then
            assertThat(contributor.released).isEmpty();
        }

        @Test
        void should_release_the_contribution_of_the_previous_api_when_an_update_moves_the_overlay() {
            // Given
            var previousApi = deployApi("api-1", DEPLOYED_AT);
            var api = deployApi("api-2", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            deploy("session-1", "api-2");

            // Then
            assertThat(contributor.released).containsExactly(contributor.built.getFirst());
            assertThat(registry.activeFor(previousApi.getId())).isEmpty();
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getLast());
        }

        @Test
        void should_keep_the_contribution_when_an_update_keeps_the_api() {
            // Given
            var api = deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            deploy("session-1", "api-1");

            // Then
            assertThat(contributor.released).isEmpty();
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_release_the_contributions_of_an_undeployed_api_and_build_them_again_when_it_comes_back() {
            // Given
            deployApi("api-1", DEPLOYED_AT);
            deploy("session-1", "api-1");

            // When
            deployedApis.remove("api-1");
            registry.apiUndeployed("api-1");
            var api = deployApi("api-1", DEPLOYED_AT.plusSeconds(60));

            // Then
            assertThat(contributor.released).containsExactly(contributor.built.getFirst());
            assertThat(registry.activeFor(api.getId())).containsExactly(contributor.built.getLast());
            assertThat(contributor.built).hasSize(2);
        }

        @Test
        void should_release_a_replaced_contribution_off_the_deploying_thread() {
            // Given
            var pending = new ArrayList<Runnable>();
            var deferringRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(contributor), deployedApis::get, pending::add);
            deployedApis.put("api-1", api("api-1", DEPLOYED_AT));
            deferringRegistry.deploy(ENV, "api-1", TEST, new RuntimeOverlay<>("session-1", new TestPayload()), EXPIRES_AT);

            // When
            deferringRegistry.apiDeployed(api("api-1", DEPLOYED_AT.plusSeconds(60)));

            // Then
            assertThat(contributor.released).isEmpty();
            pending.forEach(Runnable::run);
            assertThat(contributor.released).containsExactly(contributor.built.getFirst());
        }

        @Test
        void should_release_an_undeployed_contribution_off_the_subscriber_thread() {
            // Given
            var pending = new ArrayList<Runnable>();
            var deferringRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(contributor), deployedApis::get, pending::add);
            deployedApis.put("api-1", api("api-1", DEPLOYED_AT));
            deferringRegistry.deploy(ENV, "api-1", TEST, new RuntimeOverlay<>("session-1", new TestPayload()), EXPIRES_AT);

            // When
            deferringRegistry.undeploy(ENV, TEST.name(), "session-1");

            // Then
            assertThat(contributor.released).isEmpty();
            assertThat(deferringRegistry.heldContributionCount()).isZero();
            pending.forEach(Runnable::run);
            assertThat(contributor.released).containsExactlyElementsOf(contributor.built);
        }

        @Test
        void should_release_every_contribution_once_after_sessions_are_removed() {
            // Given
            var sessions = IntStream.range(0, 20)
                .mapToObj(i -> "session-" + i)
                .toList();
            for (int i = 0; i < sessions.size(); i++) {
                deployApi("api-" + i, DEPLOYED_AT);
                deploy(sessions.get(i), "api-" + i);
            }
            deployApi("api-0", DEPLOYED_AT.plusSeconds(60));

            // When
            sessions.forEach(session -> registry.undeploy(ENV, TEST.name(), session));

            // Then
            assertThat(contributor.built).hasSize(21);
            assertThat(contributor.released).containsExactlyInAnyOrderElementsOf(contributor.built);
            assertThat(registry.heldContributionCount()).isZero();
        }
    }

    @Nested
    class Close {

        @Test
        void should_release_every_held_contribution_before_returning() {
            // Given
            var closingRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(contributor), deployedApis::get);
            for (int i = 0; i < 3; i++) {
                deployedApis.put("api-" + i, api("api-" + i, DEPLOYED_AT));
                closingRegistry.deploy(ENV, "api-" + i, TEST, new RuntimeOverlay<>("session-" + i, new TestPayload()), EXPIRES_AT);
            }

            // When
            closingRegistry.close();

            // Then
            assertThat(contributor.released).containsExactlyInAnyOrderElementsOf(contributor.built).hasSize(3);
            assertThat(closingRegistry.heldContributionCount()).isZero();
        }

        @Test
        void should_release_in_place_once_closed() {
            // Given
            var closingRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(contributor), deployedApis::get);
            closingRegistry.close();
            deployedApis.put("api-2", api("api-2", DEPLOYED_AT));
            closingRegistry.deploy(ENV, "api-2", TEST, new RuntimeOverlay<>("session-2", new TestPayload()), EXPIRES_AT);

            // When
            closingRegistry.undeploy(ENV, TEST.name(), "session-2");

            // Then
            assertThat(contributor.released).containsExactlyElementsOf(contributor.built);
        }
    }

    @Test
    void should_refuse_two_contributors_of_the_same_kind() {
        // Given
        List<RuntimeOverlayContributor<?, ?>> contributors = List.of(new CountingContributor(), new CountingContributor());

        // When
        var thrown = catchThrowable(() -> new DefaultRuntimeOverlayRegistry(clock, contributors, deployedApis::get, Runnable::run));

        // Then
        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessageContaining("[test]");
    }

    private void deploy(String id, String apiId) {
        registry.deploy(ENV, apiId, TEST, new RuntimeOverlay<>(id, new TestPayload()), EXPIRES_AT);
    }

    private Api deployApi(String id, Instant deployedAt) {
        var api = api(id, deployedAt);
        deployedApis.put(id, api);
        registry.apiDeployed(api);
        return api;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Latch not released in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static Api api(String id, Instant deployedAt) {
        var definition = new io.gravitee.definition.model.v4.Api();
        definition.setId(id);
        var api = new Api(definition);
        api.setDeployedAt(deployedAt == null ? null : Date.from(deployedAt));
        return api;
    }

    record TestPayload() {}

    private static class CountingContributor implements RuntimeOverlayContributor<TestPayload, Api> {

        private final List<RuntimeOverlayContribution> built = Collections.synchronizedList(new ArrayList<>());
        private final List<RuntimeOverlayContribution> released = Collections.synchronizedList(new ArrayList<>());
        private volatile int asked;
        private Predicate<Api> appliesTo = api -> true;
        private RuntimeException failure;

        @Override
        public RuntimeOverlayKind<TestPayload> kind() {
            return TEST;
        }

        @Override
        public Class<Api> apiType() {
            return Api.class;
        }

        @Override
        public Optional<RuntimeOverlayContribution> contribute(RuntimeOverlay<TestPayload> overlay, Api api) {
            asked++;
            if (failure != null) {
                throw failure;
            }
            if (!appliesTo.test(api)) {
                return Optional.empty();
            }
            var contribution = new RuntimeOverlayContribution(null, Map.of("built-for", api.getId() + "@" + api.getDeployedAt()));
            built.add(contribution);
            return Optional.of(contribution);
        }

        @Override
        public void release(RuntimeOverlayContribution contribution) {
            released.add(contribution);
        }
    }

    private static class NativeApiContributor implements RuntimeOverlayContributor<TestPayload, NativeApi> {

        private int asked;

        @Override
        public RuntimeOverlayKind<TestPayload> kind() {
            return NATIVE;
        }

        @Override
        public Class<NativeApi> apiType() {
            return NativeApi.class;
        }

        @Override
        public Optional<RuntimeOverlayContribution> contribute(RuntimeOverlay<TestPayload> overlay, NativeApi api) {
            asked++;
            return Optional.of(new RuntimeOverlayContribution(null, Map.of()));
        }

        @Override
        public void release(RuntimeOverlayContribution contribution) {}
    }
}
