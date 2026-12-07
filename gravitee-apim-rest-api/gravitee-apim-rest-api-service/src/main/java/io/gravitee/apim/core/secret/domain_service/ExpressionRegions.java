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
package io.gravitee.apim.core.secret.domain_service;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.regex.Pattern;

/**
 * The parts of a template that the gateway's expression language evaluates, the rest of it being copied as it is. As
 * gravitee-expression-language 5.0.1 reads a template, an expression opens at a {@code {} followed by spaces and then
 * {@code #}, {@code T} or {@code (} (the {@code EXPRESSION_REGEX} of its {@code SpelExpressionParser}), and Spring's
 * {@code TemplateAwareExpressionParser} closes it at the first {@code }} outside brackets and quoted literals.
 * <p>
 * The regions found here hold at least every part the gateway evaluates: every opening counts, even one the gateway's
 * rewrite leaves as text, each opening is delimited on its own, whatever an earlier one reads as quoted, and an expression
 * that does not close, or that the gateway would refuse to parse, runs to the end of the text.
 */
final class ExpressionRegions {

    private static final Pattern OPENING = Pattern.compile("\\{ *[#T(]");

    private final BitSet covered;

    private ExpressionRegions(BitSet covered) {
        this.covered = covered;
    }

    /**
     * An opening read outside quotes while delimiting an earlier one closes within it, so it is skipped. Any other is read
     * inside a quote by every expression still open there, and as quotes open and close the same way for all, two open
     * expressions are never in the same quote state: no character is read more than three times.
     */
    static ExpressionRegions of(String text) {
        var covered = new BitSet(text.length());
        var nested = new BitSet(text.length());
        var openings = OPENING.matcher(text);
        while (openings.find()) {
            var start = openings.start();
            if (nested.get(start)) {
                continue;
            }
            var end = closingBrace(text, openings.end() - 1, nested);
            if (end == text.length()) {
                covered.set(start, text.length());
                break;
            }
            covered.set(start, end + 1);
        }
        return new ExpressionRegions(covered);
    }

    /** For a text the gateway evaluates as one expression, without braces. */
    static ExpressionRegions whole(String text) {
        var covered = new BitSet(text.length());
        covered.set(0, text.length());
        return new ExpressionRegions(covered);
    }

    boolean covers(int index) {
        return covered.get(index);
    }

    /** @return the index of the brace that closes the expression starting at {@code from}, or the text length if none does */
    private static int closingBrace(String text, int from, BitSet nested) {
        var brackets = new ArrayDeque<Character>();
        for (var position = from; position < text.length(); position++) {
            var character = text.charAt(position);
            switch (character) {
                case '{', '[', '(' -> {
                    if (character == '{') {
                        nested.set(position);
                    }
                    brackets.push(character);
                }
                case '}', ']', ')' -> {
                    if (character == '}' && brackets.isEmpty()) {
                        return position;
                    }
                    if (brackets.isEmpty() || brackets.pop() != opening(character)) {
                        return text.length();
                    }
                }
                case '\'', '"' -> {
                    position = text.indexOf(character, position + 1);
                    if (position < 0) {
                        return text.length();
                    }
                }
                default -> {}
            }
        }
        return text.length();
    }

    private static char opening(char closing) {
        return switch (closing) {
            case '}' -> '{';
            case ']' -> '[';
            default -> '(';
        };
    }
}
