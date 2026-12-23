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

import static io.xlate.yamljson.YamlTestHelper.VERSIONS_SOURCE;
import static io.xlate.yamljson.YamlTestHelper.createParser;
import static io.xlate.yamljson.YamlTestHelper.createReader;
import static io.xlate.yamljson.YamlTestHelper.createWriter;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParser.Event;

import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class NonFiniteNumberTest {

    static final String YAML = "[ .inf, +.Inf, -.INF, .NaN, \".inf\", !!str .nan, !!float .inf, text ]";

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testParserIdentifiesNonFiniteNumbers(String version) {
        try (JsonParser parser = createParser(version, new StringReader(YAML))) {
            YamlParser yaml = assertInstanceOf(YamlParser.class, parser);
            assertEquals(Event.START_ARRAY, yaml.next());

            assertNext(yaml, ".inf", true, false, false);
            assertNext(yaml, "+.Inf", true, false, false);
            assertNext(yaml, "-.INF", false, true, false);
            assertNext(yaml, ".NaN", false, false, true);
            assertNext(yaml, ".inf", false, false, false);
            assertNext(yaml, ".nan", false, false, false);
            assertNext(yaml, ".inf", true, false, false);
            assertNext(yaml, "text", false, false, false);

            assertEquals(Event.END_ARRAY, yaml.next());
        }
    }

    static void assertNext(YamlParser parser, String text, boolean positive, boolean negative, boolean nan) {
        assertEquals(Event.VALUE_STRING, parser.next());
        assertEquals(text, parser.getString());
        assertEquals(positive, parser.isPositiveInfinity());
        assertEquals(negative, parser.isNegativeInfinity());
        assertEquals(positive || negative, parser.isInfinite());
        assertEquals(nan, parser.isNaN());

        JsonValue value = parser.getValue();
        assertEquals(positive || negative || nan, value instanceof NonFiniteNumber);
        assertEquals(text, ((JsonString) value).getString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testReaderReturnsNonFiniteNumbers(String version) {
        JsonArray array = createReader(version, new StringReader(YAML)).readArray();

        NonFiniteNumber positive = assertInstanceOf(NonFiniteNumber.class, array.get(0));
        assertEquals(Double.POSITIVE_INFINITY, positive.doubleValue());
        assertTrue(positive.isPositiveInfinity());
        assertTrue(positive.isInfinite());
        assertFalse(positive.isNaN());

        NonFiniteNumber negative = assertInstanceOf(NonFiniteNumber.class, array.get(2));
        assertEquals(Double.NEGATIVE_INFINITY, negative.doubleValue());
        assertTrue(negative.isNegativeInfinity());

        NonFiniteNumber nan = assertInstanceOf(NonFiniteNumber.class, array.get(3));
        assertTrue(nan.isNaN());
        assertFalse(nan.isInfinite());

        assertFalse(array.get(4) instanceof NonFiniteNumber);
        assertFalse(array.get(5) instanceof NonFiniteNumber);
        assertInstanceOf(NonFiniteNumber.class, array.get(6));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testEqualsJsonStringWithSameText(String version) {
        JsonArray array = createReader(version, new StringReader(YAML)).readArray();
        JsonValue positive = array.get(0);
        JsonString quoted = Json.createValue(".inf");

        assertEquals(JsonValue.ValueType.STRING, positive.getValueType());
        assertEquals(quoted, positive);
        assertEquals(positive, quoted);
        assertEquals(quoted.hashCode(), positive.hashCode());
        assertEquals(quoted.toString(), positive.toString());
        assertEquals(".inf", ((JsonString) positive).getChars().toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testYamlWriterWritesNumbers(String version) {
        JsonArray array = createReader(version, new StringReader(YAML)).readArray();
        StringWriter yaml = new StringWriter();

        try (JsonWriter writer = createWriter(version, yaml)) {
            writer.writeArray(array);
        }

        assertEquals(List.of(".inf", "+.Inf", "-.INF", ".NaN", "\".inf\"", "\".nan\"", ".inf", "\"text\""),
                List.of(yaml.toString().replace("- ", "").strip().split("\n")));

        JsonArray reread = createReader(version, new StringReader(yaml.toString())).readArray();
        assertEquals(array, reread);
        assertInstanceOf(NonFiniteNumber.class, reread.get(3));
        assertFalse(reread.get(4) instanceof NonFiniteNumber);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testOtherImplementationWrittenWithCanonicalText(String version) {
        StringWriter yaml = new StringWriter();

        try (JsonWriter writer = createWriter(version, yaml)) {
            writer.writeArray(Json.createArrayBuilder()
                    .add(nonFinite("Infinity", Double.POSITIVE_INFINITY))
                    .add(nonFinite(".inf", Double.NEGATIVE_INFINITY))
                    .add(nonFinite("-.inf", Double.NaN))
                    .add(nonFinite(".nan", Double.NaN))
                    .build());
        }

        assertEquals("- .inf\n- -.inf\n- .nan\n- .nan\n", yaml.toString());
    }

    static NonFiniteNumber nonFinite(String text, double value) {
        return new NonFiniteNumber() {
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
                return text;
            }

            @Override
            public double doubleValue() {
                return value;
            }
        };
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testJsonWriterWritesStrings(String version) {
        JsonArray array = createReader(version, new StringReader("[ .inf, -.inf, .nan ]")).readArray();
        StringWriter json = new StringWriter();

        try (JsonWriter writer = Json.createWriter(json)) {
            writer.writeArray(array);
        }

        assertEquals("[\".inf\",\"-.inf\",\".nan\"]", json.toString());
    }
}
