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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

import jakarta.json.JsonException;
import jakarta.json.JsonNumber;
import jakarta.json.JsonString;
import jakarta.json.JsonValue;
import jakarta.json.stream.JsonGenerationException;
import jakarta.json.stream.JsonGenerator;

abstract class YamlGenerator<E, S> implements JsonGenerator {

    enum ContextType {
        ARRAY,
        OBJECT
    }

    enum EventType {
        STREAM_START,
        STREAM_END,
        DOCUMENT_START,
        DOCUMENT_END,
        MAPPING_START,
        MAPPING_END,
        SEQUENCE_START,
        SEQUENCE_END
    }

    enum StyleType {
        PLAIN,
        LITERAL,
        FOLDED,
        SINGLE_QUOTED,
        DOUBLE_QUOTED
    }

    interface EventEmitter<E> {
        void emit(E event) throws IOException;
    }

    interface IOOperation {
        void execute() throws IOException;
    }

    static final String VALUE = "value";
    static final String FALSE = "false";
    static final String TRUE = "true";

    protected final Map<String, Object> properties;
    protected final Map<StyleType, S> styleTypes;
    protected final Writer writer;

    static final String MSG_VALUE_WITHOUT_KEY = "Value in object context must be preceded by a key";
    static final String MSG_KEY_WITHOUT_VALUE = "Key in object context must be followed by a value";
    static final String MSG_UNPAIRED_SURROGATE = "String contains an unpaired surrogate character at index %d";

    private final Deque<ContextType> context = new ArrayDeque<>();
    /**
     * True after a key is written in the current object, until its value is
     * started.
     */
    private boolean keyPending;
    /**
     * True after the YAML stream is started by the first root value, until it is
     * ended by {@link #close()}.
     */
    private boolean streamStarted;
    private final boolean minimizeQuotes;
    private final boolean quoteNumericStrings;
    private final boolean literalBlockStyle;
    private final boolean writePlainBigDecimal;
    private final Yaml.UnpairedSurrogates unpairedSurrogates;
    private final StringQuotingChecker quoteChecker;

    YamlGenerator(Map<String, Object> properties, Map<StyleType, S> styleTypes, Writer writer) {
        this.properties = properties;
        this.styleTypes = styleTypes;
        this.writer = writer;
        this.minimizeQuotes = parse(properties, Yaml.Settings.DUMP_MINIMIZE_QUOTES, FALSE);
        this.quoteNumericStrings = parse(properties, Yaml.Settings.DUMP_QUOTE_NUMERIC_STRINGS, TRUE);
        this.literalBlockStyle = parse(properties, Yaml.Settings.DUMP_LITERAL_BLOCK_STYLE, FALSE);
        this.writePlainBigDecimal = parse(properties, Yaml.Settings.DUMP_WRITE_PLAIN_BIGDECIMAL, FALSE);
        this.unpairedSurrogates = (Yaml.UnpairedSurrogates) properties.get(Yaml.Settings.DUMP_UNPAIRED_SURROGATES);
        this.quoteChecker = new StringQuotingChecker(quoteNumericStrings,
                Yaml.Versions.V1_1.equals(properties.get(Yaml.Settings.YAML_VERSION)));
    }

    static boolean parse(Map<String, Object> properties, String key, String defaultValue) {
        Object value = properties.getOrDefault(key, defaultValue);
        return Boolean.parseBoolean(String.valueOf(value));
    }

    protected abstract E getEvent(EventType type);
    protected abstract void emitEvent(E event) throws IOException;
    protected abstract E buildScalarEvent(String scalarValue, S style);

    /**
     * Check that a value (scalar, array or object) may be written in the
     * current context, and start a document for each root value.
     */
    void beforeValue() {
        if (context.isEmpty()) {
            if (!streamStarted) {
                emit(getEvent(EventType.STREAM_START));
                streamStarted = true;
            }
            emit(getEvent(EventType.DOCUMENT_START));
        } else if (context.peekFirst() == ContextType.OBJECT) {
            if (!keyPending) {
                throw new JsonGenerationException(MSG_VALUE_WITHOUT_KEY);
            }
            keyPending = false;
        }
    }

    /**
     * End the document when the value just completed is the root value.
     */
    void afterValue() {
        if (context.isEmpty()) {
            emit(getEvent(EventType.DOCUMENT_END));
        }
    }

    JsonGenerator writeScalar(Object value) {
        beforeValue();
        emitScalar(value);
        afterValue();
        return this;
    }

    JsonGenerator writeScalar(String value) {
        final String checkedValue = checkSurrogates(value);
        beforeValue();
        emitScalar(checkedValue);
        afterValue();
        return this;
    }

    void assertObjectContext() {
        if (context.isEmpty() || context.peekFirst() != ContextType.OBJECT) {
            throw new JsonGenerationException("Not in object context");
        }
    }

    void emit(E event) {
        try {
            emitEvent(event);
        } catch (IOException e) {
            throw new JsonException("IOException while emitting YAML", e);
        }
    }

    void emitScalar(Object value) {
        emitScalar(value, true, null);
    }

    void emitScalar(String value) {
        emitScalar(value, false, quoteChecker::needToQuoteValue);
    }

    void emitScalar(Object value, boolean forcePlain, Predicate<String> quoteCheck) {
        final String scalarValue = String.valueOf(value);
        final StyleType style = forcePlain ? StyleType.PLAIN : chooseStyle(scalarValue, quoteCheck);
        emit(buildScalarEvent(scalarValue, styleTypes.get(style)));
    }

    /**
     * Reject, or replace with U+FFFD, the unpaired surrogates of a string, as set
     * by {@link Yaml.Settings#DUMP_UNPAIRED_SURROGATES}. The snakeyaml emitters do
     * not write them reliably: a high surrogate followed by a character that is
     * not a low surrogate is combined with it into another character.
     */
    String checkSurrogates(String value) {
        if (unpairedSurrogates == Yaml.UnpairedSurrogates.IGNORE) {
            return value;
        }

        final int index = indexOfUnpairedSurrogate(value);

        if (index < 0) {
            return value;
        }
        if (unpairedSurrogates == Yaml.UnpairedSurrogates.REJECT) {
            throw new JsonGenerationException(String.format(MSG_UNPAIRED_SURROGATE, index));
        }

        // String.codePoints() gives an unpaired surrogate as a code point of its own
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints().forEach(c -> result.appendCodePoint(isSurrogate(c) ? '\uFFFD' : c));
        return result.toString();
    }

    static int indexOfUnpairedSurrogate(String value) {
        int index = 0;

        while (index < value.length()) {
            // A surrogate pair is one code point; an unpaired surrogate is returned as it is
            final int c = value.codePointAt(index);

            if (isSurrogate(c)) {
                return index;
            }

            index += Character.charCount(c);
        }

        return -1;
    }

    static boolean isSurrogate(int codePoint) {
        return codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE;
    }

    StyleType chooseStyle(String value, Predicate<String> quoteCheck) {
        final boolean multiline = value.indexOf('\n') >= 0;

        if (StringQuotingChecker.needsEscapes(value)) {
            return StyleType.DOUBLE_QUOTED;
        }
        if (minimizeQuotes) {
            if (multiline) {
                return StyleType.LITERAL;
            }
            // Preserve quotes for keywords, indicators, and numeric strings (if configured)
            return quoteCheck.test(value) ? StyleType.DOUBLE_QUOTED : StyleType.PLAIN;
        }
        return literalBlockStyle && multiline ? StyleType.LITERAL : StyleType.DOUBLE_QUOTED;
    }

    protected static void execute(String name, IOOperation operation) {
        try {
            operation.execute();
        } catch (IOException e) {
            throw new JsonException("IOException " + name, e);
        } catch (UncheckedIOException e) {
            throw new JsonException("IOException " + name, e.getCause());
        }
    }

    @Override
    public JsonGenerator writeStartObject() {
        beforeValue();
        context.push(ContextType.OBJECT);
        emit(getEvent(EventType.MAPPING_START));
        return this;
    }

    @Override
    public JsonGenerator writeStartObject(String name) {
        writeKey(name);
        return writeStartObject();
    }

    @Override
    public JsonGenerator writeKey(String name) {
        Objects.requireNonNull(name, "name");
        assertObjectContext();

        if (keyPending) {
            throw new JsonGenerationException(MSG_KEY_WITHOUT_VALUE);
        }

        emitScalar(checkSurrogates(name), false, quoteChecker::needToQuoteName);
        keyPending = true;
        return this;
    }

    @Override
    public JsonGenerator writeStartArray() {
        beforeValue();
        context.push(ContextType.ARRAY);
        emit(getEvent(EventType.SEQUENCE_START));
        return this;
    }

    @Override
    public JsonGenerator writeStartArray(String name) {
        writeKey(name);
        return writeStartArray();
    }

    /**
     * Write a non-finite number with its YAML text, such as {@code +.Inf}, when
     * the text is a YAML value for the same number, so that it reads back equal.
     * Otherwise write the canonical text of the number.
     */
    void writeNonFiniteNumber(NonFiniteNumber value) {
        final String text = value.getString();
        final double number = value.doubleValue();
        final boolean textMatches;

        if (Double.isNaN(number)) {
            textMatches = BaseYamlParser.VALUES_NAN.contains(text);
        } else {
            textMatches = Double.isInfinite(number)
                    && BaseYamlParser.VALUES_INFINITY.contains(text)
                    && (text.charAt(0) == '-') == (number < 0);
        }

        if (textMatches) {
            writeScalar((Object) text);
        } else {
            write(number);
        }
    }

    @Override
    public JsonGenerator write(String name, JsonValue value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, String value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, BigInteger value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, BigDecimal value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, int value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, long value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, double value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator write(String name, boolean value) {
        writeKey(name);
        return write(value);
    }

    @Override
    public JsonGenerator writeNull(String name) {
        writeKey(name);
        return writeNull();
    }

    @Override
    public JsonGenerator writeEnd() {
        if (this.context.isEmpty()) {
            throw new JsonGenerationException("Not in array or object context");
        }

        if (keyPending) {
            throw new JsonGenerationException(MSG_KEY_WITHOUT_VALUE);
        }

        ContextType contextType = this.context.pop();

        if (contextType == ContextType.OBJECT) {
            emit(getEvent(EventType.MAPPING_END));
        } else {
            emit(getEvent(EventType.SEQUENCE_END));
        }

        afterValue();
        return this;
    }

    @Override
    public JsonGenerator write(JsonValue value) {
        Objects.requireNonNull(value, VALUE);

        switch (value.getValueType()) {
        case TRUE:
            write(true);
            break;

        case FALSE:
            write(false);
            break;

        case NUMBER:
            write(((JsonNumber) value).bigDecimalValue());
            break;

        case STRING:
            if (value instanceof NonFiniteNumber) {
                writeNonFiniteNumber((NonFiniteNumber) value);
            } else {
                write(((JsonString) value).getString());
            }
            break;

        case ARRAY:
            writeStartArray();
            for (JsonValue entry : value.asJsonArray()) {
                write(entry);
            }
            writeEnd();
            break;

        case OBJECT:
            writeStartObject();
            for (Map.Entry<String, JsonValue> entry : value.asJsonObject().entrySet()) {
                write(entry.getKey(), entry.getValue());
            }
            writeEnd();
            break;

        case NULL:
        default:
            writeNull();
            break;
        }

        return this;
    }

    @Override
    public JsonGenerator write(String value) {
        Objects.requireNonNull(value, VALUE);
        return writeScalar(value);
    }

    @Override
    public JsonGenerator write(BigDecimal value) {
        Objects.requireNonNull(value, VALUE);
        Object stringValue = writePlainBigDecimal ? value.toPlainString() : value.toString();
        return writeScalar(stringValue);
    }

    @Override
    public JsonGenerator write(BigInteger value) {
        Objects.requireNonNull(value, VALUE);
        return writeScalar(value);
    }

    @Override
    public JsonGenerator write(int value) {
        return writeScalar(value);
    }

    @Override
    public JsonGenerator write(long value) {
        return writeScalar(value);
    }

    @Override
    public JsonGenerator write(double value) {
        if (Double.POSITIVE_INFINITY == value) {
            return writeScalar((Object) YamlNumbers.CANONICAL_POSITIVE_INFINITY);
        } else if (Double.NEGATIVE_INFINITY == value) {
            return writeScalar((Object) YamlNumbers.CANONICAL_NEGATIVE_INFINITY);
        } else if (Double.isNaN(value)) {
            return writeScalar((Object) YamlNumbers.CANONICAL_NAN);
        }

        return writeScalar(value);
    }

    @Override
    public JsonGenerator write(boolean value) {
        return writeScalar(value);
    }

    @Override
    public JsonGenerator writeNull() {
        return writeScalar((Object) null);
    }

    @Override
    public void close() {
        if (streamStarted && context.isEmpty()) {
            emit(getEvent(EventType.STREAM_END));
            streamStarted = false;
        }

        execute("closing YAML output", () -> {
            flush();
            writer.close();
        });

        if (!context.isEmpty()) {
            throw new JsonGenerationException("Output YAML is incomplete");
        }
    }

    @Override
    public void flush() {
        execute("flushing YAML writer", writer::flush);
    }

}
