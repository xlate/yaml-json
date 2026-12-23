/*
 * Copyright 2026 the original author or authors.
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
package io.xlate.yamljson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParser.Event;
import jakarta.json.stream.JsonParsingException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Plain scalars read and written with {@link Yaml.Settings#YAML_VERSION} set to
 * {@link Yaml.Versions#V1_1}.
 */
@EnabledIf("yaml11Available")
class Yaml11SchemaTest {

    static final Map<String, Object> V1_1 = Map.of(Yaml.Settings.YAML_VERSION, Yaml.Versions.V1_1);

    static boolean yaml11Available() {
        return YamlTestHelper.getTestVersions().contains(Yaml.Versions.V1_1);
    }

    static JsonValue read(Map<String, ?> config, String value) {
        return Yaml.createReaderFactory(config).createReader(new StringReader("[" + value + "]")).readArray().get(0);
    }

    static JsonValue read(String value) {
        return read(V1_1, value);
    }

    @ParameterizedTest
    @CsvSource({
        "yes, true", "Yes, true", "YES, true", "on, true", "On, true", "ON, true", "true, true", "TRUE, true",
        "no, false", "No, false", "NO, false", "off, false", "Off, false", "OFF, false", "false, false", "False, false",
    })
    void testBooleans(String value, boolean expected) {
        assertEquals(expected ? JsonValue.TRUE : JsonValue.FALSE, read(value));
    }

    @ParameterizedTest
    @CsvSource({
        "0, 0", "00, 0", "0777, 511", "-0777, -511", "+0_17, 15",
        "0b1010, 10", "-0b1, -1", "0b_1_0, 2",
        "0x1F, 31", "0x_1f, 31", "-0xFF, -255",
        "1_000, 1000", "+12, 12", "-1_234_567, -1234567",
        "190:20:30, 685230", "-1:30, -90",
        "18446744073709551616, 18446744073709551616",
        "0x10000000000000000, 18446744073709551616",
    })
    void testIntegers(String value, BigDecimal expected) {
        try (JsonParser parser = Yaml.createParserFactory(V1_1).createParser(new StringReader("[" + value + "]"))) {
            parser.next();
            assertEquals(Event.VALUE_NUMBER, parser.next());
            assertEquals(expected, parser.getBigDecimal());
            assertTrue(parser.isIntegralNumber());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "1_0.5, 10.5", "190:20:30.15, 685230.15", "-1:30.5, -90.5", "6.8523015e+5, 6.8523015e+5",
        ".5, 0.5", "1., 1", "-1.5E-3, -0.0015", "1e3, 1e3", "-12_0e-1, -12.0", "1.e2, 1e2",
    })
    void testFloats(String value, BigDecimal expected) {
        assertEquals(expected, ((jakarta.json.JsonNumber) read(value)).bigDecimalValue());
    }

    @ParameterizedTest
    @ValueSource(strings = { ".inf", "+.Inf", "-.INF", ".NaN" })
    void testSpecialFloats(String value) {
        try (JsonParser parser = Yaml.createParserFactory(V1_1).createParser(new StringReader("[" + value + "]"))) {
            parser.next();
            assertEquals(Event.VALUE_STRING, parser.next());
            assertTrue(((BaseYamlParser<?, ?>) parser).isInfinite() || ((BaseYamlParser<?, ?>) parser).isNaN());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "y", "Y", "n", "N", "08", "089", "-0_9", "0o17", "0b", "0x", "0b12", "09:30", "1:60", "_1", "1e", "1.2.3", "2001-12-14", "'0777'", "\"yes\"",
    })
    void testStrings(String value) {
        JsonValue result = read(value);
        assertEquals(JsonValue.ValueType.STRING, result.getValueType());
        assertEquals(value.replaceAll("^['\"]|['\"]$", ""), ((jakarta.json.JsonString) result).getString());
    }

    @Test
    void testNullsAndLimits() {
        assertEquals(JsonValue.NULL, read("~"));
        assertEquals(JsonValue.NULL, read("Null"));
        assertThrows(JsonParsingException.class, () -> read("0b" + "1".repeat(BaseYamlParser.MAX_NUMBER_LENGTH)));
        // Long base 60 values are checked part by part, without overflowing the stack
        assertThrows(JsonParsingException.class, () -> read("1" + ":30".repeat(20_000)));
        assertThrows(JsonParsingException.class, () -> read("1" + ":30".repeat(20_000) + ".5"));
    }

    @Test
    void testYaml12RulesWithoutExplicitVersion() {
        // Without YAML_VERSION, plain scalars follow the YAML 1.2 Core Schema whichever provider is found
        Map<String, Object> config = Map.of();
        assertEquals(Json.createValue("yes"), read(config, "yes"));
        assertEquals(Json.createValue(777), read(config, "0777"));
        assertEquals(Json.createValue("1_000"), read(config, "1_000"));
    }

    @Test
    void testMinimizedQuotes() {
        List<String> values = List.of("yes", "NO", "on", "Off", "0777", "1_000", "0b101", "0x1F", "190:20:30", "1:30.5", ".inf",
                "y", "n", "0o17", "text");
        StringWriter writer = new StringWriter();
        Map<String, Object> config = Map.of(Yaml.Settings.YAML_VERSION, Yaml.Versions.V1_1, Yaml.Settings.DUMP_MINIMIZE_QUOTES, true);

        try (JsonGenerator generator = Yaml.createGeneratorFactory(config).createGenerator(writer)) {
            generator.writeStartArray();
            values.forEach(generator::write);
            generator.writeEnd();
        }

        assertEquals(""
                + "- \"yes\"\n- \"NO\"\n- \"on\"\n- \"Off\"\n- \"0777\"\n- \"1_000\"\n- \"0b101\"\n- \"0x1F\"\n"
                + "- \"190:20:30\"\n- \"1:30.5\"\n- \".inf\"\n- y\n- n\n- 0o17\n- text\n", writer.toString());

        JsonArray readBack = Yaml.createReaderFactory(V1_1).createReader(new StringReader(writer.toString())).readArray();
        assertEquals(values, readBack.getValuesAs(jakarta.json.JsonString::getString));
    }
}
