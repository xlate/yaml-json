/*
 * Copyright 2026 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package io.xlate.yamljson;

import jakarta.json.stream.JsonParser;

/**
 * A {@link JsonParser} for YAML. Every parser created by {@link Yaml} implements
 * this interface.
 * <p>
 * JSON has no numbers for infinity or NaN, so YAML values such as {@code .inf},
 * {@code -.inf} and {@code .nan} are read as {@link JsonParser.Event#VALUE_STRING}
 * events, with their YAML text as the string. The methods of this interface tell
 * them apart from strings with the same text, such as the quoted string
 * {@code ".inf"}. A value read with {@link #getValue()} is a
 * {@link NonFiniteNumber}.
 *
 * <pre>
 * if (parser.next() == Event.VALUE_STRING &amp;&amp; ((YamlParser) parser).isNaN()) {
 *     double value = Double.NaN;
 * }
 * </pre>
 *
 * @since 0.4.0
 */
public interface YamlParser extends JsonParser {

    /**
     * Returns true if the current value is positive infinity, such as
     * {@code .inf} or {@code +.Inf}.
     *
     * @return true if the current value is positive infinity
     * @throws IllegalStateException when the parser state is not a value
     */
    boolean isPositiveInfinity();

    /**
     * Returns true if the current value is negative infinity, such as
     * {@code -.inf}.
     *
     * @return true if the current value is negative infinity
     * @throws IllegalStateException when the parser state is not a value
     */
    boolean isNegativeInfinity();

    /**
     * Returns true if the current value is positive or negative infinity.
     *
     * @return true if the current value is infinite
     * @throws IllegalStateException when the parser state is not a value
     */
    boolean isInfinite();

    /**
     * Returns true if the current value is not a number, such as {@code .nan}.
     *
     * @return true if the current value is NaN
     * @throws IllegalStateException when the parser state is not a value
     */
    boolean isNaN();

}
