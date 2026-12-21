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
package io.gravitee.definition.model.v4.nativeapi.mqtt;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.listener.AbstractListener;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeEntrypoint;
import io.gravitee.definition.model.v4.nativeapi.NativeListener;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MqttListenerTest {

    private static final String MQTT_LISTENER_JSON = """
        {"type":"mqtt","host":"sensors","entrypoints":[{"type":"native-mqtt","configuration":{}}]}
        """;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void should_resolve_the_mqtt_label() {
        assertThat(ListenerType.fromLabel("mqtt")).isEqualTo(ListenerType.MQTT);
        assertThat(ListenerType.MQTT.getLabel()).isEqualTo("mqtt");
    }

    @Test
    void should_read_an_mqtt_listener_as_a_native_listener() throws Exception {
        var listener = objectMapper.readValue(MQTT_LISTENER_JSON, NativeListener.class);

        assertThat(listener).isInstanceOf(MqttListener.class);
        assertThat(listener.getType()).isEqualTo(ListenerType.MQTT);
        assertThat(((MqttListener) listener).getHost()).isEqualTo("sensors");
        assertThat(listener.getEntrypoints()).extracting(NativeEntrypoint::getType).containsExactly("native-mqtt");
    }

    @Test
    void should_read_an_mqtt_listener_as_an_abstract_listener() throws Exception {
        var listener = objectMapper.readValue(MQTT_LISTENER_JSON, AbstractListener.class);

        assertThat(listener).isInstanceOf(MqttListener.class);
    }

    @Test
    void should_keep_an_mqtt_listener_through_json() throws Exception {
        var api = mqttApi();

        var deserialized = objectMapper.readValue(objectMapper.writeValueAsString(api), NativeApi.class);

        assertThat(deserialized.getListeners()).containsExactly(api.getListeners().getFirst());
        assertThat(objectMapper.writeValueAsString(api.getListeners().getFirst())).contains("\"type\":\"mqtt\"");
    }

    @Test
    void should_tell_an_mqtt_api_from_a_kafka_api() {
        var mqtt = mqttApi();
        var kafka = NativeApi.builder()
            .type(ApiType.NATIVE)
            .listeners(List.of(KafkaListener.builder().host("orders").port(9092).build()))
            .build();

        assertThat(mqtt.isMqttNative()).isTrue();
        assertThat(mqtt.isKafkaNative()).isFalse();
        assertThat(kafka.isMqttNative()).isFalse();
        assertThat(kafka.isKafkaNative()).isTrue();
    }

    @Test
    void should_not_tell_an_api_without_listeners_an_mqtt_api() {
        assertThat(NativeApi.builder().type(ApiType.NATIVE).build().isMqttNative()).isFalse();
    }

    private static NativeApi mqttApi() {
        return NativeApi.builder()
            .type(ApiType.NATIVE)
            .listeners(
                List.of(
                    MqttListener.builder()
                        .host("sensors")
                        .entrypoints(List.of(NativeEntrypoint.builder().type("native-mqtt").configuration("{}").build()))
                        .build()
                )
            )
            .build();
    }
}
