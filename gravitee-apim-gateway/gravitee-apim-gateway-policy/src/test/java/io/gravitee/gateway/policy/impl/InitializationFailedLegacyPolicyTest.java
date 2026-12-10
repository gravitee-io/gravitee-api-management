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
package io.gravitee.gateway.policy.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.policy.api.PolicyChain;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * @author GraviteeSource Team
 */
class InitializationFailedLegacyPolicyTest {

    private static final PolicyInitializationException CAUSE = new PolicyInitializationException(
        "broken",
        new IllegalStateException("Mock context failure")
    );

    private final Logger logger = (Logger) LoggerFactory.getLogger(InitializationFailedLegacyPolicy.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void should_log_a_failing_policy_as_error_only_once() {
        Set<String> reportedPolicies = ConcurrentHashMap.newKeySet();

        InitializationFailedLegacyPolicy.forStep("broken", CAUSE, reportedPolicies);
        InitializationFailedLegacyPolicy.forStep("broken", CAUSE, reportedPolicies);

        assertThat(appender.list)
            .filteredOn(event -> event.getLevel() == Level.ERROR)
            .hasSize(1);
    }

    @Test
    void should_fail_the_chain_with_a_generic_500() {
        PolicyChain chain = mock(PolicyChain.class);

        InitializationFailedLegacyPolicy.forStep("broken", CAUSE, ConcurrentHashMap.newKeySet()).execute(
            chain,
            mock(ExecutionContext.class)
        );

        verify(chain).failWith(
            argThat(
                result ->
                    result.statusCode() == 500 &&
                    "POLICY_INITIALIZATION_FAILED".equals(result.key()) &&
                    "Internal Server Error".equals(result.message())
            )
        );
    }
}
