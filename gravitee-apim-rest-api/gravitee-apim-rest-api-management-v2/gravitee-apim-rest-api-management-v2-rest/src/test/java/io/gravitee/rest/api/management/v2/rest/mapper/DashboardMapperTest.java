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

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.dashboard.model.DashboardWidget;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.Operator;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.StringFilter;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DashboardMapperTest {

    @Test
    void should_read_a_presence_check_back_as_a_string_filter_with_no_value() {
        var stored = DashboardWidget.Filter.builder().name("ENDPOINT").operator("EXISTS").value(null).build();

        var read = DashboardMapper.INSTANCE.mapToRestFilter(stored);

        assertThat(read.getActualInstance()).isInstanceOf(StringFilter.class);
        var filter = (StringFilter) read.getActualInstance();
        assertThat(filter.getName().getValue()).isEqualTo("ENDPOINT");
        assertThat(filter.getOperator()).isEqualTo(Operator.EXISTS);
        assertThat(filter.getValue()).isNull();
    }
}
