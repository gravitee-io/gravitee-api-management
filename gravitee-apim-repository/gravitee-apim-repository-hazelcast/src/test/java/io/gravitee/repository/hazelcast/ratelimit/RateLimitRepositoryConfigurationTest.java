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
package io.gravitee.repository.hazelcast.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.hazelcast.core.HazelcastInstance;
import com.hazelcast.instance.BuildInfoProvider;
import com.hazelcast.instance.EndpointQualifier;
import com.hazelcast.spi.MemberAddressProvider;
import com.hazelcast.version.Version;
import io.gravitee.repository.ratelimit.api.RateLimitRepository;
import io.gravitee.repository.ratelimit.model.RateLimit;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RateLimitRepositoryConfigurationTest {

    private static final String MINIMAL_HZ_XML = """
        <?xml version="1.0" encoding="UTF-8"?>
        <hazelcast xmlns="http://www.hazelcast.com/schema/config"
                   xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                   xsi:schemaLocation="http://www.hazelcast.com/schema/config
                   http://www.hazelcast.com/schema/config/hazelcast-config-5.3.xsd">
            <cluster-name>graviteeio-apim-ratelimit-spring-test</cluster-name>
            <network>
                <port auto-increment="true" port-count="100">5901</port>
                <join>
                    <auto-detection enabled="false"/>
                    <multicast enabled="false"/>
                    <tcp-ip enabled="false"/>
                </join>
            </network>
        </hazelcast>
        """;

    private static final String CLUSTER_NAME = "graviteeio-apim-ratelimit-spring-test";

    private static final String BIND_ANY_PROPERTY = "hazelcast.socket.bind.any";
    private static final String SERVER_BIND_ANY_PROPERTY = "hazelcast.socket.server.bind.any";
    private static final String MEMBER_ADDRESS_PROVIDER_XML =
        "<member-address-provider enabled=\"true\"><class-name>" +
        LoopbackMemberAddressProvider.class.getName() +
        "</class-name></member-address-provider>";

    private final Logger logger = (Logger) LoggerFactory.getLogger(RateLimitRepositoryConfiguration.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void setUp() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
    }

    @Test
    void wires_HazelcastInstance_and_RateLimitRepository_beans(@TempDir Path tmp) throws IOException {
        String instanceName = "test-config-" + System.nanoTime();

        try (AnnotationConfigApplicationContext ctx = startContext(tmp, Map.of("ratelimit.hazelcast.instance-name", instanceName))) {
            HazelcastInstance hz = ctx.getBean(HazelcastInstance.class);
            assertThat(hz.getName()).isEqualTo(instanceName);
            assertThat(hz.getMap(RateLimitRepositoryConfiguration.RATE_LIMIT_MAP).getName()).isEqualTo(
                RateLimitRepositoryConfiguration.RATE_LIMIT_MAP
            );

            @SuppressWarnings("unchecked")
            RateLimitRepository<RateLimit> repo = (RateLimitRepository<RateLimit>) ctx.getBean(RateLimitRepository.class);
            assertThat(repo).isInstanceOf(HazelcastRateLimitRepository.class);
        }
    }

    @Test
    void suffixes_cluster_name_with_hazelcast_major_and_minor_version_by_default(@TempDir Path tmp) throws IOException {
        Version hzVersion = Version.of(BuildInfoProvider.getBuildInfo().getVersion());

        try (AnnotationConfigApplicationContext ctx = startContext(tmp, Map.of())) {
            HazelcastInstance hz = ctx.getBean(HazelcastInstance.class);
            assertThat(hz.getConfig().getClusterName()).isEqualTo(CLUSTER_NAME + "-hz" + hzVersion.getMajor() + hzVersion.getMinor());
        }
    }

    @Test
    void keeps_configured_cluster_name_when_versioning_is_disabled(@TempDir Path tmp) throws IOException {
        try (AnnotationConfigApplicationContext ctx = startContext(tmp, Map.of("ratelimit.hazelcast.cluster-name-versioning", "false"))) {
            HazelcastInstance hz = ctx.getBean(HazelcastInstance.class);
            assertThat(hz.getConfig().getClusterName()).isEqualTo(CLUSTER_NAME);
        }
    }

    @Test
    void should_warn_once_when_member_listens_on_all_interfaces(@TempDir Path tmp) throws IOException {
        String instanceName = "test-config-" + System.nanoTime();

        startContext(tmp, Map.of("ratelimit.hazelcast.instance-name", instanceName)).close();

        assertThat(warnings())
            .singleElement()
            .satisfies(warning ->
                assertThat(warning.getFormattedMessage())
                    .contains("[" + instanceName + "]")
                    .contains("all network interfaces")
                    .contains("Set the Hazelcast property [" + SERVER_BIND_ANY_PROPERTY + "] to false")
            );
    }

    @Test
    void should_warn_once_when_bind_any_is_on_and_interfaces_are_listed(@TempDir Path tmp) throws IOException {
        String xml = MINIMAL_HZ_XML.replace(
            "<network>",
            "<network><interfaces enabled=\"true\"><interface>127.0.0.1</interface></interfaces>"
        );

        startContext(tmp, xml, Map.of()).close();

        assertThat(warnings())
            .singleElement()
            .satisfies(warning -> assertThat(warning.getFormattedMessage()).contains("all network interfaces"));
    }

    @Test
    void should_not_warn_when_a_member_address_provider_gives_the_bind_address(@TempDir Path tmp) throws IOException {
        String xml = MINIMAL_HZ_XML.replace("<network>", "<network>" + MEMBER_ADDRESS_PROVIDER_XML);

        startContext(tmp, xml, Map.of()).close();

        assertThat(warnings()).isEmpty();
    }

    @Test
    void should_not_warn_when_the_advanced_network_member_address_provider_gives_the_bind_address(@TempDir Path tmp) throws IOException {
        String xml = MINIMAL_HZ_XML.replaceAll(
            "(?s)<network>.*</network>",
            Matcher.quoteReplacement(
                """
                <advanced-network enabled="true">
                    <join>
                        <auto-detection enabled="false"/>
                        <multicast enabled="false"/>
                        <tcp-ip enabled="false"/>
                    </join>
                    %s
                    <member-server-socket-endpoint-config>
                        <port auto-increment="true" port-count="100">5901</port>
                    </member-server-socket-endpoint-config>
                </advanced-network>
                """.formatted(MEMBER_ADDRESS_PROVIDER_XML)
            )
        );

        startContext(tmp, xml, Map.of()).close();

        assertThat(warnings()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { SERVER_BIND_ANY_PROPERTY, BIND_ANY_PROPERTY })
    void should_not_warn_when_the_configuration_file_disables_bind_any(String property, @TempDir Path tmp) throws IOException {
        String xml = MINIMAL_HZ_XML.replace(
            "<network>",
            "<properties><property name=\"" + property + "\">false</property></properties><network>"
        );

        startContext(tmp, xml, Map.of()).close();

        assertThat(warnings()).isEmpty();
    }

    @Test
    void should_not_warn_when_bind_any_is_disabled_by_system_property(@TempDir Path tmp) throws IOException {
        String previousBindAny = System.setProperty(BIND_ANY_PROPERTY, "false");
        try {
            startContext(tmp, Map.of()).close();
        } finally {
            if (previousBindAny == null) {
                System.clearProperty(BIND_ANY_PROPERTY);
            } else {
                System.setProperty(BIND_ANY_PROPERTY, previousBindAny);
            }
        }

        assertThat(warnings()).isEmpty();
    }

    public static class LoopbackMemberAddressProvider implements MemberAddressProvider {

        private static final InetSocketAddress LOOPBACK = new InetSocketAddress("127.0.0.1", 0);

        @Override
        public InetSocketAddress getBindAddress() {
            return LOOPBACK;
        }

        @Override
        public InetSocketAddress getBindAddress(EndpointQualifier qualifier) {
            return LOOPBACK;
        }

        @Override
        public InetSocketAddress getPublicAddress() {
            return LOOPBACK;
        }

        @Override
        public InetSocketAddress getPublicAddress(EndpointQualifier qualifier) {
            return LOOPBACK;
        }
    }

    private List<ILoggingEvent> warnings() {
        return logs.list
            .stream()
            .filter(event -> event.getLevel() == Level.WARN)
            .toList();
    }

    private static AnnotationConfigApplicationContext startContext(Path tmp, Map<String, Object> properties) throws IOException {
        return startContext(tmp, MINIMAL_HZ_XML, properties);
    }

    private static AnnotationConfigApplicationContext startContext(Path tmp, String hazelcastXml, Map<String, Object> properties)
        throws IOException {
        Path xml = tmp.resolve("hazelcast-ratelimit.xml");
        Files.writeString(xml, hazelcastXml);

        Map<String, Object> allProperties = new HashMap<>();
        allProperties.put("ratelimit.hazelcast.config-path", xml.toString());
        allProperties.put("ratelimit.hazelcast.instance-name", "test-config-" + System.nanoTime());
        allProperties.putAll(properties);

        AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();
        ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", allProperties));
        ctx.register(RateLimitRepositoryConfiguration.class);
        ctx.refresh();
        return ctx;
    }
}
