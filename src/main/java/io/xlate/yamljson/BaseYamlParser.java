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
import java.io.Reader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonException;
import jakarta.json.JsonObject;
import jakarta.json.JsonObjectBuilder;
import jakarta.json.JsonValue;
import jakarta.json.spi.JsonProvider;
import jakarta.json.stream.JsonLocation;
import jakarta.json.stream.JsonParser;
import jakarta.json.stream.JsonParsingException;

abstract class BaseYamlParser<E, M> implements YamlParser {

    enum NumberType {
        INTEGER,
        FLOAT,
        POSITIVE_INFINITY,
        NEGATIVE_INFINITY,
        NAN,
        OCTAL(2, 8), // 2 = skip leading '0o'
        HEXADECIMAL(2, 16), // 2 = skip leading '0x'
        NONE;

        int start;
        int radix;

        NumberType(int start, int radix) {
            this.start = start;
            this.radix = radix;
        }

        NumberType() {
            this(0, 10);
        }
    }

    private static final Logger LOGGER = Logger.getLogger(BaseYamlParser.class.getName());

    static final String MERGE_KEY = "<<";
    static final String STREAM_START = "StreamStart";
    static final String STREAM_END = "StreamEnd";
    static final String DOCUMENT_START = "DocumentStart";
    static final String DOCUMENT_END = "DocumentEnd";
    static final String MAPPING_START = "MappingStart";
    static final String MAPPING_END = "MappingEnd";
    static final String SEQUENCE_START = "SequenceStart";
    static final String SEQUENCE_END = "SequenceEnd";
    static final String SCALAR = "Scalar";
    static final String ALIAS = "Alias";
    static final String COMMENT = "Comment";

    static final List<String> MAPPING_BOUNDARIES = List.of(MAPPING_START, MAPPING_END);
    static final String MSG_EXCEPTION = "Exception reading the YAML stream as JSON";
    static final String MSG_UNEXPECTED = "Unexpected jsonEvent reached parsing YAML: ";
    static final String MSG_INVALID_MERGE_ALIAS = "Unable to expand merge key (<<). Alias '%s' must reference a YAML mapping, but found %s/%s";
    static final String MSG_INVALID_MERGE_VALUE = "Unable to expand merge key (<<). Value must be an alias of a YAML mapping, but found %s";
    static final String MSG_INVALID_MERGE_SEQUENCE = "Unable to expand merge key (<<). A sequence value must contain only aliases of YAML mappings, but found %s";
    static final String MSG_MERGE_SEQUENCE_ANCHOR = "Unable to expand merge key (<<). An anchor on a sequence of merged mappings is not supported";
    static final String MSG_ALIAS_LIMIT = "Alias '%s' expansion exceeds the maximum of %d events";
    static final String MSG_DUPLICATE_KEY = "Duplicate key '%s' in mapping";
    static final String MSG_NESTING_DEPTH = "Nesting depth exceeds the maximum of %d";
    static final String MSG_RECURSIVE_ALIAS = "Alias '%s' refers to an anchor that is not yet complete (recursive alias)";
    static final String MSG_COMPLEX_KEY = "Complex mapping keys are not supported, found %s";
    static final String MSG_NUMBER_SCALE = "Number scale exceeds the maximum of %d";
    static final String MSG_NUMBER_LENGTH = "Number length exceeds the maximum of %d characters";
    static final String MSG_TAGGED_VALUE = "Value '%s' is not valid for tag %s";
    static final String MSG_TAGGED_NODE = "Tag %s is not valid for a %s";

    // Tags of the YAML types (https://yaml.org/type/)
    static final String TAG_PREFIX = "tag:yaml.org,2002:";
    static final String TAG_NON_SPECIFIC = "!";
    static final String TAG_STR = TAG_PREFIX + "str";
    static final String TAG_NULL = TAG_PREFIX + "null";
    static final String TAG_BOOL = TAG_PREFIX + "bool";
    static final String TAG_INT = TAG_PREFIX + "int";
    static final String TAG_FLOAT = TAG_PREFIX + "float";
    static final String TAG_MERGE = TAG_PREFIX + "merge";
    static final String TAG_SEQ = TAG_PREFIX + "seq";
    static final String TAG_MAP = TAG_PREFIX + "map";
    /**
     * Tags whose values are checked and given the tag's type, whatever the style
     * of the scalar.
     */
    static final Set<String> TAGS_TYPED = Set.of(TAG_NULL, TAG_BOOL, TAG_INT, TAG_FLOAT);
    /**
     * Tags of scalar types: not valid for a sequence or mapping.
     */
    static final Set<String> TAGS_SCALAR = Set.of(TAG_STR, TAG_NULL, TAG_BOOL, TAG_INT, TAG_FLOAT, TAG_MERGE,
                                                  TAG_PREFIX + "binary", TAG_PREFIX + "timestamp");

    /**
     * Maximum length of the text of a parsed number. Converting text to a
     * {@link BigDecimal} or {@link BigInteger} takes time quadratic in its length,
     * so very long numbers (e.g. one million digits) take many seconds to parse.
     * Same default as the {@code jakarta.json.stream.maxBigDecimalLength} setting of Parsson.
     */
    static final int MAX_NUMBER_LENGTH = 1100;

    /**
     * Maximum absolute {@link BigDecimal#scale() scale} of a parsed number. Larger
     * values (e.g. {@code 1e99999999}) make operations such as
     * {@link BigDecimal#toBigInteger()} effectively hang.
     */
    static final int MAX_NUMBER_SCALE = 100_000;

    // Support all the values from the Core Schema (https://yaml.org/spec/1.2/spec.html#id2804923)
    static final Set<String> VALUES_NULL = Set.of("null", "Null", "NULL", "~");
    static final Set<String> VALUES_TRUE = Set.of("true", "True", "TRUE");
    static final Set<String> VALUES_FALSE = Set.of("false", "False", "FALSE");
    // @formatter:off
    static final Set<String> VALUES_INFINITY = Set.of(YamlNumbers.CANONICAL_POSITIVE_INFINITY, ".Inf", ".INF", // Positive infinity
                                                      "+.inf", "+.Inf", "+.INF", // Explicit positive infinity
                                                      YamlNumbers.CANONICAL_NEGATIVE_INFINITY, "-.Inf", "-.INF"); // Negative Infinity
    // @formatter:on
    static final Set<String> VALUES_NAN = Set.of(YamlNumbers.CANONICAL_NAN, ".NaN", ".NAN");

    static final BigDecimal UNSET_NUMBER = new BigDecimal(0);
    static final YamlLocation UNKNOWN_LOCATION = new YamlLocation(-1, -1, -1);

    final JsonProvider jsonProvider = JsonProvider.provider();
    final Reader yamlSource;
    final Iterator<E> yamlEvents;
    final Map<String, ?> properties;
    final long maxAliasExpansionSize;
    final int maxNestingDepth;
    final boolean allowDuplicateKeys;
    /**
     * Resolve plain scalars with the YAML 1.1 types rather than the YAML 1.2
     * Core Schema; only when {@link Yaml.Settings#YAML_VERSION} is set to
     * {@link Yaml.Versions#V1_1}.
     */
    final boolean yaml11;

    final Deque<E> yamlEventQueue = new ArrayDeque<>();
    final Deque<Boolean> aliasExpansionQueue = new ArrayDeque<>();
    final Deque<Event> jsonEventQueue = new ArrayDeque<>();
    final Deque<String> valueQueue = new ArrayDeque<>();
    final Deque<NumberType> numberTypeQueue = new ArrayDeque<>();
    final Deque<BigDecimal> numberQueue = new ArrayDeque<>();


    E currentYamlEvent;
    Event currentEvent;
    NumberType currentNumberType;
    String currentValue;
    BigDecimal currentNumber;

    final List<Boolean> valueIsKey = new ArrayList<>();
    final List<Event> eventStack = new ArrayList<>();
    final List<Boolean> mapMerge = new ArrayList<>();
    /**
     * Keys written in each open YAML mapping. The entry for a sequence is null.
     */
    final List<Set<String>> mappingKeys = new ArrayList<>();
    /**
     * For each open YAML mapping with a merge key (<<), the keys that a merge
     * may not add: those written in the mapping and those added by earlier
     * merges. Null for other mappings and for sequences.
     */
    final List<Set<String>> mergeExcludedKeys = new ArrayList<>();
    /**
     * True within a sequence of aliases that is the value of a merge key.
     */
    boolean mergeSequence = false;
    /**
     * YAML events read ahead by {@link #keysAhead(int)}, to be processed before
     * any further events from {@link #yamlEvents}.
     */
    final Deque<E> yamlLookahead = new ArrayDeque<>();
    int depth = -1;
    final Deque<Anchor<E>> anchorStack = new ArrayDeque<>();
    long totalAliasExpansion = 0;
    /**
     * Nesting depth of the JSON events returned by {@link #next()}, including
     * arrays and objects from alias expansions.
     */
    int jsonDepth = 0;

    /**
     * The events recorded for an anchored node. Aliases nested in the node are
     * stored as references to the {@code Anchor} they pointed to when they were
     * read, so a later redefinition of an anchor name does not change them.
     */
    static class Anchor<E> {
        final int startDepth;
        final List<AnchoredEvent<E>> events = new ArrayList<>();
        /**
         * Number of events produced when the anchor is expanded, including the
         * expansion of nested aliases. Saturates at Long.MAX_VALUE.
         */
        long expandedSize = 0;
        boolean complete = false;

        Anchor(int startDepth) {
            this.startDepth = startDepth;
        }

        void add(AnchoredEvent<E> event, long size) {
            events.add(event);
            expandedSize = saturatedAdd(expandedSize, size);
        }

        boolean isMapping() {
            return events.size() > 1
                    && events.get(0) instanceof AnchoredDataEvent
                    && ((AnchoredDataEvent<E>) events.get(0)).jsonEvent == Event.START_OBJECT;
        }

        /**
         * The events to expand: those of the mapping's entries only (without the
         * start/end of the mapping) for a merge (<<), otherwise all.
         */
        List<AnchoredEvent<E>> eventsToExpand(boolean merge) {
            return merge ? events.subList(1, events.size() - 1) : events;
        }

        long sizeToExpand(boolean merge) {
            return merge ? expandedSize - 2 : expandedSize;
        }
    }

    static long saturatedAdd(long a, long b) {
        long r = a + b;
        return r < 0 ? Long.MAX_VALUE : r;
    }

    static class AnchoredEvent<E> {
        final E yamlEvent;

        AnchoredEvent(E yamlEvent) {
            this.yamlEvent = yamlEvent;
        }
    }

    static class AnchoredAliasEvent<E> extends AnchoredEvent<E> {
        final Anchor<E> target;
        final boolean merge;
        /**
         * For a merge, the keys of the target mapping not to merge, because the
         * mapping already has them. Null when not a merge.
         */
        final Set<String> excludedKeys;

        AnchoredAliasEvent(E yamlEvent, Anchor<E> target, boolean merge, Set<String> excludedKeys) {
            super(yamlEvent);
            this.target = target;
            this.merge = merge;
            this.excludedKeys = excludedKeys;
        }
    }

    /**
     * Progress through the events of one anchor during {@link BaseYamlParser#expand}.
     * For a merge, the frame's top level holds the entries of the merged
     * mapping, and entries with an excluded key are skipped.
     */
    static final class ExpansionFrame<E> {
        final Iterator<AnchoredEvent<E>> events;
        /**
         * Keys to skip at the top level of a merged mapping. Null when the frame
         * is not a merge.
         */
        final Set<String> excludedKeys;
        int level = 0;
        boolean skipValue = false;
        int skipLevel = 0;

        ExpansionFrame(List<AnchoredEvent<E>> events, Set<String> excludedKeys) {
            this.events = events.iterator();
            this.excludedKeys = excludedKeys;
        }

        boolean isMergeTopLevel() {
            return excludedKeys != null && level == 0;
        }

        /**
         * The frame to expand an alias found in this frame.
         */
        ExpansionFrame<E> nested(AnchoredAliasEvent<E> aliasEvent) {
            Set<String> excluded = null;

            if (aliasEvent.merge) {
                // A merge within a merged mapping adds entries to the same mapping
                excluded = isMergeTopLevel()
                        ? union(aliasEvent.excludedKeys, excludedKeys)
                        : aliasEvent.excludedKeys;
            }

            return new ExpansionFrame<>(aliasEvent.target.eventsToExpand(aliasEvent.merge), excluded);
        }

        /**
         * Consume the event if it is part of the value of a skipped entry.
         */
        boolean skip(AnchoredEvent<E> event) {
            if (skipLevel > 0) {
                skipLevel += nesting(event);
                return true;
            }
            if (skipValue) {
                skipValue = false;
                skipLevel = nesting(event);
                return true;
            }
            return false;
        }

        /**
         * Consume the event if it is an excluded key, along with its value.
         */
        boolean exclude(AnchoredDataEvent<E> event) {
            if (isMergeTopLevel() && event.jsonEvent == Event.KEY_NAME && excludedKeys.contains(event.value)) {
                skipValue = true;
                return true;
            }
            return false;
        }

        void track(AnchoredDataEvent<E> event) {
            level += nesting(event);
        }

        static int nesting(AnchoredEvent<?> event) {
            if (event instanceof AnchoredDataEvent) {
                switch (((AnchoredDataEvent<?>) event).jsonEvent) {
                case START_ARRAY:
                case START_OBJECT:
                    return 1;
                case END_ARRAY:
                case END_OBJECT:
                    return -1;
                default:
                    break;
                }
            }
            return 0;
        }
    }

    static class AnchoredDataEvent<E> extends AnchoredEvent<E> {
        final Event jsonEvent;
        final String value;
        final NumberType numberType;
        final BigDecimal numberValue;

        AnchoredDataEvent(E yamlEvent, Event jsonEvent, String value, NumberType numberType, BigDecimal numberValue) {
            super(yamlEvent);
            this.jsonEvent = jsonEvent;
            this.value = value;
            this.numberType = numberType;
            this.numberValue = numberValue;
        }
    }

    final Map<String, Anchor<E>> anchors = new HashMap<>();

    BaseYamlParser(Iterator<E> yamlEvents, Reader yamlReader, Map<String, ?> properties) {
        this.yamlEvents = yamlEvents;
        this.yamlSource = yamlReader;
        this.properties = properties;
        this.maxAliasExpansionSize = (Long) properties.get(Yaml.Settings.LOAD_MAX_ALIAS_EXPANSION_SIZE);
        this.maxNestingDepth = (Integer) properties.get(Yaml.Settings.LOAD_MAX_NESTING_DEPTH);
        this.allowDuplicateKeys = (Boolean) properties.get(Yaml.Settings.LOAD_ALLOW_DUPLICATE_KEYS);
        this.yaml11 = Yaml.Versions.V1_1.equals(properties.get(Yaml.Settings.YAML_VERSION));
    }

    void advanceEvent() {
        currentYamlEvent = yamlEventQueue.remove();
        currentEvent = jsonEventQueue.remove();
        currentValue = valueQueue.remove();
        currentNumberType = numberTypeQueue.remove();
        currentNumber = numberQueue.remove();

        if (currentNumberType == NumberType.NONE) {
            currentNumber = null;
        }

        trackJsonDepth();

        boolean aliasExpansion = aliasExpansionQueue.remove();

        if (aliasExpansion) {
            // Events from an alias expansion contain no aliases and are not recorded again
            return;
        }

        String alias = getAlias(currentYamlEvent);

        if (alias == null) {
            addAnchoredEvent(new AnchoredDataEvent<>(currentYamlEvent, currentEvent, currentValue, currentNumberType, currentNumber), 1);
            return;
        }

        Anchor<E> target = anchors.get(alias);
        boolean merge = depth > -1 && Boolean.TRUE.equals(mapMerge.get(depth));
        Set<String> excludedKeys = null;

        if (merge) {
            if (!mergeSequence) {
                // The merge key applies to this alias only
                mapMerge.set(depth, false);
            }
            excludedKeys = currentMergeExcludedKeys();
        }

        if (currentEvent == Event.KEY_NAME) {
            // An alias used as a key is recorded as the key it stands for
            String key = ((AnchoredDataEvent<E>) target.events.get(0)).value;
            addAnchoredEvent(new AnchoredDataEvent<>(currentYamlEvent, Event.KEY_NAME, key, NumberType.NONE, UNSET_NUMBER), 1);
        } else {
            addAnchoredEvent(new AnchoredAliasEvent<>(currentYamlEvent, target, merge, excludedKeys), target.sizeToExpand(merge));
        }

        Event jsonEventOverride = currentEvent == Event.VALUE_NULL ? null : currentEvent;
        List<AnchoredDataEvent<E>> expanded = expand(target, merge, excludedKeys);

        if (merge) {
            addMergedKeys(expanded);
        }

        ListIterator<AnchoredDataEvent<E>> iterator = expanded.listIterator(expanded.size());

        /*
         * Reverse iteration and add each event to the front of the queue.
         **/
        while (iterator.hasPrevious()) {
            enqueue(iterator.previous(), jsonEventOverride);
        }

        if (jsonEventQueue.isEmpty()) {
            // Nothing to merge: the mapping's next key or end is still to be read
            fillQueues();
        }

        advanceEvent();
    }

    void trackJsonDepth() {
        switch (currentEvent) {
        case START_ARRAY:
        case START_OBJECT:
            if (++jsonDepth > maxNestingDepth) {
                throw new JsonParsingException(String.format(MSG_NESTING_DEPTH, maxNestingDepth), getLocation(currentYamlEvent));
            }
            break;
        case END_ARRAY:
        case END_OBJECT:
            jsonDepth--;
            break;
        default:
            break;
        }
    }

    /**
     * Flatten the events of an anchor, replacing nested aliases with the events
     * of the anchors they refer to. Uses an explicit stack rather than recursion
     * so that long chains of aliases do not overflow the call stack.
     * <p>
     * For a merge, only the entries of the mapping are expanded, without those
     * whose key is in {@code excludedKeys}.
     */
    List<AnchoredDataEvent<E>> expand(Anchor<E> anchor, boolean merge, Set<String> excludedKeys) {
        List<AnchoredDataEvent<E>> result = new ArrayList<>();
        Deque<ExpansionFrame<E>> stack = new ArrayDeque<>();
        stack.push(new ExpansionFrame<>(anchor.eventsToExpand(merge), merge ? excludedKeys : null));

        while (!stack.isEmpty()) {
            ExpansionFrame<E> frame = stack.peek();

            if (frame.events.hasNext()) {
                expandEvent(stack, frame, frame.events.next(), result);
            } else {
                stack.pop();
            }
        }

        return result;
    }

    static <E> void expandEvent(Deque<ExpansionFrame<E>> stack, ExpansionFrame<E> frame, AnchoredEvent<E> event, List<AnchoredDataEvent<E>> result) {
        if (frame.skip(event)) {
            return;
        }

        if (event instanceof AnchoredAliasEvent) {
            stack.push(frame.nested((AnchoredAliasEvent<E>) event));
        } else {
            AnchoredDataEvent<E> dataEvent = (AnchoredDataEvent<E>) event;

            if (!frame.exclude(dataEvent)) {
                frame.track(dataEvent);
                result.add(dataEvent);
            }
        }
    }

    static Set<String> union(Set<String> a, Set<String> b) {
        if (b.isEmpty()) {
            return a;
        }
        if (a.isEmpty()) {
            return b;
        }
        Set<String> result = new HashSet<>(a);
        result.addAll(b);
        return result;
    }

    /**
     * The keys that a merge into the current mapping may not add. On the first
     * merge into a mapping, reads ahead to the end of the mapping to find the
     * keys written after the merge key.
     */
    Set<String> currentMergeExcludedKeys() {
        Set<String> excluded = mergeExcludedKeys.get(depth);

        if (excluded == null) {
            excluded = new HashSet<>(mappingKeys.get(depth));
            excluded.addAll(keysAhead(mergeSequence ? 1 : 0));
            mergeExcludedKeys.set(depth, excluded);
        }

        return Set.copyOf(excluded);
    }

    /**
     * Record the keys added by a merge, so that later merges into the same
     * mapping do not replace them.
     */
    void addMergedKeys(List<AnchoredDataEvent<E>> merged) {
        Set<String> excluded = mergeExcludedKeys.get(depth);
        int level = 0;

        for (AnchoredDataEvent<E> event : merged) {
            if (level == 0 && event.jsonEvent == Event.KEY_NAME) {
                excluded.add(event.value);
            }
            level += ExpansionFrame.nesting(event);
        }
    }

    /**
     * Read ahead to the end of the current mapping and return the keys written
     * in it, excluding merge keys. The events read are kept to be processed
     * next.
     *
     * @param initialLevel 1 when reading from within a sequence of merged
     *                     aliases, otherwise 0 (a key is expected next)
     */
    Set<String> keysAhead(int initialLevel) {
        KeyScanner scanner = new KeyScanner(initialLevel);
        List<E> scanned = new ArrayList<>();

        try {
            readYaml(() -> {
                boolean more = true;

                while (more && hasNextYamlEvent()) {
                    E event = nextYamlEvent();
                    scanned.add(event);
                    more = scanner.accept(event);
                }
            });
        } finally {
            for (int i = scanned.size() - 1; i >= 0; i--) {
                yamlLookahead.addFirst(scanned.get(i));
            }
        }

        return scanner.keys;
    }

    /**
     * Collects the keys of a mapping from its YAML events, for
     * {@link BaseYamlParser#keysAhead(int)}.
     */
    final class KeyScanner {
        final Set<String> keys = new HashSet<>();
        /**
         * Anchors defined while scanning: the value of an anchored scalar, or null
         * for an anchored collection (which cannot be used as a key).
         */
        final Map<String, String> scalarAnchors = new HashMap<>();
        int level;
        boolean keyExpected;

        KeyScanner(int initialLevel) {
            this.level = initialLevel;
            this.keyExpected = initialLevel == 0;
        }

        /**
         * Scan an event, returning false at the end of the mapping.
         */
        boolean accept(E event) {
            String eventId = getEventId(event);

            switch (eventId) {
            case MAPPING_START:
            case SEQUENCE_START:
                addAnchor(event, null);
                level++;
                return true;
            case MAPPING_END:
            case SEQUENCE_END:
                return endCollection();
            case SCALAR:
                addAnchor(event, getValue(event));
                node(event, eventId);
                return true;
            case ALIAS:
                node(event, eventId);
                return true;
            default:
                return false; // End of document or stream: invalid YAML, reported when read
            }
        }

        void addAnchor(E event, String scalarValue) {
            String anchor = getAnchor(event);

            if (anchor != null) {
                scalarAnchors.put(anchor, scalarValue);
            }
        }

        boolean endCollection() {
            if (level == 0) {
                return false; // End of the mapping
            }
            if (--level == 0) {
                keyExpected = !keyExpected;
            }
            return true;
        }

        void node(E event, String eventId) {
            if (level == 0) {
                if (keyExpected) {
                    addKey(event, eventId);
                }
                keyExpected = !keyExpected;
            }
        }

        void addKey(E event, String eventId) {
            String key = SCALAR.equals(eventId) ? scalarKey(event) : aliasKey(getAlias(event));

            if (key != null) {
                keys.add(key);
            }
        }

        String scalarKey(E event) {
            String key = getValue(event);
            return isMergeKey(event, key) ? null : key;
        }

        String aliasKey(String alias) {
            if (scalarAnchors.containsKey(alias)) {
                return scalarAnchors.get(alias);
            }

            Anchor<E> target = anchors.get(alias);

            if (target != null && target.events.size() == 1) {
                return ((AnchoredDataEvent<E>) target.events.get(0)).value;
            }

            return null;
        }
    }

    boolean hasNextYamlEvent() {
        return !yamlLookahead.isEmpty() || yamlEvents.hasNext();
    }

    E nextYamlEvent() {
        return yamlLookahead.isEmpty() ? yamlEvents.next() : yamlLookahead.removeFirst();
    }

    void addAnchoredEvent(AnchoredEvent<E> event, long expandedSize) {
        for (Anchor<E> anchor : anchorStack) {
            if (anchor.startDepth <= depth) {
                anchor.add(event, expandedSize);
            }
        }
    }

    BigDecimal parseNumber(NumberType numberType, String text) {
        BigDecimal parsed = null;

        switch (numberType) {
        case OCTAL:
        case INTEGER:
        case HEXADECIMAL:
            parsed = new BigDecimal(new BigInteger(text.substring(numberType.start), numberType.radix));
            break;
        case FLOAT:
            parsed = new BigDecimal(text);
            break;
        default:
            break;
        }

        return parsed;
    }

    BigDecimal numberValue(Event jsonEvent, NumberType numberType, String value, BigDecimal numberValue) {
        if (jsonEvent == Event.VALUE_NUMBER) {
            numberValue = Objects.requireNonNullElseGet(numberValue, () -> parseNumber(numberType, value));
            return Objects.requireNonNullElse(numberValue, UNSET_NUMBER);
        }
        return UNSET_NUMBER;
    }

    void enqueueFirst(E yamlEvent, Boolean aliasExpansion, Event jsonEvent, NumberType numberType, String value, BigDecimal numberValue) {
        yamlEventQueue.addFirst(yamlEvent);
        aliasExpansionQueue.addFirst(aliasExpansion);
        jsonEventQueue.addFirst(jsonEvent);
        numberTypeQueue.addFirst(numberType);
        valueQueue.addFirst(value);
        numberQueue.addFirst(numberValue(jsonEvent, numberType, value, numberValue));
    }

    void enqueue(AnchoredDataEvent<E> dataEvent, Event jsonEventOverride) {
        Event jsonEvent = Objects.requireNonNullElse(jsonEventOverride, dataEvent.jsonEvent);
        enqueueFirst(dataEvent.yamlEvent, Boolean.TRUE, jsonEvent, dataEvent.numberType, dataEvent.value, dataEvent.numberValue);
    }

    void enqueue(E yamlEvent, Event jsonEvent, NumberType numberType, String value, BigDecimal numberValue) {
        yamlEventQueue.addLast(yamlEvent);
        aliasExpansionQueue.addLast(Boolean.FALSE);
        jsonEventQueue.addLast(jsonEvent);
        numberTypeQueue.addLast(numberType);
        valueQueue.addLast(value);
        numberQueue.addLast(numberValue(jsonEvent, numberType, value, numberValue));
    }

    void enqueueString(E yamlEvent, Event jsonEvent, String value) {
        enqueue(yamlEvent, jsonEvent, NumberType.NONE, value, UNSET_NUMBER);
    }

    void enqueueNumber(E yamlEvent, Event jsonEvent, NumberType numberType, String value) {
        assertNumberLength(yamlEvent, value);
        enqueueNumber(yamlEvent, jsonEvent, numberType, value, parseNumber(numberType, value));
    }

    void assertNumberLength(E yamlEvent, String value) {
        if (value.length() > MAX_NUMBER_LENGTH) {
            throw new JsonParsingException(String.format(MSG_NUMBER_LENGTH, MAX_NUMBER_LENGTH), getLocation(yamlEvent));
        }
    }

    void enqueueNumber(E yamlEvent, Event jsonEvent, NumberType numberType, String value, BigDecimal number) {

        if (number != null && Math.abs((long) number.scale()) > MAX_NUMBER_SCALE) {
            throw new JsonParsingException(String.format(MSG_NUMBER_SCALE, MAX_NUMBER_SCALE), getLocation(yamlEvent));
        }

        enqueue(yamlEvent, jsonEvent, numberType, value, number);
    }

    void enqueueConstantOrString(E yamlEvent, String dataText, Set<String> constants, Event constantType) {
        final Event dataEvent = constants.contains(dataText) ? constantType : Event.VALUE_STRING;
        enqueueString(yamlEvent, dataEvent, dataText);
    }

    void enqueueNumberOrString(E yamlEvent, String dataText) {
        if (YamlNumbers.isInteger(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.INTEGER, dataText);
        } else if (YamlNumbers.isFloat(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.FLOAT, dataText);
        } else {
            enqueueString(yamlEvent, Event.VALUE_STRING, dataText);
        }
    }

    void enqueueZeroPrefixedValue(E yamlEvent, String dataText) {
        if (YamlNumbers.isOctal(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.OCTAL, dataText);
        } else if (YamlNumbers.isHexadecimal(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.HEXADECIMAL, dataText);
        } else {
            enqueueNumberOrString(yamlEvent, dataText);
        }
    }

    void enqueueDotPrefixedValue(E yamlEvent, String dataText) {
        if (VALUES_INFINITY.contains(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_STRING, NumberType.POSITIVE_INFINITY, dataText);
        } else if (VALUES_NAN.contains(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_STRING, NumberType.NAN, dataText);
        } else if (YamlNumbers.isFloat(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.FLOAT, dataText);
        } else {
            enqueueString(yamlEvent, Event.VALUE_STRING, dataText);
        }
    }

    void enqueuePlusPrefixedValue(E yamlEvent, String dataText) {
        if (VALUES_INFINITY.contains(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_STRING, NumberType.POSITIVE_INFINITY, dataText);
        } else {
            enqueueNumberOrString(yamlEvent, dataText);
        }
    }

    void enqueueMinusPrefixedValue(E yamlEvent, String dataText) {
        if (VALUES_INFINITY.contains(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_STRING, NumberType.NEGATIVE_INFINITY, dataText);
        } else {
            enqueueNumberOrString(yamlEvent, dataText);
        }
    }

    /**
     * Enqueue a plain scalar with the type given by the YAML 1.1 types.
     */
    void enqueueYaml11DataElement(E yamlEvent, final String dataText) {
        if (Yaml11Scalars.VALUES_TRUE.contains(dataText)) {
            enqueueString(yamlEvent, Event.VALUE_TRUE, dataText);
        } else if (Yaml11Scalars.VALUES_FALSE.contains(dataText)) {
            enqueueString(yamlEvent, Event.VALUE_FALSE, dataText);
        } else if (VALUES_NULL.contains(dataText)) {
            enqueueString(yamlEvent, Event.VALUE_NULL, dataText);
        } else if (Yaml11Scalars.isInteger(dataText)) {
            assertNumberLength(yamlEvent, dataText);
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.INTEGER, dataText, Yaml11Scalars.parseInteger(dataText));
        } else if (Yaml11Scalars.isFloat(dataText)) {
            assertNumberLength(yamlEvent, dataText);
            enqueueNumber(yamlEvent, Event.VALUE_NUMBER, NumberType.FLOAT, dataText, Yaml11Scalars.parseFloat(dataText));
        } else if (VALUES_INFINITY.contains(dataText)) {
            NumberType type = dataText.startsWith("-") ? NumberType.NEGATIVE_INFINITY : NumberType.POSITIVE_INFINITY;
            enqueueNumber(yamlEvent, Event.VALUE_STRING, type, dataText);
        } else if (VALUES_NAN.contains(dataText)) {
            enqueueNumber(yamlEvent, Event.VALUE_STRING, NumberType.NAN, dataText);
        } else {
            enqueueString(yamlEvent, Event.VALUE_STRING, dataText);
        }
    }

    void enqueueDataElement(E yamlEvent, final String dataText) {
        if (yaml11) {
            enqueueYaml11DataElement(yamlEvent, dataText);
            return;
        }

        switch (dataText.charAt(0)) {
        case 'n':
        case 'N':
        case '~':
            enqueueConstantOrString(yamlEvent, dataText, VALUES_NULL, Event.VALUE_NULL);
            break;

        case 't':
        case 'T':
            enqueueConstantOrString(yamlEvent, dataText, VALUES_TRUE, Event.VALUE_TRUE);
            break;

        case 'f':
        case 'F':
            enqueueConstantOrString(yamlEvent, dataText, VALUES_FALSE, Event.VALUE_FALSE);
            break;

        case '0':
            enqueueZeroPrefixedValue(yamlEvent, dataText);
            break;

        case '1':
        case '2':
        case '3':
        case '4':
        case '5':
        case '6':
        case '7':
        case '8':
        case '9':
            enqueueNumberOrString(yamlEvent, dataText);
            break;

        case '.':
            enqueueDotPrefixedValue(yamlEvent, dataText);
            break;

        case '+':
            enqueuePlusPrefixedValue(yamlEvent, dataText);
            break;

        case '-':
            enqueueMinusPrefixedValue(yamlEvent, dataText);
            break;

        default:
            enqueueString(yamlEvent, Event.VALUE_STRING, dataText);
            break;
        }
    }

    /**
     * Whether a key is a merge key: {@code <<} either plain (unquoted) without a
     * tag, or with the tag {@code !!merge}.
     */
    boolean isMergeKey(E yamlEvent, String key) {
        if (!MERGE_KEY.equals(key)) {
            return false;
        }
        String tag = getTag(yamlEvent);
        return tag == null ? isPlain(yamlEvent) : TAG_MERGE.equals(tag);
    }

    static String displayTag(String tag) {
        return tag.startsWith(TAG_PREFIX) ? "!!" + tag.substring(TAG_PREFIX.length()) : tag;
    }

    /**
     * Enqueue a scalar with one of {@link #TAGS_TYPED}. The value is resolved as
     * a plain scalar and must have the type of the tag.
     */
    void enqueueTypedValue(E yamlEvent, String tag, String dataText) {
        if (dataText.isEmpty()) {
            enqueue(yamlEvent, Event.VALUE_NULL, NumberType.NONE, "", UNSET_NUMBER);
        } else {
            enqueueDataElement(yamlEvent, dataText);
        }

        if (!hasTaggedType(tag, jsonEventQueue.peekLast(), numberTypeQueue.peekLast())) {
            throw new JsonParsingException(String.format(MSG_TAGGED_VALUE, dataText, displayTag(tag)), getLocation(yamlEvent));
        }
    }

    static boolean hasTaggedType(String tag, Event jsonEvent, NumberType numberType) {
        switch (tag) {
        case TAG_NULL:
            return jsonEvent == Event.VALUE_NULL;
        case TAG_BOOL:
            return jsonEvent == Event.VALUE_TRUE || jsonEvent == Event.VALUE_FALSE;
        case TAG_INT:
            return jsonEvent == Event.VALUE_NUMBER && numberType != NumberType.FLOAT;
        default: // TAG_FLOAT: an integer is also a valid float
            return jsonEvent == Event.VALUE_NUMBER || numberType != NumberType.NONE;
        }
    }

    boolean enqueueDataElement(E yamlEvent, Boolean needKeyName) {
        final String dataText = getValue(yamlEvent);
        final String tag = getTag(yamlEvent);

        if (Boolean.TRUE.equals(needKeyName)) {
            if (isMergeKey(yamlEvent, dataText)) {
                mapMerge.set(depth, true);
                return false;
            }
            addKey(yamlEvent, dataText);
            enqueueString(yamlEvent, Event.KEY_NAME, dataText);
        } else if (tag != null && TAGS_TYPED.contains(tag)) {
            enqueueTypedValue(yamlEvent, tag, dataText);
        } else if (TAG_MERGE.equals(tag) || TAG_SEQ.equals(tag) || TAG_MAP.equals(tag)) {
            throw new JsonParsingException(String.format(MSG_TAGGED_NODE, displayTag(tag), "scalar"), getLocation(yamlEvent));
        } else if (isPlain(yamlEvent) && !TAG_STR.equals(tag) && !TAG_NON_SPECIFIC.equals(tag)) {
            if (dataText.isEmpty()) {
                enqueue(yamlEvent, Event.VALUE_NULL, NumberType.NONE, "", UNSET_NUMBER);
            } else {
                enqueueDataElement(yamlEvent, dataText);
            }
        } else {
            enqueueString(yamlEvent, Event.VALUE_STRING, dataText);
        }

        return true;
    }

    void enqueueAlias(E yamlEvent, Boolean needKeyName) {
        String alias = getAlias(yamlEvent);
        Anchor<E> target = anchors.get(alias);

        if (target == null) {
            throw new IllegalStateException("Encountered alias of missing anchor");
        }

        if (!target.complete) {
            throw new JsonParsingException(String.format(MSG_RECURSIVE_ALIAS, alias), getLocation(yamlEvent));
        }

        if (Boolean.TRUE.equals(needKeyName)) {
            if (target.events.size() != 1) {
                throw new IllegalStateException("Expected key but found alias of non-scalar anchor");
            }

            addKey(yamlEvent, ((AnchoredDataEvent<E>) target.events.get(0)).value);

            // Enqueue the alias event, specifying that the JSON event is KEY_NAME
            enqueue(yamlEvent, Event.KEY_NAME, NumberType.NONE, "", UNSET_NUMBER);
        } else {
            boolean merge = depth > -1 && Boolean.TRUE.equals(mapMerge.get(depth));

            if (merge && !target.isMapping()) {
                List<AnchoredEvent<E>> events = target.events;
                String firstEvent = getEventId(events.get(0).yamlEvent);
                String finalEvent = getEventId(events.get(events.size() - 1).yamlEvent);
                String message = String.format(MSG_INVALID_MERGE_ALIAS, alias, firstEvent, finalEvent);
                throw new JsonParsingException(message, getLocation(yamlEvent));
            }

            if (maxAliasExpansionSize < Long.MAX_VALUE) {
                // The limit applies to the total of all alias expansions in the stream
                totalAliasExpansion = saturatedAdd(totalAliasExpansion, target.sizeToExpand(merge));

                if (totalAliasExpansion > maxAliasExpansionSize) {
                    String message = String.format(MSG_ALIAS_LIMIT, alias, maxAliasExpansionSize);
                    throw new JsonParsingException(message, getLocation(yamlEvent));
                }
            }

            enqueue(yamlEvent, Event.VALUE_NULL, NumberType.NONE, "", UNSET_NUMBER);
        }
    }

    Boolean isKeyExpected() {
        return depth > -1 ? this.valueIsKey.get(depth) : null;
    }

    void incrementDepth(Event levelEvent, Boolean keyExpected) {
        if (isKeyExpected() != null) {
            this.valueIsKey.set(depth, Boolean.TRUE);
        }

        depth++;
        this.valueIsKey.add(depth, keyExpected);
        eventStack.add(depth, levelEvent);
        mapMerge.add(depth, false);
        mappingKeys.add(depth, levelEvent == Event.START_OBJECT ? new HashSet<>() : null);
        mergeExcludedKeys.add(depth, null);
    }

    /**
     * Record a key written in the YAML, rejecting it when it is already present
     * in the current mapping and duplicate keys are not allowed. Keys from merges
     * and from the expansion of aliased mappings are not passed here: they were
     * checked where they were written.
     */
    void addKey(E yamlEvent, String key) {
        if (!mappingKeys.get(depth).add(key) && !allowDuplicateKeys) {
            throw new JsonParsingException(String.format(MSG_DUPLICATE_KEY, key), getLocation(yamlEvent));
        }
    }

    void decrementDepth() {
        mappingKeys.remove(depth);
        mergeExcludedKeys.remove(depth);
        valueIsKey.remove(depth);
        eventStack.remove(depth);
        mapMerge.remove(depth);
        depth--;
    }

    void addAnchorMetadata(String name) {
        if (name != null) {
            Anchor<E> anchor = new Anchor<>(depth);
            anchors.put(name, anchor);
            anchorStack.addFirst(anchor);
        }
    }

    void removeAnchorMetadata(E yamlEvent, Event jsonEvent) {
        Anchor<E> anchor = anchorStack.peekFirst();
        if (anchor != null && anchor.startDepth == depth) {
            if (jsonEvent != null) {
                anchor.add(new AnchoredDataEvent<>(yamlEvent, jsonEvent, "", NumberType.NONE, UNSET_NUMBER), 1);
            }
            anchor.complete = true;
            anchorStack.removeFirst();
        }
    }

    /**
     * Reject YAML constructs that cannot be represented as a JSON event stream:
     * a non-scalar mapping key, or a merge key (<<) whose value is not an alias.
     */
    void validateNodePosition(E yamlEvent, String eventId) {
        Boolean keyExpected = isKeyExpected();

        if (keyExpected == null) {
            // Top level or within a sequence: there are no keys or merges
            return;
        }

        boolean collectionStart = SEQUENCE_START.equals(eventId) || MAPPING_START.equals(eventId);

        if (Boolean.TRUE.equals(keyExpected)) {
            if (collectionStart) {
                throw new JsonParsingException(String.format(MSG_COMPLEX_KEY, eventId), getLocation(yamlEvent));
            }
        } else if (mergeSequence) {
            if (!ALIAS.equals(eventId) && !SEQUENCE_END.equals(eventId)) {
                throw new JsonParsingException(String.format(MSG_INVALID_MERGE_SEQUENCE, eventId), getLocation(yamlEvent));
            }
        } else if (Boolean.TRUE.equals(mapMerge.get(depth)) && (MAPPING_START.equals(eventId) || SCALAR.equals(eventId))) {
            throw new JsonParsingException(String.format(MSG_INVALID_MERGE_VALUE, eventId), getLocation(yamlEvent));
        }
    }

    /**
     * Reject a sequence or mapping with the tag of a scalar type or of the other
     * kind of collection. Other tags are ignored.
     */
    void validateCollectionTag(E yamlEvent, String eventId) {
        if (!SEQUENCE_START.equals(eventId) && !MAPPING_START.equals(eventId)) {
            return;
        }

        String tag = getTag(yamlEvent);

        if (tag != null && (TAGS_SCALAR.contains(tag) || tag.equals(SEQUENCE_START.equals(eventId) ? TAG_MAP : TAG_SEQ))) {
            String kind = SEQUENCE_START.equals(eventId) ? "sequence" : "mapping";
            throw new JsonParsingException(String.format(MSG_TAGGED_NODE, displayTag(tag), kind), getLocation(yamlEvent));
        }
    }

    boolean enqueueEvent(E yamlEvent) {
        LOGGER.finer(() -> "Enqueue YAML jsonEvent: " + yamlEvent);
        currentNumber = null;
        removeAnchorMetadata(yamlEvent, null);
        boolean eventFound = true;
        String eventId = getEventId(yamlEvent);
        validateNodePosition(yamlEvent, eventId);
        validateCollectionTag(yamlEvent, eventId);

        switch (eventId) {
        case DOCUMENT_START:
            // Anchors are local to their document: an alias may not refer to an earlier document
            anchors.clear();
            eventFound = false;
            break;

        case DOCUMENT_END:
            eventFound = false;
            break;

        case SEQUENCE_START:
            if (Boolean.FALSE.equals(isKeyExpected()) && Boolean.TRUE.equals(mapMerge.get(depth))) {
                // A sequence of aliases to merge, in order of precedence. It has no JSON events.
                if (getAnchor(yamlEvent) != null) {
                    throw new JsonParsingException(MSG_MERGE_SEQUENCE_ANCHOR, getLocation(yamlEvent));
                }
                mergeSequence = true;
                eventFound = false;
                break;
            }
            addAnchorMetadata(getAnchor(yamlEvent));
            incrementDepth(Event.START_ARRAY, null);
            enqueue(yamlEvent, Event.START_ARRAY, NumberType.NONE, "", UNSET_NUMBER);
            break;

        case SEQUENCE_END:
            if (mergeSequence) {
                mergeSequence = false;
                mapMerge.set(depth, false);
                valueIsKey.set(depth, Boolean.TRUE);
                eventFound = false;
                break;
            }
            enqueue(yamlEvent, Event.END_ARRAY, NumberType.NONE, "", UNSET_NUMBER);
            decrementDepth();
            removeAnchorMetadata(yamlEvent, Event.END_ARRAY);
            break;

        case MAPPING_START:
            addAnchorMetadata(getAnchor(yamlEvent));
            incrementDepth(Event.START_OBJECT, Boolean.TRUE);
            enqueue(yamlEvent, Event.START_OBJECT, NumberType.NONE, "", UNSET_NUMBER);
            break;

        case MAPPING_END:
            enqueue(yamlEvent, Event.END_OBJECT, NumberType.NONE, "", UNSET_NUMBER);
            decrementDepth();
            removeAnchorMetadata(yamlEvent, Event.END_OBJECT);
            break;

        case SCALAR: {
            addAnchorMetadata(getAnchor(yamlEvent));
            Boolean keyExpected = isKeyExpected();
            eventFound = enqueueDataElement(yamlEvent, keyExpected);

            if (keyExpected != null) {
                this.valueIsKey.set(depth, Boolean.valueOf(!keyExpected));
            }

            break;
        }

        case ALIAS: {
            Boolean keyExpected = isKeyExpected();

            enqueueAlias(yamlEvent, keyExpected);
            addAnchorMetadata(getAnchor(yamlEvent));

            if (keyExpected != null && !mergeSequence) {
                this.valueIsKey.set(depth, Boolean.valueOf(!keyExpected));
            }

            break;
        }

        case STREAM_START:
        case STREAM_END:
            eventFound = false;
            break;
        default:
            throw new IllegalStateException("Unknown YAML event: " + eventId);
        }

        return eventFound;
    }

    void fillQueues() {
        readYaml(() -> {
            while (hasNextYamlEvent() && jsonEventQueue.isEmpty()) {
                LOGGER.finer(() -> "eventQueue is empty, calling yamlEvents.next()");

                if (enqueueEvent(nextYamlEvent())) {
                    break;
                }
            }
        });
    }

    /**
     * Run an operation that reads YAML events, reporting errors from the YAML
     * library as JSON exceptions.
     */
    void readYaml(Runnable operation) {
        try {
            operation.run();
        } catch (JsonException je) {
            throw je;
        } catch (Exception re) {
            Throwable cause = re.getCause();

            if (cause instanceof IOException) {
                throw new JsonException("IOException encountered reading YAML", cause);
            }

            throw new JsonParsingException("Exception reading YAML", re, getLocation());
        }
    }

    void assertEventValueNumber() {
        final Event current = this.currentEvent;

        if (current != Event.VALUE_NUMBER) {
            throw new IllegalStateException("Unable to get number value for jsonEvent [" + current + ']');
        }
    }

    void assertEventValueString() {
        final Event current = this.currentEvent;

        switch (current) {
        case KEY_NAME:
        case VALUE_STRING:
        case VALUE_NUMBER:
            break;
        default:
            throw new IllegalStateException("Unable to get string value for jsonEvent [" + current + ']');
        }
    }

    void assertEventValue() {
        final Event current = this.currentEvent;

        switch (current) {
        case VALUE_STRING:
        case VALUE_NUMBER:
        case VALUE_FALSE:
        case VALUE_NULL:
        case VALUE_TRUE:
            break;
        default:
            throw new IllegalStateException("Current jsonEvent is not a value [" + current + ']');
        }
    }

    // JsonParser

    @Override
    public boolean hasNext() {
        if (jsonEventQueue.isEmpty()) {
            fillQueues();
        }

        return !jsonEventQueue.isEmpty();
    }

    @Override
    public Event next() {
        fillQueues();
        advanceEvent();
        return currentEvent;
    }

    // XXX: Add @Override annotation when dropping support for old javax interfaces
    @SuppressWarnings("java:S1161")
    public Event currentEvent() {
        return currentEvent;
    }

    @Override
    public void close() {
        try {
            yamlSource.close();
        } catch (IOException e) {
            throw new JsonException("Exception closing YAML source", e);
        }
    }

    @Override
    public BigDecimal getBigDecimal() {
        assertEventValueNumber();
        return currentNumber;
    }

    @Override
    public long getLong() {
        assertEventValueNumber();
        return currentNumber.longValue();
    }

    @Override
    public int getInt() {
        return (int) getLong();
    }

    @Override
    public String getString() {
        assertEventValueString();
        return this.currentValue;
    }

    @Override
    public boolean isIntegralNumber() {
        assertEventValueNumber();
        return currentNumber.scale() == 0;
    }

    @Override
    public boolean isPositiveInfinity() {
        assertEventValue();
        return this.currentNumberType == NumberType.POSITIVE_INFINITY;
    }

    @Override
    public boolean isNegativeInfinity() {
        assertEventValue();
        return this.currentNumberType == NumberType.NEGATIVE_INFINITY;
    }

    @Override
    public boolean isInfinite() {
        return isPositiveInfinity() || isNegativeInfinity();
    }

    @Override
    public boolean isNaN() {
        assertEventValue();
        return this.currentNumberType == NumberType.NAN;
    }

    @Override
    public JsonLocation getLocation() {
        return getLocation(currentYamlEvent);
    }

    /**
     * The location of the event that {@link #next()} will return, after
     * {@link #hasNext()} returned true.
     */
    JsonLocation getNextLocation() {
        return getLocation(yamlEventQueue.peekFirst());
    }

    JsonLocation getLocation(E yamlEvent) {
        M mark = getMark(yamlEvent);
        YamlLocation location = null;

        if (mark != null) {
            location = new YamlLocation(getMarkLine(mark) + 1L, getMarkColumn(mark) + 1L, getMarkIndex(mark));
        } else {
            location = UNKNOWN_LOCATION;
        }

        return location;
    }

    @Override
    public JsonValue getValue() {
        return getJsonValue(null);
    }

    @Override
    public JsonObject getObject() {
        return (JsonObject) getJsonValue(Event.START_OBJECT);
    }

    @Override
    public void skipObject() {
        skip(Event.START_OBJECT);
    }

    @Override
    public JsonArray getArray() {
        return (JsonArray) getJsonValue(Event.START_ARRAY);
    }

    @Override
    public void skipArray() {
        skip(Event.START_ARRAY);
    }

    @Override
    public Stream<JsonValue> getArrayStream() {
        if (currentEvent() != Event.START_ARRAY) {
            throw new IllegalStateException("Expected current state to be START_ARRAY, but got [" + currentEvent() + ']');
        }

        return stream(action -> {
            if (next() == Event.END_ARRAY) {
                return false;
            }
            action.accept(getValue());
            return true;
        });
    }

    @Override
    public Stream<Map.Entry<String, JsonValue>> getObjectStream() {
        if (currentEvent() != Event.START_OBJECT) {
            throw new IllegalStateException("Expected current state to be START_OBJECT, but got [" + currentEvent() + ']');
        }

        return stream(action -> {
            if (next() == Event.END_OBJECT) {
                return false;
            }
            String key = getString();
            next();
            action.accept(new AbstractMap.SimpleImmutableEntry<>(key, getValue()));
            return true;
        });
    }

    @Override
    public Stream<JsonValue> getValueStream() {
        if (jsonDepth > 0) {
            throw new IllegalStateException("getValueStream is not supported within an array or object");
        }

        return stream(action -> {
            if (!hasNext()) {
                return false;
            }
            next();
            action.accept(getValue());
            return true;
        });
    }

    interface StreamAdvance<T> {
        /**
         * Pass the next element to the action and return true, or return false
         * at the end of the elements.
         */
        boolean tryAdvance(Consumer<? super T> action);
    }

    /**
     * Create a sequential stream that reads its elements from this parser on
     * demand. Once the end is reached, the parser is not read again.
     */
    static <T> Stream<T> stream(StreamAdvance<T> advance) {
        Spliterator<T> spliterator = new Spliterators.AbstractSpliterator<T>(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL) {
            boolean done = false;

            @Override
            public boolean tryAdvance(Consumer<? super T> action) {
                Objects.requireNonNull(action, "action");

                if (done) {
                    return false;
                }
                if (!advance.tryAdvance(action)) {
                    done = true;
                }
                return !done;
            }
        };

        return StreamSupport.stream(spliterator, false);
    }

    JsonValue getJsonValue(Event requiredEvent) {
        Event event = currentEvent();

        if (requiredEvent != null && event != requiredEvent) {
            throw new IllegalStateException("Expected current state to be " + requiredEvent + ", but got [" + currentEvent() + ']');
        }

        Deque<Object> builders = new ArrayDeque<>();
        Deque<String> keyNames = new LinkedList<>();
        Object rootBuilder = null;
        String keyName = null;
        JsonValue rootValue = null;
        int valueDepth = 0;
        int iteration = 0;

        do {
            event = currentOrNextEvent(iteration++, event);

            switch (event) {
            case KEY_NAME:
                keyName = getString();
                break;
            case START_ARRAY:
                rootBuilder = beginStructure(builders, keyNames, keyName, jsonProvider.createArrayBuilder());
                keyName = null;
                valueDepth++;
                break;
            case START_OBJECT:
                rootBuilder = beginStructure(builders, keyNames, keyName, jsonProvider.createObjectBuilder());
                keyName = null;
                valueDepth++;
                break;
            case END_ARRAY:
            case END_OBJECT:
                endStructure(builders, keyNames);
                valueDepth--;
                break;
            default:
                JsonValue parsedValue = getParsedValue(event);

                if (builders.isEmpty()) {
                    rootValue = parsedValue;
                } else {
                    addValue(builders.peekLast(), keyName, parsedValue);
                }

                keyName = null;
                break;
            }
        } while (valueDepth > 0);

        if (rootBuilder != null) {
            rootValue = build(rootBuilder);
        } else if (rootValue == null) {
            // method was called at KEY_NAME
            Objects.requireNonNull(keyName, "Expected value for KEY_NAME, but it was null");
            rootValue = jsonProvider.createValue(keyName);
        }

        return rootValue;
    }

    void skip(Event structuralEvent) {
        final int terminalDepth = eventStack.lastIndexOf(structuralEvent);

        if (terminalDepth < 0) {
            return;
        }

        Event event = currentEvent();
        int valueDepth;
        int iteration = 0;

        /*
         * Accounting for the fact that `depth` was already modified for start/end structure events
         * and adjusting for the first pass through the loop.
         */
        switch (event) {
        case START_ARRAY:
        case START_OBJECT:
            valueDepth = depth - 1;
            break;
        case END_ARRAY:
        case END_OBJECT:
            valueDepth = depth + 1;
            break;
        default:
            valueDepth = depth;
            break;
        }

        do {
            event = currentOrNextEvent(iteration++, event);

            switch (event) {
            case START_ARRAY:
            case START_OBJECT:
                valueDepth++;
                break;

            case END_ARRAY:
            case END_OBJECT:
                valueDepth--;
                break;

            default:
                break;
            }
        } while (valueDepth >= terminalDepth);
    }

    Event currentOrNextEvent(int iteration, Event event) {
        return iteration > 0 ? next() : event;
    }

    Object beginStructure(Deque<Object> builders, Deque<String> keyNames, String keyName, Object builder) {
        builders.add(builder);
        keyNames.push(keyName);

        return builders.peek();
    }

    void endStructure(Deque<Object> builders, Deque<String> keyNames) {
        final Object completedStructure = builders.removeLast();

        if (builders.isEmpty()) {
            // Nothing to do, this is the top level builder
        } else {
            final String keyName = keyNames.pop();
            final JsonValue value = build(completedStructure);
            final Object parentBuilder = builders.peekLast();

            addValue(parentBuilder, keyName, value);
        }
    }

    JsonValue build(Object builder) {
        final JsonValue value;

        if (builder instanceof JsonObjectBuilder) {
            value = ((JsonObjectBuilder) builder).build();
        } else {
            value = ((JsonArrayBuilder) builder).build();
        }

        return value;
    }

    JsonValue getParsedValue(Event event) {
        JsonValue value;

        switch (event) {
        case VALUE_TRUE:
            value = JsonValue.TRUE;
            break;
        case VALUE_FALSE:
            value = JsonValue.FALSE;
            break;
        case VALUE_NULL:
            value = JsonValue.NULL;
            break;
        case VALUE_NUMBER:
            value = jsonProvider.createValue(getBigDecimal());
            break;
        case VALUE_STRING:
            value = createStringValue();
            break;
        default:
            throw new IllegalStateException("Non-value event: " + event);
        }

        return value;
    }

    JsonValue createStringValue() {
        switch (currentNumberType) {
        case POSITIVE_INFINITY:
            return new NonFiniteNumberValue(getString(), Double.POSITIVE_INFINITY);
        case NEGATIVE_INFINITY:
            return new NonFiniteNumberValue(getString(), Double.NEGATIVE_INFINITY);
        case NAN:
            return new NonFiniteNumberValue(getString(), Double.NaN);
        default:
            return jsonProvider.createValue(getString());
        }
    }

    void addValue(Object builder, String keyName, JsonValue value) {
        if (keyName != null) {
            ((JsonObjectBuilder) builder).add(keyName, value);
        } else {
            ((JsonArrayBuilder) builder).add(value);
        }
    }

    protected abstract M getMark(E event);
    protected abstract int getMarkLine(M mark);
    protected abstract int getMarkColumn(M mark);
    protected abstract int getMarkIndex(M mark);

    protected abstract String getAnchor(E event);

    protected abstract String getAlias(E event);

    protected abstract String getEventId(E event);

    protected abstract String getValue(E event);

    /**
     * The tag of a scalar or the start of a collection, with any tag handle
     * expanded (e.g. {@code tag:yaml.org,2002:str} for {@code !!str}), or null
     * when the node has no tag.
     */
    protected abstract String getTag(E event);

    protected abstract boolean isPlain(E event);
}
