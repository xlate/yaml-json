# yaml-json : JSON API for YAML
![build](https://github.com/xlate/yaml-json/workflows/build/badge.svg?branch=main) [![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=xlate_yaml-json&metric=alert_status)](https://sonarcloud.io/dashboard?id=xlate_yaml-json) [![Maven Central](https://img.shields.io/maven-central/v/io.xlate/yaml-json)](https://search.maven.org/artifact/io.xlate/yaml-json) [![javadoc](https://javadoc.io/badge2/io.xlate/yaml-json/javadoc.svg)](https://javadoc.io/doc/io.xlate/yaml-json)

Read and write YAML in Java using the Jakarta JSON API (JDK 11+)

# Basic Usage

```java
Reader reader = ...;

try (JsonParser parser = Yaml.createParser(reader)) {
    // Read YAML via the JsonParser
}
```

module-info.java:

```java
module your.module {

    // ...
    requires io.xlate.yamljson;

    // One of the following (if not using the --add-modules java option)
    requires org.snakeyaml.engine.v2;
    requires org.yaml.snakeyaml;

}
```

# Versions
This library is built for multiple combinations of JSON API and Yaml versions.

## Supported JSON API Dependencies
Pick one of the two listed by choosing a dependency.
### Jakarta JSON (module `jakarta.json`):
  ```xml
  <dependency>
    <groupId>io.xlate</groupId>
    <artifactId>yaml-json</artifactId>
    <version>${version.yaml-json.current}</version>
  </dependency>
  ```
### Legacy Java EE JSON (module `java.json`):
  ```xml
  <dependency>
    <groupId>io.xlate</groupId>
    <artifactId>yaml-json</artifactId>
    <version>${version.yaml-json.current}</version>
    <classifier>legacy</classifier>
  </dependency>
  ```

## Supported YAML Services
Placing one of the two supported YAML libraries on the class/module path will enable that library within `yaml-json`.
Note, when using JPMS modules, you must also add the module via the `java` command or your application's `module-info.java` file.

If *both* libraries are present in your application, you can specify which to use by creating one of the factories in the
`io.xlate.yamljson.Yaml` class and passing a configuration property with key `io.xlate.yamljson.Yaml.Settings.YAML_VERSION`
and one of the values `io.xlate.yamljson.Yaml.Versions.V1_1` or `io.xlate.yamljson.Yaml.Versions.V1_2`. Note, the values
specified here are the names of constants, NOT the values themselves.

Unquoted values are read with the YAML 1.2 Core Schema unless `YAML_VERSION` is explicitly set to `V1_1`. Then the
YAML 1.1 types apply, as in snakeyaml: for example `yes`/`no`/`on`/`off` are booleans, `0777` is octal and `1_000` is
the number 1000.

Explicit tags of the YAML types are applied: `!!str` (or the non-specific `!`) reads any scalar as a string, and
`!!null`, `!!bool`, `!!int` and `!!float` read the value with that type, even when quoted (`!!int "42"` is the
number 42). A value that is not valid for its tag, such as `!!int abc`, is a parsing error, as is a `!!seq` or
`!!map` tag on the other kind of node. Other tags, such as `!!binary`, `!!timestamp` or custom tags, are ignored:
the value is read as if it had no tag.

A YAML stream may contain several documents. A `JsonParser` returns the root value of each document in turn, so
`JsonParser.getValueStream()` reads them all, and an empty document is read as `null`. A `JsonReader` reads a single
document and throws a `JsonParsingException` when the input contains more. A `JsonGenerator` writes each root value
as a new document.

### SnakeYaml (YAML 1.1):
  ```xml
  <dependency>
    <groupId>org.yaml</groupId>
    <artifactId>snakeyaml</artifactId>
    <version>${version.snakeyaml}</version>
  </dependency>
  ```
*Note*: If using JPMS, also include `org.yaml.snakeyaml` as required in `module-info` or add to `java` command: `--add-modules=org.yaml.snakeyaml`

### SnakeYaml Engine (YAML 1.2):
  ```xml
  <dependency>
    <groupId>org.snakeyaml</groupId>
    <artifactId>snakeyaml-engine</artifactId>
    <version>${version.snakeyaml-engine}</version>
  </dependency>
  ```
*Note*: If using JPMS, also include `org.snakeyaml.engine.v2` as required in `module-info` or add to `java` command: `--add-modules=org.snakeyaml.engine.v2`

