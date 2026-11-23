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

import java.util.List;
import java.util.Map;

/**
 * Contributes MCP tools. Implementations registered in the default lookup are
 * collected by {@link McpToolRegistry}. Every call names its client through a
 * {@link McpCallContext}; a tool keeps its effects inside what that context
 * allows (see {@link ProjectPathGuard}).
 */
public interface McpToolProvider {

    /**
     * The tools of this provider as the client of the context sees them. The
     * names must not depend on the context: only descriptions and schemas may,
     * for example to name only {@linkplain McpCallContext#offeredTools() offered}
     * sibling tools.
     *
     * @param context the client, {@link McpCallContext#OPEN_PROJECTS} for the
     *                IDE's own listing
     */
    List<McpToolDefinition> getTools(McpCallContext context);

    /**
     * Runs a tool for the client of the context.
     *
     * @param name      one of the names {@link #getTools} returns
     * @param arguments the call's arguments
     * @param context   the client, whose bounds the call must keep to
     * @return the result: {@code "status"} {@code "ok"} or {@code "error"} and
     *         further entries, as {@link ToolResult} builds it
     */
    Map<String, Object> executeTool(String name, Map<String, Object> arguments, McpCallContext context)
            throws Exception;

    /**
     * Whether this provider's tools are included by default.
     * Providers returning {@code false} are skipped unless explicitly
     * enabled. Override to {@code false} for tools that overlap with
     * capabilities agents typically have built in (e.g. file I/O, git).
     */
    default boolean isEnabledByDefault() {
        return true;
    }

    record McpToolDefinition(String name, String description, Map<String, Object> inputSchema) {
    }
}
