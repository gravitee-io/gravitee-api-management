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
package io.gravitee.rest.api.service.impl.alert;

import com.fasterxml.jackson.core.SerializableString;
import com.fasterxml.jackson.core.io.CharacterEscapes;
import com.fasterxml.jackson.core.io.SerializedString;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Writes {@code $ # < [} as JSON unicode escapes. The receiver of the JSON document reads the original characters.
 */
public class TemplateSafeCharacterEscapes extends CharacterEscapes {

    private static final String TEMPLATE_OPENING_CHARACTERS = "$#<[";

    private final int[] asciiEscapes;
    private final Map<Integer, SerializableString> escapeSequences;

    public TemplateSafeCharacterEscapes() {
        asciiEscapes = CharacterEscapes.standardAsciiEscapesForJSON();
        TEMPLATE_OPENING_CHARACTERS.chars().forEach(character -> asciiEscapes[character] = CharacterEscapes.ESCAPE_CUSTOM);
        escapeSequences = TEMPLATE_OPENING_CHARACTERS.chars()
            .boxed()
            .collect(
                Collectors.toUnmodifiableMap(Function.identity(), character -> new SerializedString(String.format("\\u%04x", character)))
            );
    }

    @Override
    public int[] getEscapeCodesForAscii() {
        return asciiEscapes;
    }

    @Override
    public SerializableString getEscapeSequence(int character) {
        return escapeSequences.get(character);
    }
}
