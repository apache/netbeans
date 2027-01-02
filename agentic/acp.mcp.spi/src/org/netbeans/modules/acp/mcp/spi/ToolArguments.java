/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.acp.mcp.spi;

import java.util.Map;

/**
 * Reads the arguments of a tool call. An argument of the wrong type throws an
 * {@link IllegalArgumentException} naming it, which the server answers as
 * invalid parameters, rather than a {@link ClassCastException}.
 */
public final class ToolArguments {

    private ToolArguments() {
    }

    /**
     * @return the string, or {@code null} if absent or blank
     * @throws IllegalArgumentException if it is not a string
     */
    public static String string(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String string)) {
            throw new IllegalArgumentException(name + " must be a string");
        }
        return string.isBlank() ? null : string;
    }

    /**
     * @return the string
     * @throws IllegalArgumentException if it is absent, blank or not a string
     */
    public static String requireString(Map<String, Object> arguments, String name) {
        String value = string(arguments, name);
        if (value == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    /**
     * @return the boolean, {@code false} if absent
     * @throws IllegalArgumentException if it is not a boolean
     */
    public static boolean flag(Map<String, Object> arguments, String name) {
        Object value = arguments.get(name);
        if (value == null) {
            return false;
        }
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException(name + " must be a boolean");
        }
        return flag;
    }

    /**
     * An integer that is a count or a limit, such as a maximum number of
     * results: a value out of range is brought back into it.
     *
     * @return the integer, kept between {@code min} and {@code max}, or
     *         {@code defaultValue} if absent
     * @throws IllegalArgumentException if it is not an integer
     */
    public static int integer(Map<String, Object> arguments, String name, int defaultValue, int min, int max) {
        Object value = arguments.get(name);
        if (value == null) {
            return defaultValue;
        }
        return (int) Math.max(min, Math.min(max, whole(value, name)));
    }

    /**
     * An integer that names something, such as a line: a value out of range
     * is an error, since any other value would name something else.
     *
     * @return the integer
     * @throws IllegalArgumentException if it is absent, not an integer, below
     *         {@code min} or beyond {@link Integer#MAX_VALUE}
     */
    public static int requireInteger(Map<String, Object> arguments, String name, int min) {
        Object value = arguments.get(name);
        if (value == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        long number = whole(value, name);
        if (number < min || number > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(name + " must be an integer of at least " + min);
        }
        return (int) number;
    }

    private static long whole(Object value, String name) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() != Math.rint(number.doubleValue())) {
            throw new IllegalArgumentException(name + " must be an integer");
        }
        return number.longValue();
    }
}
