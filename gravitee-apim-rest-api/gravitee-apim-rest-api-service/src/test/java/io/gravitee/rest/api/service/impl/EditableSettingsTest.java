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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.parameters.Key.CONSOLE_USERCREATION_AUTOMATICVALIDATION_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED;
import static io.gravitee.rest.api.model.parameters.Key.PORTAL_USERCREATION_ENABLED;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class EditableSettingsTest {

    @Test
    void should_list_no_key_when_the_property_is_not_set() {
        EditableSettings editableSettings = new EditableSettings(new MockEnvironment());

        assertThat(editableSettings.contains(PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isFalse();
    }

    @Test
    void should_read_a_comma_separated_value() {
        EditableSettings editableSettings = new EditableSettings(
            new MockEnvironment().withProperty(
                "settings.editable",
                "console.userCreation.automaticValidation.enabled , portal.userCreation.automaticValidation.enabled"
            )
        );

        assertThat(editableSettings.contains(CONSOLE_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isTrue();
        assertThat(editableSettings.contains(PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isTrue();
        assertThat(editableSettings.contains(PORTAL_USERCREATION_ENABLED)).isFalse();
    }

    @Test
    void should_read_a_yaml_list() {
        EditableSettings editableSettings = new EditableSettings(
            new MockEnvironment()
                .withProperty("settings.editable[0]", "console.userCreation.automaticValidation.enabled")
                .withProperty("settings.editable[1]", "portal.userCreation.automaticValidation.enabled")
        );

        assertThat(editableSettings.contains(CONSOLE_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isTrue();
        assertThat(editableSettings.contains(PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isTrue();
    }

    @Test
    void should_ignore_an_unknown_key() {
        EditableSettings editableSettings = new EditableSettings(
            new MockEnvironment().withProperty("settings.editable", "portal.userCreation.automaticValidation.enable")
        );

        assertThat(editableSettings.contains(PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED)).isFalse();
    }
}
