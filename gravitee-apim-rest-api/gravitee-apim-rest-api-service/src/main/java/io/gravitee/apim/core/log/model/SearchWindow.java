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
package io.gravitee.apim.core.log.model;

/**
 * How far a page of connection logs reaches and whether its search counts the matches.
 *
 * @param maxRows the position past which no row is served, or {@code null} for none: the page that would run past it is
 *     cut, a page starting at or past it is refused
 * @param countTotal {@code false} skips counting the matches, and the response's total then reads 0
 */
public record SearchWindow(Integer maxRows, boolean countTotal) {
    /** Every page, counted: the search as the logs screens page it. */
    public static final SearchWindow UNBOUNDED = new SearchWindow(null, true);

    public SearchWindow {
        if (maxRows != null && maxRows <= 0) {
            throw new IllegalArgumentException("A search window needs a positive last row, was " + maxRows);
        }
    }

    /** Pages read one after another up to {@code maxRows}, uncounted: the caller already knows the count. */
    public static SearchWindow export(int maxRows) {
        return new SearchWindow(maxRows, false);
    }
}
