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

import jakarta.json.JsonString;

/**
 * A YAML value for infinity or NaN, such as {@code .inf}, {@code -.inf} or
 * {@code .nan}, read by a {@link YamlParser} or {@link jakarta.json.JsonReader}.
 * <p>
 * JSON has no numbers for these values, so they are read as JSON strings, with
 * their YAML text as the string, and they are written as strings by JSON
 * implementations. Use {@code instanceof NonFiniteNumber} to tell them apart
 * from strings with the same text, such as the quoted string {@code ".inf"},
 * to which they are {@link #equals(Object) equal}, as required for a
 * {@link JsonString}. A {@link jakarta.json.stream.JsonGenerator} created by
 * {@link Yaml} writes them as numbers.
 *
 * @since 0.4.0
 */
public interface NonFiniteNumber extends JsonString {

    /**
     * Returns the value as a {@code double}:
     * {@link Double#POSITIVE_INFINITY}, {@link Double#NEGATIVE_INFINITY} or
     * {@link Double#NaN}.
     *
     * @return the value as a double
     */
    double doubleValue();

    /**
     * Returns true if the value is positive infinity.
     *
     * @return true if the value is positive infinity
     */
    default boolean isPositiveInfinity() {
        return doubleValue() == Double.POSITIVE_INFINITY;
    }

    /**
     * Returns true if the value is negative infinity.
     *
     * @return true if the value is negative infinity
     */
    default boolean isNegativeInfinity() {
        return doubleValue() == Double.NEGATIVE_INFINITY;
    }

    /**
     * Returns true if the value is positive or negative infinity.
     *
     * @return true if the value is infinite
     */
    default boolean isInfinite() {
        return Double.isInfinite(doubleValue());
    }

    /**
     * Returns true if the value is not a number.
     *
     * @return true if the value is NaN
     */
    default boolean isNaN() {
        return Double.isNaN(doubleValue());
    }

}
