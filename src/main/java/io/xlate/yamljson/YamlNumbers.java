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

final class YamlNumbers {

    // Canonical forms per YAML 1.2 Core Schema - https://yaml.org/spec/1.2/spec.html#id2804092
    static final String CANONICAL_POSITIVE_INFINITY = ".inf";
    static final String CANONICAL_NEGATIVE_INFINITY = "-.inf";
    static final String CANONICAL_NAN = ".nan";

    private YamlNumbers() {
    }

    static boolean isNumeric(String dataText) {
        return isFloat(dataText) || isSpecial(dataText);
    }

    static boolean isSpecial(String dataText) {
        return BaseYamlParser.VALUES_INFINITY.contains(dataText) || BaseYamlParser.VALUES_NAN.contains(dataText);
    }

    /**
     * Matches the YAML 1.2 Core Schema integer pattern {@code [-+]?[0-9]+}.
     */
    static boolean isInteger(String dataText) {
        final int start = skipSign(dataText, 0);
        final int digits = countDigits(dataText, start);
        return digits > 0 && start + digits == dataText.length();
    }

    /**
     * Matches the YAML 1.2 Core Schema float pattern
     * {@code [-+]?(\.[0-9]+|[0-9]+(\.[0-9]*)?)([eE][-+]?[0-9]+)?}.
     */
    static boolean isFloat(CharSequence value) {
        final int length = value.length();
        int i = skipSign(value, 0);

        final int integerDigits = countDigits(value, i);
        i += integerDigits;

        int fractionDigits = 0;

        if (i < length && value.charAt(i) == '.') {
            fractionDigits = countDigits(value, ++i);
            i += fractionDigits;
        }

        if (integerDigits == 0 && fractionDigits == 0) {
            return false;
        }

        if (i < length && (value.charAt(i) == 'e' || value.charAt(i) == 'E')) {
            i = skipSign(value, i + 1);
            final int exponentDigits = countDigits(value, i);

            if (exponentDigits == 0) {
                return false;
            }

            i += exponentDigits;
        }

        return i == length;
    }

    private static int skipSign(CharSequence value, int index) {
        if (index < value.length()) {
            final char c = value.charAt(index);

            if (c == '-' || c == '+') {
                return index + 1;
            }
        }
        return index;
    }

    private static int countDigits(CharSequence value, int index) {
        final int length = value.length();
        int i = index;

        while (i < length && value.charAt(i) >= '0' && value.charAt(i) <= '9') {
            i++;
        }

        return i - index;
    }

    static boolean isOctal(String dataText) {
        final int length = dataText.length();

        if (length < 3 || !dataText.startsWith("0o")) {
            return false;
        }

        for (int i = 2; i < length; i++) {
            switch (dataText.charAt(i)) {
            case '0':
            case '1':
            case '2':
            case '3':
            case '4':
            case '5':
            case '6':
            case '7':
                break;
            default:
                return false;
            }
        }

        return true;
    }

    static boolean isHexadecimal(String dataText) {
        final int length = dataText.length();

        if (length < 3 || !dataText.startsWith("0x")) {
            return false;
        }

        for (int i = 2; i < length; i++) {
            switch (dataText.charAt(i)) {
            case '0':
            case '1':
            case '2':
            case '3':
            case '4':
            case '5':
            case '6':
            case '7':
            case '8':
            case '9':
            case 'a':
            case 'b':
            case 'c':
            case 'd':
            case 'e':
            case 'f':
            case 'A':
            case 'B':
            case 'C':
            case 'D':
            case 'E':
            case 'F':
                break;
            default:
                return false;
            }
        }

        return true;
    }

}
