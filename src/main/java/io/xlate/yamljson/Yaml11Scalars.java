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

    private static final Pattern BINARY = Pattern.compile("_*[01][01_]*");
    private static final Pattern OCTAL = Pattern.compile("_*[0-7][0-7_]*");
    private static final Pattern HEX = Pattern.compile("_*[\\da-fA-F][\\da-fA-F_]*");
    private static final Pattern DECIMAL = Pattern.compile("[1-9][\\d_]*");
    private static final Pattern DIGITS = Pattern.compile("\\d[\\d_]*");
    private static final Pattern MANTISSA = Pattern.compile("\\d[\\d_]*\\.[\\d_]*|\\.\\d[\\d_]*");
    private static final Pattern EXPONENT = Pattern.compile("[-+]?\\d+");
    private static final Pattern SEXAGESIMAL_PART = Pattern.compile("[0-5]?\\d");
    private static final Pattern SEXAGESIMAL_FRACTION = Pattern.compile("[0-5]?\\d\\.[\\d_]*");

    private static final BigInteger SIXTY = BigInteger.valueOf(60);

    private Yaml11Scalars() {
    }

    static boolean isBoolean(String value) {
        return VALUES_TRUE.contains(value) || VALUES_FALSE.contains(value);
    }

    static boolean isInteger(String value) {
        String body = unsigned(value);

        if (body.indexOf(':') >= 0) {
            return isSexagesimal(body, DECIMAL, SEXAGESIMAL_PART);
        }
        if (body.startsWith("0b")) {
            return matches(BINARY, body.substring(2));
        }
        if (body.startsWith("0x")) {
            return matches(HEX, body.substring(2));
        }
        if (body.startsWith("0")) {
            return body.length() == 1 || matches(OCTAL, body.substring(1));
        }
        return matches(DECIMAL, body);
    }

    /**
     * Whether the value is a float, not including infinity and NaN. A float
     * has a decimal point, an exponent, or both.
     */
    static boolean isFloat(String value) {
        String body = unsigned(value);

        if (body.indexOf(':') >= 0) {
            return isSexagesimal(body, DIGITS, SEXAGESIMAL_FRACTION);
        }

        int exponent = Math.max(body.indexOf('e'), body.indexOf('E'));

        if (exponent < 0) {
            return matches(MANTISSA, body);
        }

        String mantissa = body.substring(0, exponent);

        return (matches(MANTISSA, mantissa) || matches(DIGITS, mantissa))
                && matches(EXPONENT, body.substring(exponent + 1));
    }

    /**
     * Whether a value is a number in base 60, such as 190:20:30 or
     * 190:20:30.15. The parts are checked one by one: a repeated group in a
     * single regular expression can overflow the stack for long values.
     */
    private static boolean isSexagesimal(String body, Pattern first, Pattern last) {
        String[] parts = body.split(":", -1);
        int lastIndex = parts.length - 1;

        if (!matches(first, parts[0]) || !matches(last, parts[lastIndex])) {
            return false;
        }

        for (int i = 1; i < lastIndex; i++) {
            if (!matches(SEXAGESIMAL_PART, parts[i])) {
                return false;
            }
        }

        return true;
    }

    private static String unsigned(String value) {
        return value.startsWith("-") || value.startsWith("+") ? value.substring(1) : value;
    }

    private static boolean matches(Pattern pattern, String value) {
        return pattern.matcher(value).matches();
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
