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
package io.gravitee.apim.core.dashboard.model;

import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class DashboardWidget {

    private String id;
    private String title;
    private String description;
    private String type;
    private Layout layout;
    private Request request;

    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class Layout {

        private int cols;
        private int rows;
        private int x;
        private int y;
    }

    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class TimeRange {

        private Instant from;
        private Instant to;
    }

    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class Filter {

        private String name;
        private String operator;
        private Object value;
    }

    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class MetricRequest {

        private String name;
        private List<String> measures;
        private List<Filter> filters;
    }

    @Builder(toBuilder = true)
    @NoArgsConstructor
    @AllArgsConstructor
    @Data
    public static class Request {

        private String type;
        private TimeRange timeRange;
        private List<MetricRequest> metrics;
        private Long interval;
        private List<String> by;
        private Integer limit;
        private List<Filter> filters;
    }
}
