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
package io.gravitee.gamma.rest.core.live_session.use_case;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionPaginationException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ListLiveSessionsUseCaseTest {

    private static final String OTHER_USER_ID = "other-user-id";

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    private Page<LiveSessionWithUsers> list(int page, int perPage) {
        return list(API_ID, page, perPage);
    }

    private Page<LiveSessionWithUsers> list(String apiId, int page, int perPage) {
        return fixture.listLiveSessions.execute(new ListLiveSessionsUseCase.Input(ENVIRONMENT_ID, apiId, page, perPage)).page();
    }

    private static List<String> ids(Page<LiveSessionWithUsers> page) {
        return page
            .getContent()
            .stream()
            .map(listed -> listed.session().id())
            .toList();
    }

    @Nested
    class Sessions {

        @Test
        void should_list_the_running_the_stopped_and_the_expired_session_newest_first() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("expired").createdAt(NOW.minusMillis(3 * TEN_MINUTES)));
            fixture.givenASession(session -> session.id("running").createdAt(NOW));
            fixture.givenASession(session ->
                session.id("stopped").createdAt(NOW.minusMillis(2 * TEN_MINUTES)).stoppedAt(NOW.minusMillis(TEN_MINUTES)).stoppedBy(USER_ID)
            );

            // When
            var page = list(1, 10);

            // Then
            assertThat(ids(page)).containsExactly("running", "stopped", "expired");
            assertThat(page.getContent())
                .extracting(listed -> listed.session().stoppedAt())
                .containsExactly(null, NOW.minusMillis(TEN_MINUTES), null);
        }

        @Test
        void should_leave_the_sessions_of_another_api_out() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session.id("listed"));
            fixture.givenASession(session -> session.id("of-another-api").apiId("another-api"));

            // When
            var page = list(1, 10);

            // Then
            assertThat(ids(page)).containsExactly("listed");
            assertThat(page.getTotalElements()).isOne();
        }

        @Test
        void should_list_nothing_for_an_api_without_session() {
            // Given
            fixture.givenADeployedApi();

            // When
            var page = list(1, 10);

            // Then
            assertThat(page.getContent()).isEmpty();
            assertThat(page.getTotalElements()).isZero();
        }

        @Test
        void should_list_the_sessions_of_an_api_that_cannot_run_one() {
            // Given
            fixture.givenADeployedApi(api -> api.toBuilder().deployedAt(null).build());
            fixture.givenASession(session -> session.id("listed"));

            // When
            var page = list(1, 10);

            // Then
            assertThat(ids(page)).containsExactly("listed");
        }
    }

    @Nested
    class Pages {

        @ParameterizedTest(name = "page {0}")
        @CsvSource({ "1, 10", "2, 2", "3, 0" })
        void should_list_the_page_asked_for_and_count_every_session(int page, int expectedSize) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var listed = list(page, 10);

            // Then
            assertThat(listed.getContent()).hasSize(expectedSize);
            assertThat(listed.getTotalElements()).isEqualTo(12);
        }

        @Test
        void should_list_the_latest_session_only_when_asked_for_one() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            var listed = list(1, 1);

            // Then
            assertThat(ids(listed)).containsExactly("session-12");
        }

        @ParameterizedTest
        @ValueSource(ints = { 1, 100 })
        void should_accept_the_bounds_of_the_page_size(int perPage) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> list(1, perPage));

            // Then
            assertThat(failure).isNull();
        }

        @ParameterizedTest
        @ValueSource(ints = { -1, 0, 101 })
        void should_refuse_a_page_size_out_of_bounds(int perPage) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> list(1, perPage));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionPaginationException.class)
                .hasMessage("'perPage' must be between 1 and 100.");
        }

        @ParameterizedTest
        @ValueSource(ints = { -1, 0 })
        void should_refuse_a_page_below_the_first_one(int page) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> list(page, 10));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionPaginationException.class).hasMessage("'page' must be at least 1.");
        }

        @ParameterizedTest(name = "page {0} of {1}")
        @CsvSource({ "21474837, 100", "2147483647, 1" })
        void should_accept_an_offset_an_int_holds(int page, int perPage) {
            // Given
            fixture.givenADeployedApi();

            // When
            var listed = list(page, perPage);

            // Then
            assertThat(listed.getContent()).isEmpty();
        }

        @ParameterizedTest(name = "page {0} of {1}")
        @CsvSource({ "21474838, 100", "2147483647, 2" })
        void should_refuse_an_offset_an_int_cannot_hold(int page, int perPage) {
            // Given
            fixture.givenADeployedApi();

            // When
            var failure = catchThrowable(() -> list(page, perPage));

            // Then
            assertThat(failure)
                .isInstanceOf(InvalidLiveSessionPaginationException.class)
                .hasMessage("The page is out of range: (page - 1) * perPage must not exceed 2147483647.");
        }
    }

    @Nested
    class Users {

        @Test
        void should_name_the_creator_and_the_stopper_of_a_session() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenAUser(USER_ID, "Jane", "Doe");
            fixture.givenAUser(OTHER_USER_ID, "John", "Smith");
            fixture.givenASession(session -> session.stoppedAt(NOW).stoppedBy(OTHER_USER_ID));

            // When
            var listed = list(1, 10).getContent().getFirst();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(listed.createdBy().displayName()).isEqualTo("Jane Doe");
                softly.assertThat(listed.stoppedBy().displayName()).isEqualTo("John Smith");
            });
        }

        @Test
        void should_keep_only_the_id_of_a_user_without_a_row() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenASession(session -> session);

            // When
            var listed = list(1, 10).getContent().getFirst();

            // Then
            assertSoftly(softly -> {
                softly.assertThat(listed.createdBy().getId()).isEqualTo(USER_ID);
                softly.assertThat(listed.createdBy().displayName()).isNull();
            });
        }

        @Test
        void should_keep_the_name_of_a_deleted_user() {
            // Given
            fixture.givenADeployedApi();
            fixture.givenADeletedUser(USER_ID, "Jane", "Doe");
            fixture.givenASession(session -> session);

            // When
            var listed = list(1, 10).getContent().getFirst();

            // Then
            assertThat(listed.createdBy().displayName()).isEqualTo("Jane Doe");
        }

        @ParameterizedTest(name = "{0} sessions on the page")
        @ValueSource(ints = { 1, 10 })
        void should_read_the_users_of_a_page_once_whatever_its_size(int perPage) {
            // Given
            fixture.givenADeployedApi();
            fixture.givenSessions(12);

            // When
            list(1, perPage);

            // Then
            assertThat(fixture.userReads).singleElement().asList().hasSize(perPage);
        }
    }

    @Nested
    class Refusal {

        @Test
        void should_refuse_an_api_that_does_not_exist() {
            // When
            var failure = catchThrowable(() -> list("unknown", 1, 10));

            // Then
            assertThat(failure).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_refuse_an_api_of_another_environment() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();

            // When
            var failure = catchThrowable(() -> list(1, 10));

            // Then
            assertThat(failure).isInstanceOf(ApiNotFoundException.class);
        }

        @Test
        void should_check_the_pagination_before_the_api() {
            // When
            var failure = catchThrowable(() -> list("unknown", 0, 10));

            // Then
            assertThat(failure).isInstanceOf(InvalidLiveSessionPaginationException.class);
        }

        @Test
        void should_not_read_the_users_for_an_api_of_another_environment() {
            // Given
            fixture.givenADeployedApiOfAnotherEnvironment();
            fixture.givenASession(session -> session);

            // When
            var failure = catchThrowable(() -> list(1, 10));

            // Then
            assertThat(failure).isInstanceOf(ApiNotFoundException.class);
            assertThat(fixture.userReads).isEmpty();
        }
    }
}
