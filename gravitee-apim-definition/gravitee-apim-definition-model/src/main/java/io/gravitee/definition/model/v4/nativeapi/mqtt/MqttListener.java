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

import com.fasterxml.jackson.annotation.JsonProperty;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.nativeapi.NativeListener;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import lombok.experimental.SuperBuilder;

/**
 * Listener of a native MQTT API. The gateway's MQTT server routes a client connection to the API by the TLS SNI host,
 * so the host is the only routing key: the port and TLS come from the server configuration.
 *
 * @author GraviteeSource Team
 */
@Getter
@Setter
@ToString(callSuper = true)
@EqualsAndHashCode(callSuper = true)
@Schema(name = "MqttListenerV4")
@SuperBuilder(toBuilder = true)
public class MqttListener extends NativeListener {

    @JsonProperty(required = true)
    @Accessors(chain = true)
    private String host;

    public MqttListener() {
        super(ListenerType.MQTT);
    }

    protected MqttListener(MqttListenerBuilder<?, ?> b) {
        super(ListenerType.MQTT, b);
        this.host = b.host;
    }
}
