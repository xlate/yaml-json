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

/**
 * A {@link NonFiniteNumber} read from YAML text such as {@code .inf}.
 */
final class NonFiniteNumberValue implements NonFiniteNumber {

    private final String text;
    private final double value;

    NonFiniteNumberValue(String text, double value) {
        this.text = text;
        this.value = value;
    }

    @Override
    public ValueType getValueType() {
        return ValueType.STRING;
    }

    @Override
    public String getString() {
        return text;
    }

    @Override
    public CharSequence getChars() {
        return getString();
    }

    @Override
    public double doubleValue() {
        return value;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof jakarta.json.JsonString && text.equals(((jakarta.json.JsonString) obj).getString());
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        // The YAML texts of infinity and NaN need no escaping in JSON
        return '"' + text + '"';
    }

}
