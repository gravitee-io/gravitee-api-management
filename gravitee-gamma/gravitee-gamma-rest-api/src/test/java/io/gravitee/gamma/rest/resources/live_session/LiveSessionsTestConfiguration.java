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

import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.use_case.DeleteLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.FindLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionCallUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.SearchLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StartLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StopLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.UpdateLiveSessionUseCase;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The live session use case, run for real against in-memory stores. */
@Configuration
class LiveSessionsTestConfiguration {

    @Bean
    LiveSessionFixture liveSessionFixture() {
        return new LiveSessionFixture();
    }

    @Bean
    StartLiveSessionUseCase startLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.startLiveSession;
    }

    @Bean
    ListLiveSessionsUseCase listLiveSessionsUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.listLiveSessions;
    }

    @Bean
    SearchLiveSessionsUseCase searchLiveSessionsUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.searchLiveSessions;
    }

    @Bean
    GetLiveSessionUseCase getLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.getLiveSession;
    }

    @Bean
    FindLiveSessionUseCase findLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.findLiveSession;
    }

    @Bean
    StopLiveSessionUseCase stopLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.stopLiveSession;
    }

    @Bean
    UpdateLiveSessionUseCase updateLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.updateLiveSession;
    }

    @Bean
    DeleteLiveSessionUseCase deleteLiveSessionUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.deleteLiveSession;
    }

    @Bean
    ListLiveSessionCallsUseCase listLiveSessionCallsUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.listLiveSessionCalls;
    }

    @Bean
    GetLiveSessionCallUseCase getLiveSessionCallUseCase(LiveSessionFixture liveSessionFixture) {
        return liveSessionFixture.getLiveSessionCall;
    }
}
