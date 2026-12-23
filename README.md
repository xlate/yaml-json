# yaml-json : JSON API for YAML
[![build](https://github.com/xlate/yaml-json/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/xlate/yaml-json/actions/workflows/build.yml) [![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=xlate_yaml-json&metric=alert_status)](https://sonarcloud.io/dashboard?id=xlate_yaml-json) [![Maven Central](https://img.shields.io/maven-central/v/io.xlate/yaml-json)](https://search.maven.org/artifact/io.xlate/yaml-json) [![javadoc](https://javadoc.io/badge2/io.xlate/yaml-json/javadoc.svg)](https://javadoc.io/doc/io.xlate/yaml-json)

Read and write YAML in Java using the Jakarta JSON Processing API (JSON-P), on JDK 11 or later.

yaml-json implements `JsonParser`, `JsonReader`, `JsonGenerator` and `JsonWriter` on top of
[snakeyaml](https://bitbucket.org/snakeyaml/snakeyaml) (YAML 1.1) or
[snakeyaml-engine](https://bitbucket.org/snakeyaml/snakeyaml-engine) (YAML 1.2), so code written for JSON-P can
read and write YAML.

# Installation

Add yaml-json and **one** of the two YAML libraries:

```xml
<dependency>
  <groupId>io.xlate</groupId>
  <artifactId>yaml-json</artifactId>
  <version>${version.yaml-json}</version>
</dependency>

<!-- YAML 1.2 -->
<dependency>
  <groupId>org.snakeyaml</groupId>
  <artifactId>snakeyaml-engine</artifactId>
  <version>${version.snakeyaml-engine}</version>
</dependency>

<!-- or YAML 1.1 -->
<dependency>
  <groupId>org.yaml</groupId>
  <artifactId>snakeyaml</artifactId>
  <version>${version.snakeyaml}</version>
</dependency>
```

A JSON-P implementation, such as [Parsson](https://github.com/eclipse-ee4j/parsson), must also be present: yaml-json
uses it to build `JsonObject`, `JsonArray` and other values.

yaml-json uses the Jakarta JSON API (module `jakarta.json`). For the legacy Java EE API (`javax.json`, module
`java.json`), add `<classifier>legacy</classifier>` to the yaml-json dependency.

## Java modules (JPMS)

```java
module your.module {
    requires io.xlate.yamljson;

    // The YAML library you chose, unless it is added with the --add-modules java option
    requires org.snakeyaml.engine.v2; // or: requires org.yaml.snakeyaml;
}
```

# Usage

All entry points are static methods of `io.xlate.yamljson.Yaml`.

### Read a document

```java
try (JsonReader reader = Yaml.createReader(new StringReader("name: yaml-json\ntags: [yaml, json]\n"))) {
    JsonObject object = reader.readObject();
    object.getString("name");      // "yaml-json"
    object.getJsonArray("tags");   // ["yaml","json"]
}
```

### Stream events

```java
try (JsonParser parser = Yaml.createParser(reader)) {
    while (parser.hasNext()) {
        JsonParser.Event event = parser.next();
        // START_OBJECT, KEY_NAME, VALUE_STRING, ...
    }
}
```

### Write a document

```java
StringWriter out = new StringWriter();

try (JsonWriter writer = Yaml.createWriter(out)) {
    writer.writeObject(Json.createObjectBuilder().add("name", "yaml-json").build());
}
// out: "name": "yaml-json"
```

Use `Yaml.createGenerator(Writer)` to write events one at a time.

`JsonGenerator.write(double)` writes NaN and infinity as `.nan`, `.inf` and `-.inf`, the YAML values for them, where
JSON-P implementations throw a `NumberFormatException`. They are read back as strings (see [Scalar types](#scalar-types)),
and a `NonFiniteNumber` read from YAML is written back as a number.
When writing to an `OutputStream`, a character that the charset cannot encode is an error (a `JsonException`), not
replaced with `?`. YAML documents are normally UTF-8, UTF-16 or UTF-32.

### Settings

Pass settings to the factory methods. Use the constants of `Yaml.Settings` and `Yaml.Versions`: their values are
not the same as their names.

```java
Map<String, Object> config = Map.of(
        Yaml.Settings.YAML_VERSION, Yaml.Versions.V1_2,
        Yaml.Settings.DUMP_MINIMIZE_QUOTES, true);

JsonGeneratorFactory factory = Yaml.createGeneratorFactory(config);
```

| Setting | Default | Description |
|---|---|---|
| `YAML_VERSION` | the library present | `Versions.V1_1` (snakeyaml) or `Versions.V1_2` (snakeyaml-engine). Required only when both libraries are present. |
| `LOAD_MAX_ALIAS_EXPANSION_SIZE` | 100,000 | Total number of JSON events that the aliases in a stream may expand to. Protects against "billion laughs" documents. |
| `LOAD_MAX_NESTING_DEPTH` | 1,000 | Maximum nesting of arrays and objects, including nesting added by aliases. |
| `LOAD_ALLOW_DUPLICATE_KEYS` | `true` | When `false`, a repeated key in a mapping is a parsing error. Otherwise the last value is used. |
| `LOAD_CONFIG` | | A snakeyaml `LoaderOptions` or snakeyaml-engine `LoadSettings` to read with. |
| `DUMP_CONFIG` | | A snakeyaml `DumperOptions` or snakeyaml-engine `DumpSettings` to write with. |
| `DUMP_MINIMIZE_QUOTES` | `false` | Write strings without quotes when they would not be read back as another type. |
| `DUMP_QUOTE_NUMERIC_STRINGS` | `true` | With `DUMP_MINIMIZE_QUOTES`, still quote strings that look like numbers. |
| `DUMP_LITERAL_BLOCK_STYLE` | `false` | Write strings that contain newlines in literal block style (`\|`). |
| `DUMP_WRITE_PLAIN_BIGDECIMAL` | `false` | Write `BigDecimal` values without scientific notation. |
| `DUMP_UNPAIRED_SURROGATES` | `REJECT` | How to write a string with an unpaired surrogate character: `REJECT` (an error), `REPLACE` (with U+FFFD) or `IGNORE` (unchecked, as before 0.4.0; snakeyaml may write it as another character). |

See the [javadoc](https://javadoc.io/doc/io.xlate/yaml-json) for details.

# How YAML is read as JSON

### Scalar types

Unquoted values are read with the YAML 1.2 Core Schema. `null` and `~` become JSON null, `true` and `false` become
booleans, and integers (including octal `0o17` and hexadecimal `0x1F`) and floats become numbers. Everything else,
and every quoted value, is a string.

JSON has no numbers for infinity and NaN, so `.inf`, `-.inf` and `.nan` are read as strings, with their YAML text as
the value. To tell them apart from quoted strings such as `".inf"`, check the current event with the methods of
`YamlParser` (every parser created by `Yaml` implements it), or check whether a value is a `NonFiniteNumber`:

```java
JsonArray array = Yaml.createReader(new StringReader("[ .inf, \".inf\" ]")).readArray();
array.get(0) instanceof NonFiniteNumber;          // true: ((NonFiniteNumber) array.get(0)).doubleValue() is infinity
array.get(1) instanceof NonFiniteNumber;          // false: a quoted string
array.get(0).equals(array.get(1));                // true: JSON strings with the same text are equal
```

To keep untrusted input from being slow to convert, a number of more than 1,100 characters, or with a scale beyond
±100,000 (such as `1E+200000`), is a parsing error. The generator does not apply these limits, so a `BigDecimal`
outside them can be written but not read back.

When `YAML_VERSION` is explicitly set to `V1_1`, the YAML 1.1 types apply instead, as in snakeyaml:
`yes`/`no`/`on`/`off` are booleans, `0777` is octal, `0b101` is binary, `1_000` is the number 1000 and `190:20:30`
is a base 60 number. Without the setting, the 1.2 Core Schema is used whichever library is present.

### Explicit tags

`!!str` (or the non-specific tag `!`) reads any scalar as a string. `!!null`, `!!bool`, `!!int` and `!!float` read
the value with that type, even when quoted: `!!int "42"` is the number 42. A value that is not valid for its tag,
such as `!!int abc`, is a parsing error, as is a `!!seq` or `!!map` tag on the other kind of node. Other tags, such
as `!!binary`, `!!timestamp` or custom tags, are ignored: the value is read as if it had no tag.

### Anchors, aliases and merge keys

An alias (`*name`) is replaced by a copy of its anchored node (`&name`). A merge key (`<<: *base` or
`<<: [*a, *b]`) copies the entries of the referenced mappings, and keys written in the mapping itself take
precedence. Use `!!str <<` for a key that is the literal text `<<`.

### Multiple documents

A `JsonParser` returns the root value of each document in turn, so `JsonParser.getValueStream()` reads them all. An
empty document is read as `null`, and anchors are local to their document. A `JsonReader` reads a single document
and throws a `JsonParsingException` when the input contains more. A `JsonGenerator` writes each root value as a new
document.

### Not supported

- Mapping keys that are sequences or mappings (`? [a, b] : value`). JSON keys are strings, so these are a parsing
  error.
- Comments are neither read nor written.
