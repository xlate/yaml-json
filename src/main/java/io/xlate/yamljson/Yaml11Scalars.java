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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Types of plain scalars in YAML 1.1 (https://yaml.org/type/), as resolved by
 * snakeyaml: booleans (yes/no/on/off/true/false, but not y/n), integers in
 * base 2, 8, 10, 16 and 60, and floats in base 10 and 60. Underscores in
 * numbers are ignored.
 */
final class Yaml11Scalars {

    static final Set<String> VALUES_TRUE = Set.of("true", "True", "TRUE", "yes", "Yes", "YES", "on", "On", "ON");
    static final Set<String> VALUES_FALSE = Set.of("false", "False", "FALSE", "no", "No", "NO", "off", "Off", "OFF");

    private static final Pattern INTEGER = Pattern.compile("[-+]?(?:"
            + "0b_*[01][01_]*"
            + "|0_*[0-7][0-7_]*"
            + "|0|[1-9][0-9_]*"
            + "|0x_*[0-9a-fA-F][0-9a-fA-F_]*"
            + "|[1-9][0-9_]*(?::[0-5]?[0-9])+)");

    private static final Pattern FLOAT = Pattern.compile("[-+]?(?:"
            + "[0-9][0-9_]*\\.[0-9_]*(?:[eE][-+]?[0-9]+)?"
            + "|[0-9][0-9_]*[eE][-+]?[0-9]+"
            + "|\\.[0-9][0-9_]*(?:[eE][-+]?[0-9]+)?"
            + "|[0-9][0-9_]*(?::[0-5]?[0-9])+\\.[0-9_]*)");

    private static final BigInteger SIXTY = BigInteger.valueOf(60);

    private Yaml11Scalars() {
    }

    static boolean isBoolean(String value) {
        return VALUES_TRUE.contains(value) || VALUES_FALSE.contains(value);
    }

    static boolean isInteger(String value) {
        return INTEGER.matcher(value).matches();
    }

    /**
     * Whether the value is a float, not including infinity and NaN. Integers
     * also match: check {@link #isInteger(String)} first.
     */
    static boolean isFloat(String value) {
        return FLOAT.matcher(value).matches();
    }

    static boolean isNumeric(String value) {
        return isInteger(value) || isFloat(value) || YamlNumbers.isSpecial(value);
    }

    /**
     * Parse a value for which {@link #isInteger(String)} is true.
     */
    static BigDecimal parseInteger(String value) {
        String text = value.replace("_", "");
        boolean negative = text.startsWith("-");
        String digits = text.startsWith("-") || text.startsWith("+") ? text.substring(1) : text;
        BigInteger result;

        if (digits.indexOf(':') >= 0) {
            result = parseSexagesimal(digits);
        } else if (digits.startsWith("0b")) {
            result = new BigInteger(digits.substring(2), 2);
        } else if (digits.startsWith("0x")) {
            result = new BigInteger(digits.substring(2), 16);
        } else if (digits.length() > 1 && digits.startsWith("0")) {
            result = new BigInteger(digits.substring(1), 8);
        } else {
            result = new BigInteger(digits);
        }

        return new BigDecimal(negative ? result.negate() : result);
    }

    /**
     * Parse a value for which {@link #isFloat(String)} is true.
     */
    static BigDecimal parseFloat(String value) {
        String text = value.replace("_", "");
        int lastColon = text.lastIndexOf(':');

        if (lastColon < 0) {
            return new BigDecimal(text);
        }

        // Base 60: the last part has the fraction, e.g. 190:20:30.15
        boolean negative = text.startsWith("-");
        String digits = text.startsWith("-") || text.startsWith("+") ? text.substring(1) : text;
        lastColon = digits.lastIndexOf(':');
        BigDecimal whole = new BigDecimal(parseSexagesimal(digits.substring(0, lastColon)).multiply(SIXTY));
        BigDecimal result = whole.add(new BigDecimal(digits.substring(lastColon + 1)));

        return negative ? result.negate() : result;
    }

    private static BigInteger parseSexagesimal(String digits) {
        BigInteger result = BigInteger.ZERO;

        for (String part : digits.split(":")) {
            result = result.multiply(SIXTY).add(new BigInteger(part));
        }

        return result;
    }
}
