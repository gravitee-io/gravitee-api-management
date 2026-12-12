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
package io.gravitee.rest.api.management.v2.rest.mapper;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatExceptionOfType;

import fixtures.ListenerFixtures;
import io.gravitee.apim.core.api.exception.InvalidPathMappingsException;
import io.gravitee.definition.model.PathMapping;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.subscription.SubscriptionListener;
import io.gravitee.definition.model.v4.listener.tcp.TcpListener;
import io.gravitee.definition.model.v4.nativeapi.NativeEntrypoint;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.nativeapi.mqtt.MqttListener;
import io.gravitee.rest.api.management.v2.rest.model.Listener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

public class ListenerMapperTest {

    private final ListenerMapper listenerMapper = Mappers.getMapper(ListenerMapper.class);

    @Test
    void shouldMapToListenerEntityV4() {
        var httpListener = ListenerFixtures.aHttpListener();
        var subscriptionListener = ListenerFixtures.aSubscriptionListener();
        var tcpListener = ListenerFixtures.aTcpListener();

        var listenerEntityV4List = listenerMapper.mapToListenerEntityV4List(
            List.of(new Listener(httpListener), new Listener(subscriptionListener), new Listener(tcpListener))
        );

        assertThat(listenerEntityV4List).isNotNull();
        assertThat(listenerEntityV4List).asList().hasSize(3);

        var httpListenerEntityV4 = listenerEntityV4List.get(0);
        assertThat(httpListenerEntityV4.getType()).isEqualTo(ListenerType.HTTP);
        assertThat(httpListenerEntityV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(httpListenerEntityV4.getServers())
            .asList()
            .hasSameSizeAs(httpListener.getServers())
            .contains(Objects.requireNonNull(httpListener.getServers()).toArray());
        assertThat(httpListenerEntityV4).isInstanceOf(HttpListener.class);

        assertThat(((HttpListener) httpListenerEntityV4).getPaths()).asList().hasSize(1);
        assertThat(((HttpListener) httpListenerEntityV4).getPaths().get(0)).isNotNull();
        assertThat(((HttpListener) httpListenerEntityV4).getPaths().get(0).getHost()).isEqualTo(httpListener.getPaths().get(0).getHost());
        assertThat(((HttpListener) httpListenerEntityV4).getPaths().get(0).getPath()).isEqualTo(httpListener.getPaths().get(0).getPath());
        assertThat(((HttpListener) httpListenerEntityV4).getPaths().get(0).isOverrideAccess()).isEqualTo(
            httpListener.getPaths().get(0).getOverrideAccess()
        );
        assertThat(((HttpListener) httpListenerEntityV4).getPathMappings()).isEqualTo(
            new HashSet<>(Objects.requireNonNull(httpListener.getPathMappings()))
        );
        assertThat(((HttpListener) httpListenerEntityV4).getPathMappingsPattern()).isNotNull();
        assertThat(((HttpListener) httpListenerEntityV4).getPathMappingsPattern().get("/test")).isNotNull().isInstanceOf(Pattern.class);
        assertThat(((HttpListener) httpListenerEntityV4).getCors()).isNotNull(); // Tested in CorsMapperTest

        var subscriptionEntityV4 = listenerEntityV4List.get(1);
        assertThat(subscriptionEntityV4.getType()).isEqualTo(ListenerType.SUBSCRIPTION);
        assertThat(subscriptionEntityV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(subscriptionEntityV4.getServers())
            .asList()
            .hasSameSizeAs(httpListener.getServers())
            .contains(httpListener.getServers().toArray());
        assertThat(subscriptionEntityV4).isInstanceOf(SubscriptionListener.class);

        var tcpListenerEntityV4 = listenerEntityV4List.get(2);
        assertThat(tcpListenerEntityV4.getType()).isEqualTo(ListenerType.TCP);
        assertThat(tcpListenerEntityV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(tcpListenerEntityV4.getServers())
            .asList()
            .hasSameSizeAs(httpListener.getServers())
            .contains(httpListener.getServers().toArray());
        assertThat(tcpListenerEntityV4).isInstanceOf(TcpListener.class);
    }

    @Test
    void shouldMapFromListenerEntityV4() {
        var httpListenerEntityV4 = ListenerFixtures.aModelHttpListener();
        var subscriptionListenerEntityV4 = ListenerFixtures.aModelSubscriptionListener();
        var tcpListenerEntotyV4 = ListenerFixtures.aModelTcpListener();

        var listenerV4List = listenerMapper.mapFromListenerEntityV4List(
            List.of(httpListenerEntityV4, subscriptionListenerEntityV4, tcpListenerEntotyV4)
        );

        assertThat(listenerV4List).isNotNull();
        assertThat(listenerV4List).asList().hasSize(3);

        var httpListenerV4 = listenerV4List.get(0).getHttpListener();
        assertThat(httpListenerV4.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ListenerType.HTTP);
        assertThat(httpListenerV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(httpListenerV4.getServers())
            .asList()
            .hasSameSizeAs(httpListenerEntityV4.getServers())
            .contains(httpListenerEntityV4.getServers().toArray());
        assertThat(httpListenerV4.getPaths()).asList().hasSize(1);
        assertThat(httpListenerV4.getPaths().get(0)).isNotNull();
        assertThat(httpListenerV4.getPaths().get(0).getHost()).isEqualTo(httpListenerEntityV4.getPaths().get(0).getHost());
        assertThat(httpListenerV4.getPaths().get(0).getPath()).isEqualTo(httpListenerEntityV4.getPaths().get(0).getPath());
        assertThat(httpListenerV4.getPaths().get(0).getOverrideAccess()).isEqualTo(
            httpListenerEntityV4.getPaths().get(0).isOverrideAccess()
        );
        assertThat(httpListenerV4.getPathMappings()).isEqualTo(new ArrayList<>(httpListenerEntityV4.getPathMappings()));
        assertThat(httpListenerV4.getCors()).isNotNull(); // Tested in CorsMapperTest

        var subscriptionListenerV4 = listenerV4List.get(1).getSubscriptionListener();
        assertThat(subscriptionListenerV4.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ListenerType.SUBSCRIPTION);
        assertThat(subscriptionListenerV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(subscriptionListenerV4.getServers())
            .asList()
            .hasSameSizeAs(httpListenerEntityV4.getServers())
            .contains(httpListenerEntityV4.getServers().toArray());

        var tcpListenerV4 = listenerV4List.get(2).getTcpListener();
        assertThat(tcpListenerV4.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ListenerType.TCP);
        assertThat(tcpListenerV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(tcpListenerV4.getServers())
            .asList()
            .hasSameSizeAs(httpListenerEntityV4.getServers())
            .contains(httpListenerEntityV4.getServers().toArray());
    }

    @Test
    void shouldMapFromNativeListenerV4List() {
        var modelKafkaListener = ListenerFixtures.aModelKafkaListener();

        var listenerV4List = listenerMapper.mapFromNativeListenerV4List(List.of(modelKafkaListener));

        assertThat(listenerV4List).asList().isNotNull().hasSize(1);

        var kafkaListenerV4 = listenerV4List.get(0).getKafkaListener();
        assertThat(kafkaListenerV4.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ListenerType.KAFKA);
        assertThat(kafkaListenerV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(kafkaListenerV4.getHost()).isEqualTo(modelKafkaListener.getHost());
        assertThat(kafkaListenerV4.getPort()).isEqualTo(modelKafkaListener.getPort());
        assertThat(kafkaListenerV4.getServers())
            .asList()
            .hasSameSizeAs(modelKafkaListener.getServers())
            .contains(modelKafkaListener.getServers().toArray());
    }

    @Test
    void should_map_an_mqtt_listener_from_the_definition() {
        var mqttListener = MqttListener.builder()
            .host("sensors")
            .servers(List.of("server-1"))
            .entrypoints(List.of(NativeEntrypoint.builder().type("native-mqtt").configuration("{}").build()))
            .build();

        var listeners = listenerMapper.mapFromNativeListenerV4List(List.of(mqttListener));

        assertThat(listeners).asList().hasSize(1);
        var mapped = listeners.get(0).getMqttListener();
        assertThat(mapped.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ListenerType.MQTT);
        assertThat(mapped.getHost()).isEqualTo("sensors");
        assertThat(mapped.getServers()).asList().containsExactly("server-1");
        assertThat(mapped.getEntrypoints()).asList().hasSize(1);
    }

    @Test
    void should_map_an_mqtt_listener_to_the_definition() {
        var mqttListener = new io.gravitee.rest.api.management.v2.rest.model.MqttListener().host("sensors");
        mqttListener.setType(io.gravitee.rest.api.management.v2.rest.model.ListenerType.MQTT);
        mqttListener.setServers(List.of("server-1"));

        var listeners = listenerMapper.mapToNativeListenerV4List(List.of(new Listener(mqttListener)));

        assertThat(listeners).asList().hasSize(1);
        assertThat(listeners.get(0)).isInstanceOf(MqttListener.class);
        var mapped = (MqttListener) listeners.get(0);
        assertThat(mapped.getType()).isEqualTo(ListenerType.MQTT);
        assertThat(mapped.getHost()).isEqualTo("sensors");
        assertThat(mapped.getServers()).asList().containsExactly("server-1");
    }

    @Test
    void shouldMapToNativeListenerV4List() {
        var listenerV4 = ListenerFixtures.aKafkaListener();

        var listenerV4List = listenerMapper.mapToNativeListenerV4List(List.of(new Listener(listenerV4)));

        assertThat(listenerV4List).asList().isNotNull().hasSize(1);

        var kafkaListenerV4 = (KafkaListener) listenerV4List.get(0);
        assertThat(kafkaListenerV4.getType()).isEqualTo(ListenerType.KAFKA);
        assertThat(kafkaListenerV4.getEntrypoints()).isNotNull(); // Tested in EntrypointMapperTest
        assertThat(kafkaListenerV4.getHost()).isEqualTo(listenerV4.getHost());
        assertThat(kafkaListenerV4.getPort()).isEqualTo(listenerV4.getPort());
        assertThat(kafkaListenerV4.getServers())
            .asList()
            .hasSameSizeAs(listenerV4.getServers())
            .contains(listenerV4.getServers().toArray());
    }

    @Test
    void should_throw_invalid_path_mappings_exception_on_duplicates() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(List.of("/a", "/a"));

        assertThatExceptionOfType(InvalidPathMappingsException.class)
            .isThrownBy(() -> listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener))))
            .withMessageContaining("duplicate");
    }

    @Test
    void should_throw_invalid_path_mappings_exception_when_mapping_cannot_be_compiled() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(List.of("/a/**"));

        assertThatExceptionOfType(InvalidPathMappingsException.class)
            .isThrownBy(() -> listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener))))
            .withMessageContaining("invalid");
    }

    @Test
    void should_throw_invalid_path_mappings_exception_when_mapping_is_blank() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(List.of("  "));

        assertThatExceptionOfType(InvalidPathMappingsException.class)
            .isThrownBy(() -> listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener))))
            .withMessageContaining("invalid");
    }

    @Test
    void should_throw_invalid_path_mappings_exception_when_mapping_is_null() {
        var httpListener = ListenerFixtures.aHttpListener();
        var pathMappings = new ArrayList<String>();
        pathMappings.add(null);
        httpListener.setPathMappings(pathMappings);

        assertThatExceptionOfType(InvalidPathMappingsException.class)
            .isThrownBy(() -> listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener))))
            .withMessageContaining("invalid");
    }

    @Test
    void should_throw_invalid_path_mappings_exception_when_mapping_is_outside_the_form_rule() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(List.of("/users/@me"));

        assertThatExceptionOfType(InvalidPathMappingsException.class)
            .isThrownBy(() -> listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener))))
            .withMessageContaining("invalid");
    }

    @Test
    void should_build_patterns_with_runtime_semantics() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(List.of("/a/:id"));

        var result = listenerMapper.mapToListenerEntityV4List(List.of(new Listener(httpListener)));
        var entity = (HttpListener) result.get(0);

        var expectedPattern = PathMapping.buildPattern("/a/:id");
        var patternMap = entity.getPathMappingsPattern();
        assertThat(patternMap).isNotNull();
        assertThat(patternMap.get("/a/:id")).isNotNull();
        assertThat(patternMap.get("/a/:id").pattern()).isEqualTo(expectedPattern.pattern());
    }

    @Test
    void should_map_null_path_mappings_to_an_empty_list() {
        var httpListener = ListenerFixtures.aModelHttpListener();
        httpListener.setPathMappings(null);

        assertThat(listenerMapper.map(httpListener).getPathMappings()).isEqualTo(List.of());
    }

    @Test
    void should_keep_null_path_mappings_when_mapping_a_request_listener() {
        var httpListener = ListenerFixtures.aHttpListener();
        httpListener.setPathMappings(null);

        assertThat(listenerMapper.map(httpListener).getPathMappings()).isNull();
    }
}
