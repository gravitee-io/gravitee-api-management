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
package io.gravitee.repository.elasticsearch.configuration;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RepositoryConfigurationMaxTermsCountTest {

    @ParameterizedTest(name = "{0} reads as {1}")
    @CsvSource(nullValues = "unset", value = { "unset, 65536", "3, 3", "100000, 100000", "0, 65536", "-1, 65536" })
    void should_read_the_terms_limit_and_fall_back_to_elasticsearch_default_when_it_is_not_above_zero(String configured, int expected) {
        try (var context = start(configured)) {
            assertThat(context.getBean(RepositoryConfiguration.class).getMaxTermsCount()).isEqualTo(expected);
        }
    }

    @ParameterizedTest(name = "{0} logs {1} warning(s)")
    @CsvSource(nullValues = "unset", value = { "unset, 0", "3, 0", "0, 1", "-1, 1" })
    void should_warn_at_startup_only_when_the_terms_limit_is_not_above_zero(String configured, int expectedWarnings) {
        var logs = new ListAppender<ILoggingEvent>();
        logs.start();
        var logger = (Logger) LoggerFactory.getLogger(RepositoryConfiguration.class);
        logger.addAppender(logs);
        try (var ignored = start(configured)) {
            List<String> warnings = logs.list
                .stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
            assertThat(warnings)
                .hasSize(expectedWarnings)
                .allSatisfy(warning -> assertThat(warning).contains(RepositoryConfiguration.MAX_TERMS_COUNT_KEY));
        } finally {
            logger.detachAppender(logs);
        }
    }

    private static AnnotationConfigApplicationContext start(String configured) {
        var context = new AnnotationConfigApplicationContext();
        if (configured != null) {
            context
                .getEnvironment()
                .getPropertySources()
                .addFirst(new MapPropertySource("test", Map.of(RepositoryConfiguration.MAX_TERMS_COUNT_KEY, configured)));
        }
        context.register(RepositoryConfiguration.class);
        context.refresh();
        return context;
    }
}
