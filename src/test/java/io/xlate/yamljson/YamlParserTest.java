/*
 * Copyright 2021 the original author or authors.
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

import static io.xlate.yamljson.YamlTestHelper.VERSIONS_SOURCE;
import static io.xlate.yamljson.YamlTestHelper.createParser;
import static io.xlate.yamljson.YamlTestHelper.readFully;
import static io.xlate.yamljson.YamlTestHelper.testEachVersion;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.stream.Collectors;
import java.util.Iterator;
import java.util.List;

import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonLocation;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParser.Event;
import jakarta.json.stream.JsonParsingException;

import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class YamlParserTest {

    Event seekEvent(JsonParser parser, int nextCalls) {
        Event event = null;
        int called = 0;

        for (int i = 0; i < nextCalls && parser.hasNext(); i++) {
            event = parser.next();
            called++;
        }

        assertEquals(nextCalls, called);

        return event;
    }

    @ParameterizedTest
    @CsvSource({
        "Test octal        , ---%nkey: 0o10%n , 3, true, 8",
        "Test hexadecimal  , ---%nkey: 0x10%n , 3, true, 16",
        "Test integer      , ---%nkey: 10%n   , 3, true, 10",
        "Test integer (+)  , ---%nkey: +10%n  , 3, true, 10",
        "Test integer (-)  , ---%nkey: -10%n  , 3, true, -10",
        "Test simple float , ---%nkey: 1.0%n  , 3, false, 1.0",
        "Test leading float, ---%nkey: .101%n  , 3, false, 0.101",
        "Test (E)xp float  , ---%nkey: -1E-5%n, 3, false, -0.00001",
        "Test (e)xp float  , ---%nkey: -1e-5%n, 3, false, -0.00001",
        "Test trailing dot , ---%nkey: 1.%n   , 3, true, 1",
        "Test signed dot   , ---%nkey: +.5%n  , 3, false, 0.5",
        "Test frac exp     , ---%nkey: 1.5e3%n, 3, false, 1.5e3",
        "Test 2^64 integer , ---%nkey: 18446744073709551616%n, 3, true, 18446744073709551616",
        "Test 2^64 negative, ---%nkey: -18446744073709551616%n, 3, true, -18446744073709551616",
        "Test 2^64 hex     , ---%nkey: 0x10000000000000000%n, 3, true, 18446744073709551616",
        "Test 2^64 octal   , ---%nkey: 0o2000000000000000000000%n, 3, true, 18446744073709551616",
    })
    void testFiniteNumbers(String label, String yaml, int nextCalls, boolean integral, BigDecimal expected) {
        testEachVersion(version -> {
            if (yaml.contains("0o") && YamlTestHelper.readsYaml11Types(version)) {
                return; // The YAML 1.2 octal syntax is a string in YAML 1.1, see Yaml11SchemaTest
            }
            try (JsonParser parser = createParser(version, new StringReader(String.format(yaml)))) {
                Event event = seekEvent(parser, nextCalls);
                assertEquals(Event.VALUE_NUMBER, event);

                // It's a number
                assertFalse(((BaseYamlParser<?, ?>) parser).isNaN());
                // It's not infinite
                assertFalse(((BaseYamlParser<?, ?>) parser).isInfinite());

                assertEquals(integral, parser.isIntegralNumber());

                BigDecimal actual = parser.getBigDecimal();

                assertEquals(expected, actual);
                assertEquals(expected.longValue(), parser.getLong());
                assertEquals(expected.intValue(), parser.getInt());
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
        "+", ".", "+.", "-.", "1e", "1e+", "1.5e", ".e3", "1.2.3", "1e2e3", "1e2.5", "+-1", "1+", "0x", "0o8", "1_000",
    })
    void testNumberLikeStrings(String value) {
        testEachVersion(version -> {
            if (Yaml11Scalars.isNumeric(value) && YamlTestHelper.readsYaml11Types(version)) {
                return; // A number in YAML 1.1, see Yaml11SchemaTest
            }
            try (JsonParser parser = createParser(version, new StringReader("[" + value + "]"))) {
                assertEquals(Event.START_ARRAY, parser.next());
                assertEquals(Event.VALUE_STRING, parser.next());
                assertEquals(value, parser.getString());
                assertEquals(Event.END_ARRAY, parser.next());
            }
        });
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testNumbersIndependentOfDefaultLocale(String version) {
        Locale defaultLocale = Locale.getDefault();

        try {
            Locale.setDefault(Locale.GERMANY);

            try (JsonParser parser = createParser(version, new StringReader("[1.5, 1,000.5, 2e3]"))) {
                assertEquals(Event.START_ARRAY, parser.next());
                assertEquals(Event.VALUE_NUMBER, parser.next());
                assertEquals(new BigDecimal("1.5"), parser.getBigDecimal());
                // A flow sequence splits on the comma
                assertEquals(Event.VALUE_NUMBER, parser.next());
                assertEquals(BigDecimal.ONE, parser.getBigDecimal());
                assertEquals(Event.VALUE_NUMBER, parser.next());
                assertEquals(new BigDecimal("000.5"), parser.getBigDecimal());
                assertEquals(Event.VALUE_NUMBER, parser.next());
                assertEquals(new BigDecimal("2e3"), parser.getBigDecimal());
                assertEquals(Event.END_ARRAY, parser.next());
            }
        } finally {
            Locale.setDefault(defaultLocale);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "Test infinity    , ---%nkey: .inf%n , 3, .inf",
        "Test infinity (+), ---%nkey: +.Inf%n, 3, +.Inf",
        "Test infinity (-), ---%nkey: -.INF%n, 3, -.INF",
    })
    void testInfiniteValues(String label, String yaml, int nextCalls, String expected) {
        testEachVersion(version -> {
            try (JsonParser parser = createParser(version, new StringReader(String.format(yaml)))) {
                Event event = seekEvent(parser, nextCalls);
                assertEquals(Event.VALUE_STRING, event);
                assertTrue(((BaseYamlParser<?, ?>) parser).isInfinite());
                String actual = parser.getString();
                assertEquals(expected, actual);
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
        "Test NaN, ---%nkey: .NaN%n, 3, .NaN"
    })
    void testNaNValues(String label, String yaml, int nextCalls, String expected) {
        testEachVersion(version -> {
            try (JsonParser parser = createParser(version, new StringReader(String.format(yaml)))) {
                Event event = seekEvent(parser, nextCalls);
                assertEquals(Event.VALUE_STRING, event);
                assertFalse(((BaseYamlParser<?, ?>) parser).isInfinite());
                assertTrue(((BaseYamlParser<?, ?>) parser).isNaN());
                String actual = parser.getString();
                assertEquals(expected, actual);
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
        "Test True, ---%nkey: True%n , 3, VALUE_TRUE",
        "Test False, ---%nkey: FALSE%n , 3, VALUE_FALSE",
        "Test Null, ---%nkey: null%n , 3, VALUE_NULL",
        "Test Null when empty, ---%nkey: %n , 3, VALUE_NULL"
    })
    void testEventConstantValues(String label, String yaml, int nextCalls, Event expected) {
        testEachVersion(version -> {
            try (JsonParser parser = createParser(version, new StringReader(String.format(yaml)))) {
                Event event = seekEvent(parser, nextCalls);
                assertEquals(expected, event);
                assertThrows(IllegalStateException.class, parser::getString);
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
        "Test looks like positive number, ---%nkey: +Not a Number%n , 3, +Not a Number",
        "Test looks like negative number, ---%nkey: -000 Not quite a number%n , 3, -000 Not quite a number",
        "Test looks like floating point , ---%nkey: .000 Not a number either!%n , 3, .000 Not a number either!",
        "Test too many exponentials     , ---%nkey: .00e5e6%n , 3, .00e5e6",
        "Test too many signs            , ---%nkey: -.00e-5+6%n , 3, -.00e-5+6",
        "Test too many decimal points   , ---%nkey: -.00.6%n , 3, -.00.6",
        "Test decimal point in exponent , ---%nkey: 1e1.6%n , 3, 1e1.6",
        "Test looks like octal or hex   , ---%nkey: 0Nether hex nor octal%n, 3, 0Nether hex nor octal",
        "Test too short for hexadecimal , ---%nkey: 0x%n, 3, 0x",
        "Test bad hexadecimal characters, ---%nkey: 0x0Z, 3, 0x0Z",
        "Test too short for octal       , ---%nkey: 0o%n, 3, 0o",
        "Test bad octal characters      , ---%nkey: 0o0Z, 3, 0o0Z",
        "Test regular alphabetic string , ---%nkey: A quick brown fox...%n, 3, A quick brown fox...",
        "Test looks like start of null  , ---%nkey: not null%n, 3, not null",
        "Test quoted string             , ---%nkey: 'Value'%n, 3, Value",
        "Test multi-line string         , ---%nkey: >-%n  Value%n  without%n  newlines%n, 3, Value without newlines",
    })
    void testStringValues(String label, String yaml, int nextCalls, String expected) {
        testEachVersion(version -> {
            try (JsonParser parser = createParser(version, new StringReader(String.format(yaml)))) {
                Event event = seekEvent(parser, nextCalls);
                assertEquals(Event.VALUE_STRING, event);
                assertEquals(expected, parser.getString());
                assertThrows(IllegalStateException.class, parser::getBigDecimal);
            }
        });
    }

    @ParameterizedTest
    @CsvSource({
        "Test location at object start, ---%nkey: value%n, 1, 4, 2, 1",
        "Test location at first key   , ---%nkey: value%n, 2, 4, 2, 1",
        "Test location before stream  , ---%nkey: value%n, 0, -1, -1, -1",
    })
    void testLocationValues(String label, String yaml, int nextCalls, long offset, long line, long column) {
        testEachVersion(version -> {
            InputStream source = new ByteArrayInputStream(String.format(yaml).getBytes());

            try (JsonParser parser = createParser(version, source)) {
                for (int i = 0; i < nextCalls; i++) {
                    parser.next();
                }
                JsonLocation location = parser.getLocation();
                assertEquals(offset, location.getStreamOffset());
                assertEquals(line, location.getLineNumber());
                assertEquals(column, location.getColumnNumber());
            }
        });
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testInvalidInputThrowsJsonParsingException(String version) {
        InputStream source = new ByteArrayInputStream(String.format("---%nkey\u0000%n").getBytes());

        try (JsonParser parser = createParser(version, source)) {
            JsonParsingException thrown = assertThrows(JsonParsingException.class, parser::next);
            Throwable cause = thrown.getCause();
            assertNotNull(cause);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testInfinityCheckOnKeyThrowsException(String version) {
        InputStream source = new ByteArrayInputStream(String.format("---%nkey: value%n").getBytes());

        try (BaseYamlParser<?, ?> parser = (BaseYamlParser<?, ?>) createParser(version, source)) {
            parser.next();
            parser.next();
            assertThrows(IllegalStateException.class, parser::isInfinite);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testIOExceptionThrowsJsonException(String version) throws IOException {
        Reader proxy = Mockito.mock(Reader.class);

        Mockito.doThrow(IOException.class).when(proxy).read(Mockito.any(char[].class), Mockito.anyInt(), Mockito.anyInt());
        // Needed for snakeyaml 2.3+
        Mockito.doCallRealMethod().when(proxy).read(Mockito.any(char[].class));
        Mockito.doThrow(IOException.class).when(proxy).close();
        IOException closeException = null;

        try (JsonParser parser = createParser(version, proxy)) {
            JsonException thrown = assertThrows(JsonException.class, parser::next);
            Throwable cause = thrown.getCause();
            assertNotNull(cause);
        } catch (JsonException e) {
            closeException = (IOException) e.getCause();
        }

        assertNotNull(closeException);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    // Test that the "billion laughs" (with only a million) scenario can be parsed without crashing when the limit is disabled
    void testMillionLaughs(String version) throws IOException {
        int laughCount = 0;

        Map<String, Object> properties = Map.of(
            Yaml.Settings.YAML_VERSION, version,
            Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, Long.MAX_VALUE);

        try (InputStream source = getClass().getResourceAsStream("/million-laughs.yaml");
                JsonParser parser = createParser(source, properties)) {
            while (parser.hasNext()) {
                switch (parser.next()) {
                case VALUE_STRING:
                    assertEquals("lol", parser.getString());
                    laughCount++;
                    break;
                default:
                    // Ignore others
                    break;
                }
            }
        }

        assertEquals(1_111_111, laughCount);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    // Test that the "billion laughs" (with only a million) scenario is properly limited
    void testMillionLaughsLimited(String version) throws IOException {
        Map<String, Object> properties = Map.of(
            Yaml.Settings.YAML_VERSION, version,
            Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 10_000L);
        JsonException thrown;

        try (InputStream source = getClass().getResourceAsStream("/million-laughs.yaml");
                JsonParser parser =  createParser(source, properties)) {
            thrown = assertThrows(JsonException.class, () -> readFully(parser));
        }

        assertTrue(thrown.getMessage().startsWith("Alias 'lol"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("expansion exceeds the maximum of 10000 events"), thrown.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetObject(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            assertEquals(Event.START_OBJECT, parser.next());
            JsonObject value = parser.getObject();
            assertEquals(Json.createObjectBuilder()
                .add("key1", "value1")
                .add("key2", Json.createArrayBuilder()
                    .add(Json.createArrayBuilder()
                        .add(Json.createArrayBuilder()
                            .add("ary1_1_1")
                            .add("ary1_1_2")
                            .add("ary1_1_3")
                        )
                        .add("ary1_2")
                        .add(Json.createObjectBuilder()
                            .add("ary1_3", Json.createObjectBuilder()
                                .add("ary1_3_k1", "ary1_3_v1")))
                    )
                )
                .build(),
                value);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetObjectWithInvalidContext(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            assertThrows(IllegalStateException.class, parser::getObject);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSkipObjectEntirely(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            assertEquals(Event.START_OBJECT, parser.next());
            parser.skipObject();
            assertEquals(Event.END_OBJECT, parser.currentEvent());
            assertFalse(parser.hasNext());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSkipObjectFromFirstValue(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            assertEquals(Event.START_OBJECT, parser.next());
            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Event.VALUE_STRING, parser.next());

            parser.skipObject();
            assertEquals(Event.END_OBJECT, parser.currentEvent());
            assertFalse(parser.hasNext());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSkipObjectWithoutObjectContext(String version) throws IOException {
        try (InputStream source = new ByteArrayInputStream(String.format("---%n- entry1%n- entry2%n- entry3%n").getBytes());
             JsonParser parser = createParser(version, source)) {
            assertEquals(Event.START_ARRAY, parser.next());
            parser.skipObject();
            assertEquals(Event.START_ARRAY, parser.currentEvent());
            assertEquals(Event.VALUE_STRING, parser.next());
            assertEquals("entry1", parser.getString());
            parser.skipObject();
            assertEquals(Event.VALUE_STRING, parser.next());
            assertEquals("entry2", parser.getString());
            parser.skipObject();
            assertEquals(Event.VALUE_STRING, parser.next());
            assertEquals("entry3", parser.getString());
            parser.skipObject();
            assertEquals(Event.END_ARRAY, parser.next());
            parser.skipObject();
            assertEquals(Event.END_ARRAY, parser.currentEvent());
            assertFalse(parser.hasNext());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSkipObjectFromNestedMap(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            boolean conditionMet = false;
            while (parser.hasNext()) {
                if (parser.next() == Event.KEY_NAME && "ary1_3_k1".equals(parser.getString())) {
                    conditionMet = true;
                    parser.skipObject();
                    assertEquals(Event.END_OBJECT, parser.currentEvent());
                    assertEquals(Event.END_OBJECT, parser.next());
                    assertEquals(Event.END_ARRAY, parser.next());
                    assertEquals(Event.END_ARRAY, parser.next());
                    assertEquals(Event.END_OBJECT, parser.next());
                    assertFalse(parser.hasNext());
                    break;
                }
            }
            assertTrue(conditionMet);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetArray(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {

            assertEquals(Event.START_OBJECT, parser.next());

            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Event.VALUE_STRING, parser.next());

            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Event.START_ARRAY, parser.next());

            JsonArray value = parser.getArray();
            assertEquals(Json.createArrayBuilder()
                .add(Json.createArrayBuilder()
                    .add(Json.createArrayBuilder()
                        .add("ary1_1_1")
                        .add("ary1_1_2")
                        .add("ary1_1_3")
                    )
                    .add("ary1_2")
                    .add(Json.createObjectBuilder()
                        .add("ary1_3", Json.createObjectBuilder()
                            .add("ary1_3_k1", "ary1_3_v1")))
                )
                .build(),
                value);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetArrayWithInvalidContext(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            assertThrows(IllegalStateException.class, parser::getArray);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetValueKeyName(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {

            assertEquals(Event.START_OBJECT, parser.next());

            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Json.createValue("key1"), parser.getValue());
            assertEquals(Event.VALUE_STRING, parser.next());

            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Json.createValue("key2"), parser.getValue());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSkipArrayFromNestedSequence(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/test1.yaml");
             JsonParser parser = createParser(version, source)) {
            boolean conditionMet = false;
            while (parser.hasNext()) {
                if (parser.next() == Event.VALUE_STRING && "ary1_1_2".equals(parser.getString())) {
                    conditionMet = true;
                    parser.skipArray();
                    assertEquals(Event.END_ARRAY, parser.currentEvent());

                    parser.skipArray();
                    assertEquals(Event.END_ARRAY, parser.currentEvent());

                    parser.skipArray();
                    assertEquals(Event.END_ARRAY, parser.currentEvent());

                    assertEquals(Event.END_OBJECT, parser.next());
                    assertFalse(parser.hasNext());
                    break;
                }
            }
            assertTrue(conditionMet);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeKeyWithOverrides(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/merge-key.yaml");
             JsonParser parser = createParser(version, source)) {
            parser.next();
            JsonObject value = parser.getObject();
            assertEquals(
                Json.createObjectBuilder()
                    .add("key1", "value1")
                    .add("key2", Json.createObjectBuilder()
                        .add("key2_1", "value2_1")
                        .add("key2_2", "value2_2")
                        .add("key2_3", "value2_3")
                    )
                    .add("key3", "value3")
                    .add("key4", Json.createObjectBuilder()
                        .add("key2_1", "value2_1")
                        .add("key2_2", "value2_2")
                        .add("key2_3", "value2_3_override_by_key4")
                        .add("key4_1", "value4_1")
                    )
                    .add("key5", Json.createObjectBuilder()
                        .add("key2_1", "value2_1")
                        .add("key2_2", "value2_2")
                        .add("key2_3", "value2_3_override_by_key4")
                        .add("key4_1", "value4_1_override_by_key5")
                        .add("key5_1", "value5_1")
                    )
                    .build(),
                value
            );
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeKeyWithInvalidSequenceAlias(String version) throws IOException {
        try (InputStream source = getClass().getResourceAsStream("/merge-key-invalid.yaml");
                JsonParser parser = createParser(version, source)) {
            parser.next();
            Throwable thrown = assertThrows(JsonParsingException.class, parser::getObject);
            assertTrue(thrown.getMessage().contains("Unable to expand merge key (<<)"));
        }
    }

    static JsonParser parser(String version, String yaml, Object... settings) {
        Map<String, Object> config = new HashMap<>();
        config.put(Yaml.Settings.YAML_VERSION, version);
        for (int i = 0; i < settings.length; i += 2) {
            config.put((String) settings[i], settings[i + 1]);
        }
        return Yaml.createParserFactory(config).createParser(new StringReader(yaml));
    }

    static JsonValue readValue(String version, String yaml, Object... settings) {
        try (JsonParser parser = parser(version, yaml, settings)) {
            parser.next();
            return parser.getValue();
        }
    }

    static void assertDuplicateKey(String version, String yaml, String key) {
        try (JsonParser parser = parser(version, yaml, Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS, false)) {
            JsonParsingException e = assertThrows(JsonParsingException.class, () -> readFully(parser));
            assertEquals(String.format(BaseYamlParser.MSG_DUPLICATE_KEY, key), e.getMessage());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testDuplicateKeysAllowedByDefault(String version) {
        assertEquals(2, readValue(version, "{a: 1, a: 2}").asJsonObject().getInt("a"));
        assertEquals(2, readValue(version, "{a: 1, a: 2}", Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS, "true").asJsonObject().getInt("a"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testDuplicateKeysRejected(String version) {
        assertDuplicateKey(version, "{a: 1, a: 2}", "a");
        assertDuplicateKey(version, "a: 1\nb: 2\na: 3\n", "a");
        assertDuplicateKey(version, "{a: 1, 'a': 2}", "a");
        assertDuplicateKey(version, "x: {y: 1, y: 2}\n", "y");
        // An alias used as a key
        assertDuplicateKey(version, "{x: &k a, a: 1, *k : 2}", "a");
        // Within an anchored mapping, where it is written
        assertDuplicateKey(version, "{x: &m {a: 1, a: 2}, y: *m}", "a");

        try (JsonParser parser = parser(version, "a: 1\na: 2\n", Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS, "false")) {
            JsonParsingException e = assertThrows(JsonParsingException.class, () -> readFully(parser));
            assertEquals(2, e.getLocation().getLineNumber());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testDuplicateKeysRejectedAllowsDistinctMappingsAndMerges(String version) {
        Object[] reject = { Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS, false };

        JsonObject value = readValue(version, ""
                + "a: {a: 1}\n"
                + "b: {a: 2}\n"
                + "list: [{a: 1}, {a: 1}]\n"
                + "base: &base {a: 1, c: 1}\n"
                + "merged: &merged {<<: *base, a: 2}\n"
                + "aliased: *merged\n"
                + "twice: {<<: *base, x: *base, y: *base}\n", reject).asJsonObject();

        assertEquals(2, value.getJsonObject("b").getInt("a"));
        assertEquals(2, value.getJsonArray("list").size());
        assertEquals(2, value.getJsonObject("merged").getInt("a"));
        assertEquals(1, value.getJsonObject("merged").getInt("c"));
        assertEquals(value.getJsonObject("merged"), value.getJsonObject("aliased"));
        assertEquals(1, value.getJsonObject("twice").getJsonObject("y").getInt("a"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetArrayStream(String version) {
        try (JsonParser parser = parser(version, "{a: [1, x, [2], {b: 3}, null], c: 4}")) {
            assertEquals(Event.START_OBJECT, parser.next());
            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Event.START_ARRAY, parser.next());

            List<JsonValue> values = parser.getArrayStream().collect(Collectors.toList());

            assertEquals(Json.createArrayBuilder()
                    .add(1).add("x").add(Json.createArrayBuilder().add(2)).add(Json.createObjectBuilder().add("b", 3)).addNull()
                    .build(), Json.createArrayBuilder(values).build());
            // The parser continues after the array
            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals("c", parser.getString());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetArrayStreamIsLazy(String version) {
        try (JsonParser parser = parser(version, "[1, 2, 3]")) {
            parser.next();
            Iterator<JsonValue> values = parser.getArrayStream().iterator();
            assertEquals(Json.createValue(1), values.next());
            // Only the first element has been read
            assertEquals(Event.VALUE_NUMBER, parser.next());
            assertEquals(2, parser.getInt());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetObjectStream(String version) {
        try (JsonParser parser = parser(version, "[{a: 1, b: [2], c: {d: 3}}, 4]")) {
            assertEquals(Event.START_ARRAY, parser.next());
            assertEquals(Event.START_OBJECT, parser.next());

            List<Map.Entry<String, JsonValue>> entries = parser.getObjectStream().collect(Collectors.toList());

            assertEquals(List.of("a", "b", "c"), entries.stream().map(Map.Entry::getKey).collect(Collectors.toList()));
            assertEquals(Json.createValue(1), entries.get(0).getValue());
            assertEquals(Json.createArrayBuilder().add(2).build(), entries.get(1).getValue());
            assertEquals(Json.createObjectBuilder().add("d", 3).build(), entries.get(2).getValue());
            assertEquals(Event.VALUE_NUMBER, parser.next());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetValueStream(String version) {
        try (JsonParser parser = parser(version, "{a: [1, 2]}")) {
            assertEquals(List.of(Json.createObjectBuilder().add("a", Json.createArrayBuilder().add(1).add(2)).build()),
                    parser.getValueStream().collect(Collectors.toList()));
            assertFalse(parser.hasNext());
        }
        try (JsonParser parser = parser(version, "42")) {
            assertEquals(List.of(Json.createValue(42)), parser.getValueStream().collect(Collectors.toList()));
        }
        try (JsonParser parser = parser(version, "")) {
            assertEquals(0, parser.getValueStream().count());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGetValueStreamOfDocuments(String version) {
        String yaml = "%YAML 1.2\n---\na: 1\n...\n---\n- 2\n---\n--- !!str 3\n";

        if (Yaml.Versions.V1_1.equals(version)) {
            yaml = yaml.replace("%YAML 1.2\n", "%YAML 1.1\n");
        }

        try (JsonParser parser = parser(version, yaml)) {
            assertEquals(List.of(Json.createObjectBuilder().add("a", 1).build(),
                                 Json.createArrayBuilder().add(2).build(),
                                 JsonValue.NULL,
                                 Json.createValue("3")),
                    parser.getValueStream().collect(Collectors.toList()));
            assertFalse(parser.hasNext());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testDocumentEvents(String version) {
        try (JsonParser parser = parser(version, "[1]\n--- {b: 2}\n")) {
            assertEquals(Event.START_ARRAY, parser.next());
            assertEquals(Event.VALUE_NUMBER, parser.next());
            assertEquals(Event.END_ARRAY, parser.next());
            assertTrue(parser.hasNext());
            assertEquals(Event.START_OBJECT, parser.next());
            assertEquals(Event.KEY_NAME, parser.next());
            assertEquals(Event.VALUE_NUMBER, parser.next());
            assertEquals(Event.END_OBJECT, parser.next());
            assertFalse(parser.hasNext());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testAnchorsAreLocalToTheirDocument(String version) {
        try (JsonParser parser = parser(version, "a: &x 1\n---\nb: *x\n")) {
            assertEquals(Json.createObjectBuilder().add("a", 1).build(), parser.getValueStream().findFirst().get());
            assertThrows(JsonParsingException.class, () -> readFully(parser));
        }
        // An anchor may be defined again in a later document
        try (JsonParser parser = parser(version, "a: &x 1\nb: *x\n---\nc: &x 2\nd: *x\n")) {
            assertEquals(List.of(Json.createObjectBuilder().add("a", 1).add("b", 1).build(),
                                 Json.createObjectBuilder().add("c", 2).add("d", 2).build()),
                    parser.getValueStream().collect(Collectors.toList()));
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testStreamsRequireMatchingState(String version) {
        try (JsonParser parser = parser(version, "{a: [1]}")) {
            assertThrows(IllegalStateException.class, parser::getArrayStream);
            assertThrows(IllegalStateException.class, parser::getObjectStream);
            parser.next();
            assertThrows(IllegalStateException.class, parser::getArrayStream);
            assertThrows(IllegalStateException.class, parser::getValueStream);
            parser.next();
            parser.next();
            assertThrows(IllegalStateException.class, parser::getObjectStream);
            assertThrows(IllegalStateException.class, parser::getValueStream);
        }
    }

    static JsonObject readObject(String version, String yaml, Object... settings) {
        return readValue(version, yaml, settings).asJsonObject();
    }

    /**
     * The keys of the mapping that is the value of key {@code name} at the top
     * level, as reported by the parser's events.
     */
    static List<String> streamedKeys(String version, String yaml, String name) {
        List<String> keys = new ArrayList<>();

        try (JsonParser parser = parser(version, yaml)) {
            parser.next();
            while (parser.next() == Event.KEY_NAME) {
                if (!name.equals(parser.getString())) {
                    parser.next();
                    parser.skipObject();
                    parser.skipArray();
                    continue;
                }
                assertEquals(Event.START_OBJECT, parser.next());
                int level = 0;
                Event event;
                while ((event = parser.next()) != Event.END_OBJECT || level > 0) {
                    if (event == Event.START_OBJECT || event == Event.START_ARRAY) {
                        level++;
                    } else if (event == Event.END_OBJECT || event == Event.END_ARRAY) {
                        level--;
                    } else if (event == Event.KEY_NAME && level == 0) {
                        keys.add(parser.getString());
                    }
                }
                return keys;
            }
        }

        return keys;
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testExplicitKeysOverrideMergedKeys(String version) {
        String base = "b: &b {a: 1, c: 1}\n";
        assertEquals(Json.createObjectBuilder().add("a", 2).add("c", 1).build(),
                readObject(version, base + "m: {<<: *b, a: 2}").getJsonObject("m"));
        assertEquals(Json.createObjectBuilder().add("a", 2).add("c", 1).build(),
                readObject(version, base + "m: {a: 2, <<: *b}").getJsonObject("m"));
        assertEquals(Json.createObjectBuilder().add("a", 2).add("c", 1).build(),
                readObject(version, base + "m:\n  a: 2\n  <<: *b\n").getJsonObject("m"));
        // A key written as an alias after the merge key
        assertEquals(5, readObject(version, base + "m: {<<: *b, x: &k a, *k : 5}").getJsonObject("m").getInt("a"));
        // The parser reports each key once, the merged entries where the merge key is written
        assertEquals(List.of("a", "c"), streamedKeys(version, base + "m: {a: 2, <<: *b}", "m"));
        assertEquals(List.of("c", "a"), streamedKeys(version, base + "m: {<<: *b, a: 2}", "m"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeSequence(String version) {
        String bases = "b: &b {a: 1, x: 1}\nc: &c {a: 3, y: 3}\n";
        // Earlier mappings take precedence over later ones
        assertEquals(Json.createObjectBuilder().add("a", 1).add("x", 1).add("y", 3).build(),
                readObject(version, bases + "m: {<<: [*b, *c]}").getJsonObject("m"));
        assertEquals(Json.createObjectBuilder().add("a", 3).add("y", 3).add("x", 1).build(),
                readObject(version, bases + "m: {<<: [*c, *b]}").getJsonObject("m"));
        assertEquals(Json.createObjectBuilder().add("y", 0).add("a", 1).add("x", 1).add("z", 0).build(),
                readObject(version, bases + "m:\n  y: 0\n  <<:\n  - *b\n  - *c\n  z: 0\n").getJsonObject("m"));
        assertEquals(List.of("a", "x", "y"), streamedKeys(version, bases + "m: {<<: [*b, *c]}", "m"));
        assertEquals(JsonValue.EMPTY_JSON_OBJECT, readObject(version, "m: {<<: []}").getJsonObject("m"));
        // Repeated merge keys behave the same as a sequence
        assertEquals(1, readObject(version, bases + "m: {<<: *b, <<: *c}").getJsonObject("m").getInt("a"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "m: {<<: [*b, 1]}         | " + BaseYamlParser.MSG_INVALID_MERGE_SEQUENCE + " | Scalar",
        "m: {<<: [*b, [*b]]}      | " + BaseYamlParser.MSG_INVALID_MERGE_SEQUENCE + " | SequenceStart",
        "m: {<<: [*b, {x: 1}]}    | " + BaseYamlParser.MSG_INVALID_MERGE_SEQUENCE + " | MappingStart",
        "m: {<<: [*b, *s]}        | " + BaseYamlParser.MSG_INVALID_MERGE_ALIAS + "    | s",
        "m: {<<: &q [*b]}         | " + BaseYamlParser.MSG_MERGE_SEQUENCE_ANCHOR + "  | ",
    })
    void testInvalidMergeSequence(String yaml, String message, String detail) {
        testEachVersion(version -> {
            try (JsonParser parser = parser(version, "b: &b {a: 1}\ns: &s str\n" + yaml)) {
                JsonParsingException e = assertThrows(JsonParsingException.class, () -> readFully(parser));
                assertEquals(String.format(message, detail, "Scalar", "Scalar"), e.getMessage());
            }
        });
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergedAnchorExpandedLater(String version) {
        JsonObject value = readObject(version, ""
                + "b: &b {a: 1, z: 1}\n"
                + "m: &m {a: 2, <<: *b}\n"
                + "y: *m\n"
                + "n: {<<: *m, z: 9}\n"
                + "o: {z: 8, <<: *m}\n"
                + "list: &l [*m]\n"
                + "p: *l\n");

        JsonObject m = Json.createObjectBuilder().add("a", 2).add("z", 1).build();
        assertEquals(m, value.getJsonObject("m"));
        assertEquals(m, value.getJsonObject("y"));
        assertEquals(Json.createObjectBuilder().add("a", 2).add("z", 9).build(), value.getJsonObject("n"));
        assertEquals(Json.createObjectBuilder().add("z", 8).add("a", 2).build(), value.getJsonObject("o"));
        assertEquals(m, value.getJsonArray("p").getJsonObject(0));
        assertEquals(List.of("a", "z"), streamedKeys(version, "b: &b {a: 1, z: 1}\nm: &m {a: 2, <<: *b}\ny: *m\n", "y"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testNestedMerges(String version) {
        JsonObject value = readObject(version, ""
                + "b: &b {a: {deep: 1}, c: 2}\n"
                + "m: {c: 3, <<: *b, d: {<<: *b, a: 0}, a: 4}\n"
                + "e: &e {}\n"
                + "n: {<<: *e, k: 1}\n");

        assertEquals(Json.createObjectBuilder()
                .add("c", 3)
                .add("d", Json.createObjectBuilder().add("c", 2).add("a", 0))
                .add("a", 4)
                .build(), value.getJsonObject("m"));
        assertEquals(Json.createObjectBuilder().add("k", 1).build(), value.getJsonObject("n"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeChain(String version) {
        StringBuilder yaml = new StringBuilder("a0: &a0 {k: 0, x: 0}\n");
        int length = 5000;
        for (int i = 1; i <= length; i++) {
            yaml.append('a').append(i).append(": &a").append(i).append(" {<<: *a").append(i - 1).append("}\n");
        }
        yaml.append("last: {<<: *a").append(length).append(", x: 1}\n");

        // Expanding the last anchor nests 5000 merges: not limited by the call stack
        JsonObject last = readObject(version, yaml.toString()).getJsonObject("last");
        assertEquals(Json.createObjectBuilder().add("k", 0).add("x", 1).build(), last);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergesWithDuplicateKeysRejected(String version) {
        Object[] reject = { Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS, false };
        String bases = "b: &b {a: 1}\nc: &c {a: 3}\n";
        assertEquals(2, readObject(version, bases + "m: {a: 2, <<: *b}", reject).getJsonObject("m").getInt("a"));
        assertEquals(1, readObject(version, bases + "m: {<<: [*b, *c]}", reject).getJsonObject("m").getInt("a"));
        assertDuplicateKey(version, bases + "m: {a: 2, <<: *b, a: 3}", "a");
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testAliasKeyInExpandedAnchor(String version) {
        JsonObject value = readObject(version, "x: &k a\nm: &m {*k : 1}\ny: *m\n");
        assertEquals(Json.createObjectBuilder().add("a", 1).build(), value.getJsonObject("y"));
    }
}
