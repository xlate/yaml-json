package io.xlate.yamljson;

/**
 * Helper class originally copied from jackson-dataformat-yaml:
 * com.fasterxml.jackson.dataformat.yaml.util.StringQuotingChecker
 */
class StringQuotingChecker {

    private final boolean quoteNumericStrings;
    /**
     * Quote strings that the YAML 1.1 types read as booleans or numbers.
     */
    private final boolean yaml11;

    StringQuotingChecker(boolean quoteNumericStrings, boolean yaml11) {
        this.quoteNumericStrings = quoteNumericStrings;
        this.yaml11 = yaml11;
    }

    /**
     * Check whether given property name should be quoted: usually to prevent it
     * from being read as non-String key (boolean or number)
     */
    boolean needToQuoteName(String name) {
        // Unquoted, the merge key would be read as a merge rather than a name
        return BaseYamlParser.MERGE_KEY.equals(name) || needToQuote(name, true);
    }

    /**
     * Check whether given String value should be quoted: usually to prevent it
     * from being value of different type (boolean or number).
     */
    boolean needToQuoteValue(String value) {
        return needToQuote(value, quoteNumericStrings);
    }

    /**
     * Whether a string contains a character that snakeyaml and snakeyaml-engine
     * write unescaped in every style except double-quoted, but do not read back
     * as written: the line breaks NEL (U+0085), LS (U+2028) and PS (U+2029),
     * which are read as line breaks or white space, and the byte order mark
     * (U+FEFF), which is dropped at the start of a scalar. Only double-quoted
     * style escapes them.
     */
    static boolean needsEscapes(String value) {
        for (int i = 0, length = value.length(); i < length; i++) {
            switch (value.charAt(i)) {
            case '\u0085':
            case '\u2028':
            case '\u2029':
            case '\uFEFF':
                return true;
            default:
                break;
            }
        }
        return false;
    }

    boolean needToQuote(String value, boolean quoteNumeric) {
        return value.isEmpty() ||
                isReservedKeyword(value) ||
                (yaml11 && Yaml11Scalars.isBoolean(value)) ||
                hasQuoteableCharacter(value) ||
                (quoteNumeric && isNumeric(value));
    }

    boolean isNumeric(String value) {
        if (yaml11) {
            return Yaml11Scalars.isNumeric(value);
        }
        return YamlNumbers.isNumeric(value) || isRadixPrefixedNumber(value);
    }

    /**
     * Octal ({@code 0o17}) and hexadecimal ({@code 0x1F}) values are read as
     * numbers when not quoted.
     */
    boolean isRadixPrefixedNumber(String value) {
        return YamlNumbers.isOctal(value) || YamlNumbers.isHexadecimal(value);
    }

    /**
     * See if given String value is one of
     * <ul>
     * <li>YAML 1.2 keyword representing boolean</li>
     * <li>YAML 1.2 keyword representing null value</li>
     *
     * @param value
     *            String to check
     *
     * @return {@code true} if given value is a Boolean or Null representation
     *         (as per YAML 1.2 specification) or empty String
     */
    boolean isReservedKeyword(String value) {
        switch (value.charAt(0)) {
        // First, reserved name starting chars:
        case 'f': // false
        case 'F': // False
            return BaseYamlParser.VALUES_FALSE.contains(value);
        case 'n': // null
        case 'N': // Null
        case '~':
            return BaseYamlParser.VALUES_NULL.contains(value);
        case 't': // true
        case 'T': // True
            return BaseYamlParser.VALUES_TRUE.contains(value);
        default:
            return false;
        }
    }

    /**
     * As per YAML <a href="https://yaml.org/spec/1.2.2/#733-plain-style">Plain
     * Style</a>unquoted strings are restricted to a reduced charset and must be
     * quoted in case they contain one of the following characters or character
     * combinations.
     */
    boolean hasQuoteableCharacter(String inputStr) {
        if (quotableLeadingCharacter(inputStr)) {
            return true;
        }

        final int end = inputStr.length();

        for (int i = 1; i < end; ++i) {
            int current = inputStr.charAt(i);

            switch (current) {
            case '#':
                if (isBlank(inputStr.charAt(i - 1))) {
                    return true;
                }
                break;
            case ':':
                if (followedByBlank(inputStr, i)) {
                    return true;
                }
                break;
            default:
                if (current < 0x20) {
                    // Control character
                    return true;
                }
                break;
            }
        }

        // Check for trailing space
        return isBlank(inputStr.charAt(end - 1));
    }

    boolean quotableLeadingCharacter(String inputStr) {
        final int first = inputStr.charAt(0);

        switch (first) {
        case ' ':
            // Leading space
            return true;
        case '#':
        case ',':
        case '[':
        case ']':
        case '{':
        case '}':
        case '&':
        case '*':
        case '!':
        case '|':
        case '>':
        case '"':
        case '%':
        case '@':
        case '`':
            // Leading indicators
            return true;
        case '?':
        case ':':
        case '-':
            // Leading indicators not followed by non-space "safe" character
            if (followedByBlank(inputStr, 0)) {
                return true;
            }
            break;
        default:
            if (first < 0x20) {
                // Control character
                return true;
            }
            break;
        }

        return false;
    }

    boolean followedByBlank(String inputStr, int offset) {
        if (offset == inputStr.length() - 1) {
            return true;
        }
        return isBlank(inputStr.charAt(offset + 1));
    }

    boolean isBlank(char value) {
        return (' ' == value || '\t' == value);
    }
}
