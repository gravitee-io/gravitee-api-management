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
package io.gravitee.gamma.rest.core.observability.logs.model;

/**
 * How many rows one export of the logs can hold, and how many each of its pages reads.
 *
 * @param maxRows {@code gamma.observability.export.max-rows}
 * @param maxPageSize {@code gamma.observability.export.page-size}
 * @param resultWindow the deepest row the logs store serves ({@code analytics.elasticsearch.index.max_result_window})
 * @author GraviteeSource Team
 */
public record ExportLimits(int maxRows, int maxPageSize, int resultWindow) {
    public ExportLimits {
        requireValidSettings(maxRows, maxPageSize);
        requirePositive(resultWindow, "the result window");
    }

    /** The settings alone, checked when they are read: the result window is known only once the logs store is up. */
    public static void requireValidSettings(int maxRows, int maxPageSize) {
        requirePositive(maxRows, "gamma.observability.export.max-rows");
        requirePositive(maxPageSize, "gamma.observability.export.page-size");
    }

    /** The most rows an export holds: the store serves no row past its result window, whatever the setting. */
    public int cap() {
        return Math.min(maxRows, resultWindow);
    }

    /** The largest page an export reads: never more than the rows it can hold. */
    public int pageSize() {
        return Math.min(maxPageSize, cap());
    }

    public boolean maxRowsExceedsResultWindow() {
        return maxRows > resultWindow;
    }

    public boolean maxPageSizeExceedsCap() {
        return maxPageSize > cap();
    }

    /** Whether the matches fill an export: the panel then offers the cap, not the count. */
    public boolean reachedBy(long matches) {
        return matches >= cap();
    }

    private static void requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be a positive number of rows, was " + value);
        }
    }
}
