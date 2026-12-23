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

import static io.xlate.yamljson.YamlTestHelper.createParser;
import static io.xlate.yamljson.YamlTestHelper.createReader;
import static io.xlate.yamljson.YamlTestHelper.getTestVersions;
import static io.xlate.yamljson.YamlTestHelper.readFully;
import static io.xlate.yamljson.YamlTestHelper.readsYaml11Types;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.math.BigDecimal;
import java.util.stream.Stream;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParser.Event;
import jakarta.json.stream.JsonParsingException;

import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Scalars and collections with explicit tags, such as {@code !!str 123}.
 */
@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class YamlTagsTest {

    static JsonValue read(String version, String value) {
        try (var reader = createReader(version, new StringReader("[" + value + "]"))) {
            return reader.readArray().get(0);
        }
    }

    static JsonValue number(String value) {
        return Json.createValue(new BigDecimal(value));
    }

    static Stream<Arguments> versionsAndValues(Object[][] values) {
        return getTestVersions().stream().flatMap(v -> Stream.of(values).map(row -> Arguments.of(v, row[0], row[1])));
    }

    static Stream<Arguments> taggedValues() {
        return versionsAndValues(new Object[][] {
            { "!!str 123", Json.createValue("123") },
            { "!!str true", Json.createValue("true") },
            { "!!str null", Json.createValue("null") },
            { "!!str ~", Json.createValue("~") },
            { "!!str .inf", Json.createValue(".inf") },
            { "!!str ", Json.createValue("") },
            { "! 123", Json.createValue("123") },
            { "!<tag:yaml.org,2002:str> 1.5", Json.createValue("1.5") },
            { "!!int \"42\"", number("42") },
            { "!!int '-7'", number("-7") },
            { "!!int 0x1F", number("31") },
            { "!!float \"1.5\"", number("1.5") },
            { "!!float 2", number("2") },
            { "!!float 1e3", number("1e3") },
            { "!!bool \"true\"", JsonValue.TRUE },
            { "!!bool 'false'", JsonValue.FALSE },
            { "!!null \"null\"", JsonValue.NULL },
            { "!!null ''", JsonValue.NULL },
            { "!!null ", JsonValue.NULL },
            // Other tags are ignored: the value is read as without a tag
            { "!!binary aGVsbG8=", Json.createValue("aGVsbG8=") },
            { "!!timestamp 2001-12-14", Json.createValue("2001-12-14") },
            { "!custom 12", number("12") },
            { "!custom '12'", Json.createValue("12") },
        });
    }

    @ParameterizedTest
    @MethodSource("taggedValues")
    void testTaggedValue(String version, String yaml, JsonValue expected) {
        assertEquals(expected, read(version, yaml));
    }

    static Stream<Arguments> invalidTaggedValues() {
        return versionsAndValues(new Object[][] {
            { "!!int abc", "Value 'abc' is not valid for tag !!int" },
            { "!!int 1.5", "Value '1.5' is not valid for tag !!int" },
            { "!!int ''", "Value '' is not valid for tag !!int" },
            { "!!float abc", "Value 'abc' is not valid for tag !!float" },
            { "!!bool maybe", "Value 'maybe' is not valid for tag !!bool" },
            { "!!bool 1", "Value '1' is not valid for tag !!bool" },
            { "!!null 0", "Value '0' is not valid for tag !!null" },
            { "!!map abc", "Tag !!map is not valid for a scalar" },
            { "!!seq abc", "Tag !!seq is not valid for a scalar" },
            { "!!merge abc", "Tag !!merge is not valid for a scalar" },
            { "!!map [1]", "Tag !!map is not valid for a sequence" },
            { "!!seq {a: 1}", "Tag !!seq is not valid for a mapping" },
            { "!!str [1]", "Tag !!str is not valid for a sequence" },
            { "!!int {a: 1}", "Tag !!int is not valid for a mapping" },
        });
    }

    @ParameterizedTest
    @MethodSource("invalidTaggedValues")
    void testInvalidTaggedValue(String version, String yaml, String message) {
        JsonParsingException thrown = assertThrows(JsonParsingException.class, () -> read(version, yaml));
        assertEquals(message, thrown.getMessage());
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testTaggedSpecialFloats(String version) {
        try (JsonParser parser = createParser(version, new StringReader("[!!float '.inf', !!float -.inf, !!float .nan]"))) {
            assertEquals(Event.START_ARRAY, parser.next());
            assertEquals(Event.VALUE_STRING, parser.next());
            assertTrue(((BaseYamlParser<?, ?>) parser).isPositiveInfinity());
            assertEquals(Event.VALUE_STRING, parser.next());
            assertTrue(((BaseYamlParser<?, ?>) parser).isNegativeInfinity());
            assertEquals(Event.VALUE_STRING, parser.next());
            assertTrue(((BaseYamlParser<?, ?>) parser).isNaN());
            assertEquals(Event.END_ARRAY, parser.next());
        }
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testTaggedValuesFollowSchema(String version) {
        if (readsYaml11Types(version)) {
            assertEquals(JsonValue.TRUE, read(version, "!!bool \"yes\""));
            assertEquals(number("511"), read(version, "!!int '0777'"));
            assertEquals(number("1000"), read(version, "!!int 1_000"));
        } else {
            assertThrows(JsonParsingException.class, () -> read(version, "!!bool \"yes\""));
            assertEquals(number("511"), read(version, "!!int '0o777'"));
            assertThrows(JsonParsingException.class, () -> read(version, "!!int 1_000"));
        }
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testTaggedCollections(String version) {
        String yaml = "seq: !!seq [1, 2]\n"
                + "map: !!map {a: 1}\n"
                + "set: !!set {a, b}\n"
                + "custom: !point {x: 1}\n";

        JsonObject result = createReader(version, new StringReader(yaml)).readObject();

        assertEquals(Json.createArrayBuilder().add(1).add(2).build(), result.get("seq"));
        assertEquals(Json.createObjectBuilder().add("a", 1).build(), result.get("map"));
        assertEquals(Json.createObjectBuilder().addNull("a").addNull("b").build(), result.get("set"));
        assertEquals(Json.createObjectBuilder().add("x", 1).build(), result.get("custom"));
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testTaggedKeys(String version) {
        String yaml = "base: &b {x: 1}\n"
                + "merged: {!!merge <<: *b}\n"
                + "literal: {!!str <<: *b}\n"
                + "typed: {!!int 1: a}\n";

        JsonObject result = createReader(version, new StringReader(yaml)).readObject();

        assertEquals(Json.createObjectBuilder().add("x", 1).build(), result.get("merged"));
        assertEquals(Json.createObjectBuilder().add("<<", Json.createObjectBuilder().add("x", 1)).build(), result.get("literal"));
        assertEquals(Json.createObjectBuilder().add("1", "a").build(), result.get("typed"));
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testTaggedAnchorsAndTagHandles(String version) {
        String yaml = "%TAG !e! tag:yaml.org,2002:\n"
                + "---\n"
                + "a: &n !!str 10\n"
                + "b: *n\n"
                + "c: !e!int '5'\n";

        try (JsonParser parser = createParser(version, new StringReader(yaml))) {
            assertEquals(Event.START_OBJECT, parser.next());
            JsonObject result = parser.getObject();
            assertEquals(Json.createValue("10"), result.get("a"));
            assertEquals(Json.createValue("10"), result.get("b"));
            assertEquals(number("5"), result.get("c"));
        }
    }

    @ParameterizedTest
    @MethodSource(YamlTestHelper.VERSIONS_SOURCE)
    void testInvalidTagLocation(String version) {
        try (JsonParser parser = createParser(version, new StringReader("a: 1\nb: !!int x\n"))) {
            JsonParsingException thrown = assertThrows(JsonParsingException.class, () -> readFully(parser));
            assertEquals(2, thrown.getLocation().getLineNumber());
        }
    }
}
