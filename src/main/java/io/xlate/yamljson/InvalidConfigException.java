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

/**
 * Thrown when {@link Yaml.Settings#LOAD_CONFIG} or
 * {@link Yaml.Settings#DUMP_CONFIG} is not of the type a provider requires.
 */
class InvalidConfigException extends IllegalArgumentException {

    static final String MSG_INVALID_CONFIG = "Setting %s must be an instance of %s, but found %s";

    private static final long serialVersionUID = 1L;

    InvalidConfigException(String key, String expectedType, Object value) {
        super(String.format(MSG_INVALID_CONFIG, key, expectedType, value.getClass().getName()));
    }
}
