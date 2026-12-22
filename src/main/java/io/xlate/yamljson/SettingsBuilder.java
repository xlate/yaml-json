package io.xlate.yamljson;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

interface SettingsBuilder {

    static final String MOD_SNAKEYAML = "org.yaml.snakeyaml";
    static final String MOD_SNAKEYAML_ENGINE = "org.snakeyaml.engine";

    static final String MISSING_MODULE_MESSAGE = "Required module not found: %s. "
            + "Ensure module is present on module path. Add to application module-info or "
            + "include with --add-modules command line option.";

    static final String MSG_INVALID_CONFIG = "Setting %s must be an instance of %s, but found %s";

    /**
     * Thrown when {@link Yaml.Settings#LOAD_CONFIG} or
     * {@link Yaml.Settings#DUMP_CONFIG} is not of the type a provider requires.
     */
    class InvalidConfigException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        InvalidConfigException(String key, String expectedType, Object value) {
            super(String.format(MSG_INVALID_CONFIG, key, expectedType, value.getClass().getName()));
        }
    }

    /**
     * Get the provider-specific configuration object stored under {@code key}.
     *
     * @throws InvalidConfigException if the value is not an instance of {@code type}
     */
    static <T> Optional<T> getConfig(Map<String, ?> properties, String key, Class<T> type) {
        Object value = properties.get(key);

        if (value == null) {
            return Optional.empty();
        }
        if (!type.isInstance(value)) {
            throw new InvalidConfigException(key, type.getName(), value);
        }

        return Optional.of(type.cast(value));
    }

    /**
     * Try to create a provider. A provider that is missing, or that does not
     * accept the type of the configuration object, is skipped so that the next
     * one may be tried.
     */
    static <T> Optional<T> loadProvider(Map<String, Object> properties, Function<Map<String, Object>, T> providerFactory) {
        try {
            return Optional.of(providerFactory.apply(properties));
        } catch (Exception | NoClassDefFoundError e) {
            return Optional.empty();
        }
    }

    static <T> T loadProvider(Map<String, Object> properties, Function<Map<String, Object>, T> providerFactory, String providerModule) {
        try {
            return providerFactory.apply(properties);
        } catch (InvalidConfigException e) {
            throw e;
        } catch (Exception | NoClassDefFoundError e) {
            throw new IllegalStateException(String.format(MISSING_MODULE_MESSAGE, providerModule), e);
        }
    }

    /**
     * Exception for when no provider could be created. When a configuration
     * object was given, it is the cause: a provider that is present accepts a
     * configuration object of its own type.
     */
    static RuntimeException noProvidersFound(Map<String, ?> properties, String configKey, String snakeYamlType, String snakeYamlEngineType) {
        Object config = properties.get(configKey);

        if (config != null) {
            return new InvalidConfigException(configKey, snakeYamlType + " or " + snakeYamlEngineType, config);
        }

        return new IllegalStateException("No YAML providers found on class/module path!");
    }

    static <T> T getProperty(Map<String, ?> properties, String key, Function<String, T> parser, T defaultValue) {
        return parser.apply(String.valueOf(Objects.requireNonNullElse(properties.get(key), defaultValue)));
    }

    static <T> void replace(Map<String, Object> properties, String key, Function<String, T> parser, T defaultValue) {
        properties.put(key, getProperty(properties, key, parser, defaultValue));
    }
}
