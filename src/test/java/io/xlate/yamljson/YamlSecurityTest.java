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

import static io.xlate.yamljson.YamlTestHelper.VERSIONS_SOURCE;
import static io.xlate.yamljson.YamlTestHelper.readFully;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.io.StringWriter;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.JsonValue;
import jakarta.json.JsonWriter;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParsingException;

import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class YamlSecurityTest {

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    static Map<String, Object> config(String version, Object... settings) {
        Map<String, Object> config = new HashMap<>();
        config.put(Yaml.Settings.YAML_VERSION, version);
        for (int i = 0; i < settings.length; i += 2) {
            config.put((String) settings[i], settings[i + 1]);
        }
        return config;
    }

    static JsonValue read(String version, String yaml, Object... settings) {
        try (JsonReader reader = Yaml.createReaderFactory(config(version, settings)).createReader(new StringReader(yaml))) {
            return reader.readValue();
        }
    }

    static JsonParsingException assertParseFails(String version, String yaml, Object... settings) {
        return assertTimeoutPreemptively(TIMEOUT, () -> {
            try (JsonParser parser = Yaml.createParserFactory(config(version, settings)).createParser(new StringReader(yaml))) {
                return assertThrows(JsonParsingException.class, () -> readFully(parser));
            }
        });
    }

    static String billionLaughs() {
        StringBuilder yaml = new StringBuilder("a0: &a0 lol\n");
        for (int i = 1; i <= 9; i++) {
            yaml.append('a').append(i).append(": &a").append(i).append(" [");
            for (int j = 0; j < 10; j++) {
                yaml.append(j > 0 ? ", " : "").append("*a").append(i - 1);
            }
            yaml.append("]\n");
        }
        return yaml.toString();
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testBillionLaughsLimitedByDefault(String version) {
        JsonParsingException thrown = assertParseFails(version, billionLaughs());
        assertTrue(thrown.getMessage().contains("exceeds the maximum of 100000 events"), thrown.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testEmptyCollectionAliasesAreCounted(String version) {
        StringBuilder yaml = new StringBuilder("a0: &a0 []\n");
        for (int i = 1; i <= 9; i++) {
            yaml.append('a').append(i).append(": &a").append(i).append(" [");
            for (int j = 0; j < 10; j++) {
                yaml.append(j > 0 ? ", " : "").append("*a").append(i - 1);
            }
            yaml.append("]\n");
        }

        assertParseFails(version, yaml.toString(), Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 1000L);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testAliasLimitIsCumulative(String version) {
        StringBuilder yaml = new StringBuilder("a: &a [1, 2, 3, 4, 5, 6, 7, 8]\nb: [");
        for (int i = 0; i < 20; i++) {
            yaml.append(i > 0 ? ", " : "").append("*a");
        }
        yaml.append("]\n");

        // Each alias expands to 10 events, 200 in all
        assertParseFails(version, yaml.toString(), Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 100L);
        assertEquals(20, read(version, yaml.toString(), Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 200L)
                .asJsonObject().getJsonArray("b").size());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testRecursiveAliasRejected(String version) {
        JsonParsingException thrown = assertParseFails(version, "a: &a [1, *a]\nb: *a\n");
        assertTrue(thrown.getMessage().contains("recursive alias"), thrown.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testRedefinedAnchorDoesNotChangeEarlierAlias(String version) {
        JsonValue value = assertTimeoutPreemptively(TIMEOUT,
                () -> read(version, "a: &a [1]\nb: &b [*a]\nc: &a [*b]\nd: *b\ne: *a\n"));

        assertEquals(Json.createReader(new StringReader("{\"a\":[1],\"b\":[[1]],\"c\":[[[1]]],\"d\":[[1]],\"e\":[[[1]]]}")).readValue(),
                value);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testHugeNumberScaleRejected(String version) {
        assertParseFails(version, "[1e99999999]");
        assertParseFails(version, "[1e-99999999]");
        assertEquals(new java.math.BigDecimal("1e1000"),
                read(version, "[1e1000]").asJsonArray().getJsonNumber(0).bigDecimalValue());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testLongNumberRejected(String version) {
        String maxLength = "9".repeat(YamlParser.MAX_NUMBER_LENGTH);
        assertEquals(new java.math.BigDecimal(maxLength),
                read(version, "[" + maxLength + "]").asJsonArray().getJsonNumber(0).bigDecimalValue());
        assertParseFails(version, "[" + maxLength + "9]");
        assertParseFails(version, "[0." + maxLength + "]");
        assertParseFails(version, "[0x" + "f".repeat(YamlParser.MAX_NUMBER_LENGTH) + "]");
        assertParseFails(version, "[" + "9".repeat(1_000_000) + "]");
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeAppliesToOneAliasOnly(String version) {
        JsonObject b = read(version, "a: &a {x: 1}\nb: {<<: *a, c: *a}\n").asJsonObject().getJsonObject("b");
        assertEquals(1, b.getInt("x"));
        assertEquals(1, b.getJsonObject("c").getInt("x"));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testNestedMerges(String version) {
        JsonObject b = read(version, ""
                + "s: &s str\n"
                + "a: &a {x: *s}\n"
                + "m: &m {<<: *a, y: 2}\n"
                + "b: {<<: *m, z: 3}\n").asJsonObject().getJsonObject("b");

        assertEquals(Json.createObjectBuilder().add("x", "str").add("y", 2).add("z", 3).build(), b);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMergeOfNonAliasRejected(String version) {
        JsonParsingException thrown = assertParseFails(version, "b: {<<: {x: 1}, y: 2}\n");
        assertTrue(thrown.getMessage().contains("Unable to expand merge key"), thrown.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testComplexKeyRejected(String version) {
        assertParseFails(version, "? [a, b]\n: 1\n");
        assertParseFails(version, "? {a: b}\n: 1\n");
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testEmptyInputRejected(String version) {
        assertThrows(JsonParsingException.class, () -> read(version, ""));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testGeneratedSpecialStringsReadBack(String version) {
        JsonObject expected = Json.createObjectBuilder()
                .add("<<", "merge key as a name")
                .add("hex", "0x1F")
                .add("octal", "0o17")
                .add("0x1F", "hex as a name")
                .build();
        StringWriter yaml = new StringWriter();

        try (JsonWriter writer = Yaml.createWriterFactory(config(version, Yaml.Settings.DUMP_MINIMIZE_QUOTES, true)).createWriter(yaml)) {
            writer.write(expected);
        }

        assertEquals(expected, read(version, yaml.toString()));
    }
}
