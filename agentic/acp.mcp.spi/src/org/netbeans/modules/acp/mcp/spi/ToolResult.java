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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the results of {@link McpToolProvider#executeTool}: a map with
 * {@code "status"} {@code "ok"} and further entries, or {@code "error"} and a
 * {@code "message"}.
 */
public final class ToolResult {

    private ToolResult() {
    }

    public static Map<String, Object> ok() {
        return result("ok");
    }

    public static Map<String, Object> ok(String key, Object value) {
        return result("ok", key, value);
    }

    public static Map<String, Object> ok(String k1, Object v1, String k2, Object v2) {
        return result("ok", k1, v1, k2, v2);
    }

    public static Map<String, Object> ok(String k1, Object v1, String k2, Object v2,
            String k3, Object v3) {
        return result("ok", k1, v1, k2, v2, k3, v3);
    }

    public static Map<String, Object> ok(String k1, Object v1, String k2, Object v2,
            String k3, Object v3, String k4, Object v4) {
        return result("ok", k1, v1, k2, v2, k3, v3, k4, v4);
    }

    public static Map<String, Object> error(String message) {
        return result("error", "message", message);
    }

    /** Whether a result is an {@linkplain #error error}. */
    public static boolean isError(Map<String, Object> result) {
        return result != null && "error".equals(result.get("status"));
    }

    /** A mutable result, in order: further entries can be added. */
    private static Map<String, Object> result(String status, Object... keysAndValues) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status);
        for (int i = 0; i < keysAndValues.length; i += 2) {
            result.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return result;
    }
}
