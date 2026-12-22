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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.Map;

import jakarta.json.JsonValue;
import jakarta.json.stream.JsonGenerator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

@DisabledIfSystemProperty(named = Yaml.Settings.YAML_VERSION, matches = "NONE")
class YamlSettingsTest {

    static final String LOADER_OPTIONS = "org.yaml.snakeyaml.LoaderOptions";
    static final String LOAD_SETTINGS = "org.snakeyaml.engine.v2.api.LoadSettings";
    static final String DUMPER_OPTIONS = "org.yaml.snakeyaml.DumperOptions";
    static final String DUMP_SETTINGS = "org.snakeyaml.engine.v2.api.DumpSettings";

    static Map<String, Object> config(String version, Object... settings) {
        Map<String, Object> config = new HashMap<>();
        if (version != null) {
            config.put(Yaml.Settings.YAML_VERSION, version);
        }
        for (int i = 0; i < settings.length; i += 2) {
            config.put((String) settings[i], settings[i + 1]);
        }
        return config;
    }

    static JsonValue read(Map<String, Object> config, String yaml) {
        return Yaml.createReaderFactory(config).createReader(new StringReader(yaml)).readValue();
    }

    static String message(String key, String expectedType) {
        return String.format(InvalidConfigException.MSG_INVALID_CONFIG, key, expectedType, String.class.getName());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testUnprefixedAliasLimitAccepted(String version) {
        String yaml = "a: &a [1, 2, 3, 4, 5, 6, 7, 8]\nb: [*a, *a]\n"; // 20 events from aliases
        String legacyKey = YamlParserFactory.LEGACY_MAX_ALIAS_EXPANSION_SIZE;

        assertThrows(jakarta.json.stream.JsonParsingException.class, () -> read(config(version, legacyKey, 10L), yaml));
        assertEquals(2, read(config(version, legacyKey, "20"), yaml).asJsonObject().getJsonArray("b").size());
        // The prefixed name takes precedence
        assertEquals(2, read(config(version, legacyKey, 10L, Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 20L), yaml)
                .asJsonObject().getJsonArray("b").size());
        assertThrows(jakarta.json.stream.JsonParsingException.class,
                () -> read(config(version, legacyKey, 20L, Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE, 10L), yaml));
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWrongLoadConfigType(String version) {
        Map<String, Object> config = config(version, Yaml.Settings.LOAD_CONFIG, "wrong");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Yaml.createParserFactory(config));
        String expectedType = Yaml.Versions.V1_2.equals(version) ? LOAD_SETTINGS : LOADER_OPTIONS;
        assertEquals(message(Yaml.Settings.LOAD_CONFIG, expectedType), e.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testWrongDumpConfigType(String version) {
        Map<String, Object> config = config(version, Yaml.Settings.DUMP_CONFIG, "wrong");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Yaml.createGeneratorFactory(config));
        String expectedType = Yaml.Versions.V1_2.equals(version) ? DUMP_SETTINGS : DUMPER_OPTIONS;
        assertEquals(message(Yaml.Settings.DUMP_CONFIG, expectedType), e.getMessage());
    }

    @Test
    void testWrongConfigTypeWithDetectedVersion() {
        Map<String, Object> loadConfig = config(null, Yaml.Settings.LOAD_CONFIG, "wrong");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Yaml.createParserFactory(loadConfig));
        assertEquals(message(Yaml.Settings.LOAD_CONFIG, LOADER_OPTIONS + " or " + LOAD_SETTINGS), e.getMessage());

        Map<String, Object> dumpConfig = config(null, Yaml.Settings.DUMP_CONFIG, "wrong");
        e = assertThrows(IllegalArgumentException.class, () -> Yaml.createGeneratorFactory(dumpConfig));
        assertEquals(message(Yaml.Settings.DUMP_CONFIG, DUMPER_OPTIONS + " or " + DUMP_SETTINGS), e.getMessage());
    }

    @ParameterizedTest
    @MethodSource(VERSIONS_SOURCE)
    void testConfigTypeSelectsDetectedVersion(String version) {
        // Without YAML_VERSION, the provider is the one that accepts the type of the configuration object
        boolean engine = Yaml.Versions.V1_2.equals(version);
        Object loadConfig = engine
                ? org.snakeyaml.engine.v2.api.LoadSettings.builder().build()
                : new org.yaml.snakeyaml.LoaderOptions();
        Object dumpConfig = engine
                ? org.snakeyaml.engine.v2.api.DumpSettings.builder().build()
                : new org.yaml.snakeyaml.DumperOptions();

        assertEquals(1, read(config(null, Yaml.Settings.LOAD_CONFIG, loadConfig), "[1]").asJsonArray().getInt(0));

        StringWriter writer = new StringWriter();
        try (JsonGenerator generator = Yaml.createGeneratorFactory(config(null, Yaml.Settings.DUMP_CONFIG, dumpConfig)).createGenerator(writer)) {
            generator.writeStartArray().write(1).writeEnd();
        }
        assertEquals("- 1\n", writer.toString());
    }
}
