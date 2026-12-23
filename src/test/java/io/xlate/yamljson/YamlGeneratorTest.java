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
import static io.xlate.yamljson.YamlTestHelper.createGenerator;
import static io.xlate.yamljson.YamlTestHelper.createParser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static io.xlate.yamljson.YamlTestHelper.createReader;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import jakarta.json.Json;
import jakarta.json.JsonException;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonGenerationException;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonGeneratorFactory;
import jakarta.json.stream.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.yaml.snakeyaml.DumperOptions;

@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class YamlGeneratorTest {

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSimple(String version) {
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("\"testKey\": \"testValue\"\n", writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSimpleWithQuotesMinimized(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_MINIMIZE_QUOTES, true));

        try (JsonGenerator generator = createGenerator(config, writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("testKey: testValue\n", writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWriteKeyAtRootThrowsException(String version) {
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            assertThrows(JsonGenerationException.class, () -> generator.writeKey("key"));
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWriteKeyInArrayThrowsException(String version) {
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            generator.writeStartArray();
            assertThrows(JsonGenerationException.class, () -> generator.writeKey("key"));
        } catch (JsonGenerationException jge) {
            // Ignore the exception thrown by implicit call to close()
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSequenceOfValues(String version) {
        StringWriter writer = new StringWriter();
        writeSequenceOfValues(null, version, writer);
        assertEquals("\"values\":\n"
                + "- 3.14\n"
                + "- 1000000\n"
                + "- false\n"
                + "- 2.71\n"
                + "- 2021\n"
                + "- 2022\n"
                + "- \"Just a String\"\n"
                + "- null\n"
                + "- \"This line\\nspans multiple\\nlines\"\n"
                + "- \"Contains both ' and \\\" (quote types)\"\n"
                + "- \"Contains only '\"\n"
                + "- \"Contains only \\\"\"\n"
                + "- \"3.14\"\n",
                writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSequenceOfValuesWithLiteralBlockStyle(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_LITERAL_BLOCK_STYLE, true));
        writeSequenceOfValues(config, null, writer);
        assertEquals("\"values\":\n"
                + "- 3.14\n"
                + "- 1000000\n"
                + "- false\n"
                + "- 2.71\n"
                + "- 2021\n"
                + "- 2022\n"
                + "- \"Just a String\"\n"
                + "- null\n"
                + "- |-\n  This line\n  spans multiple\n  lines\n"
                + "- \"Contains both ' and \\\" (quote types)\"\n"
                + "- \"Contains only '\"\n"
                + "- \"Contains only \\\"\"\n"
                + "- \"3.14\"\n",
                writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSequenceOfValuesWithQuotesMinimized(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_MINIMIZE_QUOTES, true));
        writeSequenceOfValues(config, null, writer);
        assertEquals("values:\n"
                + "- 3.14\n"
                + "- 1000000\n"
                + "- false\n"
                + "- 2.71\n"
                + "- 2021\n"
                + "- 2022\n"
                + "- Just a String\n"
                + "- null\n"
                + "- |-\n  This line\n  spans multiple\n  lines\n"
                + "- Contains both ' and \" (quote types)\n"
                + "- Contains only '\n"
                + "- Contains only \"\n"
                + "- \"3.14\"\n",
                writer.toString());
    }

    private void writeSequenceOfValues(Map<String, ?> config, String version, Writer writer) {
        try (JsonGenerator generator = config != null ?
                createGenerator(config, writer) :
                createGenerator(version, writer)) {
            generator.writeStartObject()
                .writeStartArray("values")
                    .write(new BigDecimal("3.14"))
                    .write(BigInteger.valueOf(1_000_000))
                    .write(Boolean.FALSE)
                    .write(2.71d)
                    .write(2_021)
                    .write(2_022L)
                    .write("Just a String")
                    .writeNull()
                    .write("This line\nspans multiple\nlines")
                    .write("Contains both ' and \" (quote types)")
                    .write("Contains only '")
                    .write("Contains only \"")
                    .write("3.14") // string that looks like a number
                .writeEnd()
            .writeEnd();
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMappingOfValues(String version) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        writeMappingOfValues(null, version, stream);
        assertEquals("\"values\":\n"
                + "  \"BigDecimal\": 3.141592653589793238E+19\n"
                + "  \"BigInteger\": 1000000\n"
                + "  \"Boolean\": true\n"
                + "  \"double\": 2.71\n"
                + "  \"int\": 2021\n"
                + "  \"long\": 2022\n"
                + "  \"String\": \"Just a String\"\n"
                + "  \"Null\": null\n"
                + "  \"Multiline\": \"This line\\nspans multiple\\nlines\"\n"
                + "  \"MultilineQuotes\": \"Contains both ' and \\\" (quote types)\"\n"
                + "  \"SingleQuote\": \"Contains only '\"\n"
                + "  \"DoubleQuote\": \"Contains only \\\"\"\n"
                + "  \"100\": \"Numeric key\"\n"
                + "  \"empty\": \"\"\n"
                + "  \"blank\": \" \"\n"
                + "  \"positiveInfinity\": .inf\n"
                + "  \"negativeInfinity\": -.inf\n"
                + "  \"NaN\": .nan\n",
                new String(stream.toByteArray()));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMappingOfValuesWithQuotesMinimized(String version) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_MINIMIZE_QUOTES, true));
        writeMappingOfValues(config, null, stream);
        assertEquals("values:\n"
                + "  BigDecimal: 3.141592653589793238E+19\n"
                + "  BigInteger: 1000000\n"
                + "  Boolean: true\n"
                + "  double: 2.71\n"
                + "  int: 2021\n"
                + "  long: 2022\n"
                + "  String: Just a String\n"
                + "  \"Null\": null\n"
                + "  Multiline: |-\n    This line\n    spans multiple\n    lines\n"
                + "  MultilineQuotes: Contains both ' and \" (quote types)\n"
                + "  SingleQuote: Contains only '\n"
                + "  DoubleQuote: Contains only \"\n"
                + "  \"100\": Numeric key\n"
                + "  empty: \"\"\n"
                + "  blank: \" \"\n"
                + "  positiveInfinity: .inf\n"
                + "  negativeInfinity: -.inf\n"
                + "  NaN: .nan\n",
                new String(stream.toByteArray()));
    }

    private void writeMappingOfValues(Map<String, ?> config, String version, OutputStream stream) {
        try (JsonGenerator generator = config != null ?
                createGenerator(config, stream) :
                createGenerator(version, stream)) {
            generator.writeStartObject()
                .writeStartObject("values")
                    .write("BigDecimal", new BigDecimal("3.141592653589793238E19"))
                    .write("BigInteger", BigInteger.valueOf(1_000_000))
                    .write("Boolean", Boolean.TRUE)
                    .write("double", 2.71d)
                    .write("int", 2_021)
                    .write("long", 2_022L)
                    .write("String", "Just a String")
                    .writeNull("Null")
                    .write("Multiline", "This line\nspans multiple\nlines")
                    .write("MultilineQuotes", "Contains both ' and \" (quote types)")
                    .write("SingleQuote", "Contains only '")
                    .write("DoubleQuote", "Contains only \"")
                    .write("100", "Numeric key")
                    .write("empty", "")
                    .write("blank", " ")
                    .write("positiveInfinity", Double.POSITIVE_INFINITY)
                    .write("negativeInfinity", Double.NEGATIVE_INFINITY)
                    .write("NaN", Double.NaN)
                .writeEnd()
            .writeEnd();
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testExplicitDocumentStart(String version) {
        Object config;

        if (Yaml.Versions.V1_1.endsWith(version)) {
            DumperOptions opt = new DumperOptions();
            opt.setExplicitStart(true);
            config = opt;
        } else {
            config = DumpSettings.builder()
                    .setExplicitStart(true)
                    .build();
        }

        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.DUMP_CONFIG, config,
                                                                          Yaml.Settings.YAML_VERSION, version));
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = factory.createGenerator(writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("---\n\"testKey\": \"testValue\"\n", writer.toString());
    }

    @Deprecated
    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testExplicitDocumentStartWithDeprecatedProperty(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.DUMP_EXPLICIT_START, "true",
                                                                          Yaml.Settings.YAML_VERSION, version));
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = factory.createGenerator(writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("---\n\"testKey\": \"testValue\"\n", writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testExplicitDocumentEnd(String version) {
        Object config;

        if (Yaml.Versions.V1_1.endsWith(version)) {
            DumperOptions opt = new DumperOptions();
            opt.setExplicitEnd(true);
            config = opt;
        } else {
            config = DumpSettings.builder()
                    .setExplicitEnd(true)
                    .build();
        }

        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.DUMP_CONFIG, config,
                                                                          Yaml.Settings.YAML_VERSION, version));

        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = factory.createGenerator(writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("\"testKey\": \"testValue\"\n...\n", writer.toString());
    }

    @Deprecated
    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testExplicitDocumentEndWithDeprecatedProperty(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.DUMP_EXPLICIT_END, "true",
                                                                          Yaml.Settings.YAML_VERSION, version));
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = factory.createGenerator(writer)) {
            generator.writeStartObject()
                .write("testKey", "testValue")
                .writeEnd();

            writer.flush();
        }

        assertEquals("\"testKey\": \"testValue\"\n...\n", writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSpecialStringsQuoted(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_MINIMIZE_QUOTES, true));

        try (JsonGenerator generator = createGenerator(config, writer)) {
            generator.writeStartObject()
                .write("#keywithhash", "value with:\tcolon")
                .write("#anotherwithhash", "value with:colon but the :is not followed by a space")
                .write("key with spaces", "ends with colon:")
                .write("key\twith\ttabs", "ends with hash (preceded by space) #")
                .write("hash# in the middle", "#hash at the start of the value")
                .write("hash\t# with tab", "value with hash (#) preceded by tab\t#")
                .write(".inf", "Key is infinite")
                .write(".NAN", "Key is not a number!")
                .write("false", "Key is reserved word")
                .write("array[]", "Key has indicators, but not inside of a flow collection")
                .write("? question", "Key has leading indicator followed by space")
                .write("\ttab first", "Key with leading tab (special character) is quoted")
                .writeEnd();

            writer.flush();
        }

        assertEquals(""
                + "\"#keywithhash\": \"value with:\\tcolon\"\n"
                + "\"#anotherwithhash\": value with:colon but the :is not followed by a space\n"
                + "key with spaces: \"ends with colon:\"\n"
                // snakeyaml* adds quotes due to `\t`
                + "\"key\\twith\\ttabs\": \"ends with hash (preceded by space) #\"\n"
                + "hash# in the middle: \"#hash at the start of the value\"\n"
                + "\"hash\\t# with tab\": \"value with hash (#) preceded by tab\\t#\"\n"
                + "\".inf\": Key is infinite\n"
                + "\".NAN\": Key is not a number!\n"
                + "\"false\": Key is reserved word\n"
                + "array[]: Key has indicators, but not inside of a flow collection\n"
                + "\"? question\": Key has leading indicator followed by space\n"
                + "\"\\ttab first\": Key with leading tab (special character) is quoted\n",
                writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testNumericStringsUnquotedWithConfiguration(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_MINIMIZE_QUOTES, true),
            Map.entry(Yaml.Settings.DUMP_QUOTE_NUMERIC_STRINGS, false));

        try (JsonGenerator generator = createGenerator(config, writer)) {
            generator.writeStartObject()
                .write(".inf", "Key is infinite")
                .write("ValueIsInfinite", "-.INF")
                .write(".NAN", "Key is not a number!")
                .write("ValueIsNotNumber", ".NaN")
                .write("ValueIsNumber", new BigDecimal("3.14").toString())
                .writeEnd();

            writer.flush();
        }

        assertEquals(""
                + "\".inf\": Key is infinite\n"
                + "ValueIsInfinite: -.INF\n"
                + "\".NAN\": Key is not a number!\n"
                + "ValueIsNotNumber: .NaN\n"
                + "ValueIsNumber: 3.14\n",
                writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testBigDecimalValueSerializedPlain(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_WRITE_PLAIN_BIGDECIMAL, true));

        try (JsonGenerator generator = createGenerator(config, writer)) {
            generator.writeStartObject()
                .write("pi-e19", new BigDecimal("3.141592653589793238E19"))
                .writeEnd();

            writer.flush();
        }

        assertEquals(""
                + "\"pi-e19\": 31415926535897932380\n",
                writer.toString());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWriteEndWithoutContextThrowsException(String version) {
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            generator.writeStartObject()
                .write("somekey", "somevalue")
                .writeEnd();

            assertThrows(JsonGenerationException.class, generator::writeEnd);
        }
    }

    static final String[][] UNPAIRED_SURROGATES = {
        // value, index of the first unpaired surrogate, value with U+FFFD replacements
        { "a\uD800b", "1", "a\uFFFDb" },
        { "a\uD800", "1", "a\uFFFD" },
        { "\uDC00", "0", "\uFFFD" },
        { "\uDC00\uD800", "0", "\uFFFD\uFFFD" },
        { "\uD83D\uDE00\uD800\uD800\uDE00", "2", "\uD83D\uDE00\uFFFD\uD800\uDE00" },
    };

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnpairedSurrogatesAreAnError(String version) {
        for (String[] entry : UNPAIRED_SURROGATES) {
            String message = String.format(YamlGenerator.MSG_UNPAIRED_SURROGATE, Integer.parseInt(entry[1]));
            StringWriter writer = new StringWriter();
            JsonGenerator generator = createGenerator(version, writer);

            JsonGenerationException e = assertThrows(JsonGenerationException.class, () -> generator.write(entry[0]));
            assertEquals(message, e.getMessage());
            assertEquals("", writer.toString());

            assertGenerationFails(version, JsonGenerator::writeStartObject, g -> g.writeKey(entry[0]), message);
            assertGenerationFails(version, JsonGenerator::writeStartArray, g -> g.write(Json.createValue(entry[0])), message);
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnpairedSurrogatesExplicitlyRejected(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.YAML_VERSION, version,
                Yaml.Settings.DUMP_UNPAIRED_SURROGATES, "REJECT"));

        try (JsonGenerator generator = factory.createGenerator(new StringWriter())) {
            assertThrows(JsonGenerationException.class, () -> generator.write("a\uD800b"));
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnpairedSurrogatesIgnored(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.YAML_VERSION, version,
                Yaml.Settings.DUMP_UNPAIRED_SURROGATES, Yaml.UnpairedSurrogates.IGNORE));
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = factory.createGenerator(writer)) {
            // Written unchecked: the emitters escape an unpaired surrogate at the end of a string
            generator.writeStartArray().write("a\uD800").write("a\uD800b").writeEnd();
        }

        try (JsonParser parser = createParser(version, new StringReader(writer.toString()))) {
            parser.next();
            assertEquals("a\uD800", parser.getArray().getString(0));
        }
    }

    @Test
    void testInvalidUnpairedSurrogatesSetting() {
        Map<String, Object> config = Map.of(Yaml.Settings.DUMP_UNPAIRED_SURROGATES, "ALLOW");
        assertThrows(IllegalArgumentException.class, () -> Yaml.createGeneratorFactory(config));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnpairedSurrogatesReplaced(String version) {
        testUnpairedSurrogatesReplaced(version, Yaml.UnpairedSurrogates.REPLACE);
        testUnpairedSurrogatesReplaced(version, "REPLACE");
    }

    void testUnpairedSurrogatesReplaced(String version, Object setting) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.YAML_VERSION, version,
                Yaml.Settings.DUMP_UNPAIRED_SURROGATES, setting));

        for (String[] entry : UNPAIRED_SURROGATES) {
            StringWriter writer = new StringWriter();

            try (JsonGenerator generator = factory.createGenerator(writer)) {
                generator.writeStartObject().write(entry[0], entry[0]).writeEnd();
            }

            try (JsonParser parser = createParser(version, new StringReader(writer.toString()))) {
                parser.next();
                assertEquals(Map.of(entry[2], Json.createValue(entry[2])), parser.getObject());
            }
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testSurrogatePairsReadBack(String version) {
        String value = "a\uD83D\uDE00b\uD83D\uDE00";
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            generator.writeStartObject().write(value, value).writeEnd();
        }

        try (JsonParser parser = createParser(version, new StringReader(writer.toString()))) {
            parser.next();
            assertEquals(Map.of(value, Json.createValue(value)), parser.getObject());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnmappableCharacterIsAnError(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.YAML_VERSION, version));
        ByteArrayOutputStream stream = new ByteArrayOutputStream();

        JsonException e = assertThrows(JsonException.class, () -> {
            try (JsonGenerator generator = factory.createGenerator(stream, StandardCharsets.ISO_8859_1)) {
                generator.write("\u00e9\u65e5\u672c");
            }
        });

        assertInstanceOf(CharacterCodingException.class, e.getCause());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testMappableCharactersWithCharset(String version) {
        JsonGeneratorFactory factory = Yaml.createGeneratorFactory(Map.of(Yaml.Settings.YAML_VERSION, version));
        ByteArrayOutputStream stream = new ByteArrayOutputStream();

        try (JsonGenerator generator = factory.createGenerator(stream, StandardCharsets.ISO_8859_1)) {
            generator.write("\u00e9");
        }

        assertEquals("\"\u00e9\"\n", stream.toString(StandardCharsets.ISO_8859_1));
    }

    static String generate(String version, Consumer<JsonGenerator> body) {
        StringWriter writer = new StringWriter();

        try (JsonGenerator generator = createGenerator(version, writer)) {
            body.accept(generator);
        }

        return writer.toString();
    }

    static void assertGenerationFails(String version, Consumer<JsonGenerator> setup, Consumer<JsonGenerator> invalid, String message) {
        JsonGenerator generator = createGenerator(version, new StringWriter());
        setup.accept(generator);
        JsonGenerationException e = assertThrows(JsonGenerationException.class, () -> invalid.accept(generator));
        assertEquals(message, e.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWriteValueInObjectWithoutKeyThrowsException(String version) {
        String message = YamlGenerator.MSG_VALUE_WITHOUT_KEY;
        assertGenerationFails(version, JsonGenerator::writeStartObject, g -> g.write("value"), message);
        assertGenerationFails(version, JsonGenerator::writeStartObject, g -> g.write(1), message);
        assertGenerationFails(version, JsonGenerator::writeStartObject, JsonGenerator::writeNull, message);
        assertGenerationFails(version, JsonGenerator::writeStartObject, g -> g.write(JsonValue.TRUE), message);
        assertGenerationFails(version, JsonGenerator::writeStartObject, JsonGenerator::writeStartObject, message);
        assertGenerationFails(version, JsonGenerator::writeStartObject, JsonGenerator::writeStartArray, message);
        // The key is used by the first value only
        assertGenerationFails(version, g -> g.writeStartObject().writeKey("k").write(1), g -> g.write(2), message);
        assertGenerationFails(version, g -> g.writeStartObject().writeStartArray("k").writeEnd(), g -> g.write(2), message);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testKeyWithoutValueThrowsException(String version) {
        String message = YamlGenerator.MSG_KEY_WITHOUT_VALUE;
        assertGenerationFails(version, g -> g.writeStartObject().writeKey("a"), g -> g.writeKey("b"), message);
        assertGenerationFails(version, g -> g.writeStartObject().writeKey("a"), g -> g.write("b", 1), message);
        assertGenerationFails(version, g -> g.writeStartObject().writeKey("a"), JsonGenerator::writeEnd, message);
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testEachRootValueIsADocument(String version) {
        // snakeyaml also ends a document with "..." after a plain scalar
        assertEquals("1\n--- 2\n", generate(version, g -> g.write(1).write(2)).replace("...\n", ""));
        assertEquals("- 1\n---\n\"k\": \"v\"\n--- null\n", generate(version, g -> g
                .writeStartArray().write(1).writeEnd()
                .writeStartObject().write("k", "v").writeEnd()
                .writeNull()).replace("...\n", ""));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testDocumentsReadBack(String version) {
        String yaml = generate(version, g -> g
                .writeStartObject().write("a", 1).writeEnd()
                .writeStartArray().write("x").writeEnd()
                .write("text"));

        try (JsonParser parser = createParser(version, new StringReader(yaml))) {
            assertEquals(List.of(Json.createObjectBuilder().add("a", 1).build(),
                                 Json.createArrayBuilder().add("x").build(),
                                 Json.createValue("text")),
                         parser.getValueStream().collect(Collectors.toList()));
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testCloseWithoutValueWritesNothing(String version) {
        assertEquals("", generate(version, g -> { }));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWriteKeyThenValue(String version) {
        assertEquals("\"a\": 1\n\"b\":\n- true\n\"c\": {}\n", generate(version, g -> g.writeStartObject()
                .writeKey("a").write(1)
                .writeKey("b").writeStartArray().write(true).writeEnd()
                .writeKey("c").writeStartObject().writeEnd()
                .writeEnd()));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testTopLevelScalars(String version) {
        assertEquals("\"hello\"\n", generate(version, g -> g.write("hello")));
        assertEquals("1\n", generate(version, g -> g.write(1)));
        assertEquals("10000000000\n", generate(version, g -> g.write(10_000_000_000L)));
        assertEquals("1.5\n", generate(version, g -> g.write(1.5)));
        assertEquals("1E+3\n", generate(version, g -> g.write(new BigDecimal("1E+3"))));
        assertEquals("12\n", generate(version, g -> g.write(BigInteger.valueOf(12))));
        assertEquals("true\n", generate(version, g -> g.write(true)));
        assertEquals("null\n", generate(version, JsonGenerator::writeNull));
        assertEquals(".inf\n", generate(version, g -> g.write(Double.POSITIVE_INFINITY)));
        assertEquals("false\n", generate(version, g -> g.write(JsonValue.FALSE)));
        assertEquals("\"x\"\n", generate(version, g -> g.write(Json.createValue("x"))));

        for (JsonValue value : new JsonValue[] { Json.createValue("hello"), Json.createValue(42), JsonValue.NULL, JsonValue.TRUE }) {
            String yaml = generate(version, g -> g.write(value));
            assertEquals(value, createReader(version, new java.io.StringReader(yaml)).readValue());
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testLineBreakAndByteOrderMarkCharactersReadBack(String version) {
        String[] strings = { "a\u0085b", "a\u2028b", "a\u2029b", "\u0085a", "\uFEFF", "\uFEFFa", "a\nb\u0085c\n" };
        Object[][] settings = {
            {},
            { Yaml.Settings.DUMP_MINIMIZE_QUOTES, true },
            { Yaml.Settings.DUMP_LITERAL_BLOCK_STYLE, true },
        };

        for (Object[] setting : settings) {
            Map<String, Object> config = new java.util.HashMap<>();
            config.put(Yaml.Settings.YAML_VERSION, version);
            for (int i = 0; i < setting.length; i += 2) {
                config.put((String) setting[i], setting[i + 1]);
            }

            for (String string : strings) {
                JsonValue value = Json.createObjectBuilder().add(string, string).build();
                StringWriter writer = new StringWriter();

                try (JsonGenerator generator = YamlTestHelper.createGenerator(config, writer)) {
                    generator.write(value);
                }

                String yaml = writer.toString();
                assertEquals(value, Yaml.createReaderFactory(config).createReader(new StringReader(yaml)).readValue(), yaml);
            }
        }
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testBigDecimalJsonValueSerializedPlain(String version) {
        StringWriter writer = new StringWriter();
        Map<String, ?> config = Map.ofEntries(
            Map.entry(Yaml.Settings.YAML_VERSION, version),
            Map.entry(Yaml.Settings.DUMP_WRITE_PLAIN_BIGDECIMAL, true));

        try (JsonGenerator generator = createGenerator(config, writer)) {
            generator.write(Json.createObjectBuilder()
                    .add("pi-e19", new BigDecimal("3.141592653589793238E19"))
                    .build());
        }

        assertEquals("\"pi-e19\": 31415926535897932380\n", writer.toString());
    }
}
