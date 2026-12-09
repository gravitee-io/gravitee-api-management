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
package io.gravitee.gamma.rest.core.settings.use_case;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.gamma.rest.core.settings.SettingsFixture;
import io.gravitee.gamma.rest.core.settings.model.Settings;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GetSettingsUseCaseTest {

    private static final String ORGANIZATION_ID = "organization-id";

    private final SettingsFixture fixture = new SettingsFixture();

    private Settings get() {
        return fixture.getSettings.execute(new GetSettingsUseCase.Input(ORGANIZATION_ID)).settings();
    }

    @Test
    void should_read_no_storage_and_sessions_of_an_hour_by_default() {
        // When
        var settings = get();

        // Then
        assertThat(settings).isEqualTo(new Settings(new Settings.Otel(false, false), new Settings.LiveSessions(3_600_000)));
    }

    @ParameterizedTest
    @CsvSource({ "false, false", "true, true", "true, false", "false, true" })
    void should_read_each_storage_the_management_api_is_configured_to_read(boolean traceStorage, boolean logStorage) {
        // Given
        fixture.otelStorage.givenTraceStorage(traceStorage);
        fixture.otelStorage.givenLogStorage(logStorage);

        // When
        var otel = get().otel();

        // Then
        assertThat(otel).isEqualTo(new Settings.Otel(traceStorage, logStorage));
    }

    @Test
    void should_read_the_longest_duration_a_session_starts_with() {
        // Given
        fixture.liveSessionSettings.givenMaxDuration(1_800_000);

        // When
        var liveSessions = get().liveSessions();

        // Then
        assertThat(liveSessions).isEqualTo(new Settings.LiveSessions(1_800_000));
    }
}
