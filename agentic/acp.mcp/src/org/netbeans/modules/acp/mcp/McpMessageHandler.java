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
package org.netbeans.modules.acp.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.netbeans.modules.acp.mcp.spi.McpCallContext;
import org.netbeans.modules.acp.mcp.spi.McpToolProvider;
import org.netbeans.modules.acp.mcp.spi.McpToolRegistry;

/**
 * Answers MCP JSON-RPC messages, independently of the transport that carries
 * them. The transports authenticate the client and pass the tools it may use.
 */
final class McpMessageHandler {

    private static final Logger LOG = Logger.getLogger(McpMessageHandler.class.getName());
    private static final String MCP_PROTOCOL_VERSION = "2025-03-26";
    private static final String SERVER_NAME = "netbeans-ide";

    private final McpToolRegistry registry;
    private final ObjectMapper mapper = new ObjectMapper();

    McpMessageHandler(McpToolRegistry registry) {
        this.registry = registry;
    }

    /**
     * Answers a message or a batch of messages.
     *
     * @param body       the JSON text of the message or batch
     * @param context    the client: the tools it may list and call, and their bounds
     * @return the JSON text of the answer, or {@code null} when nothing is to be
     *         answered (notifications and responses)
     */
    String handle(String body, McpCallContext context) {
        LOG.log(Level.FINE, "MCP request: {0}", body);
        Object response;
        try {
            JsonNode request = mapper.readTree(body);
            if (request != null && request.isArray()) {
                if (request.isEmpty()) {
                    response = errorResponse(null, -32600, "Invalid request");
                } else {
                    List<Map<String, Object>> responses = new ArrayList<>();
                    for (JsonNode item : request) {
                        Map<String, Object> itemResponse = handleMessage(item, context);
                        if (itemResponse != null) {
                            responses.add(itemResponse);
                        }
                    }
                    response = responses.isEmpty() ? null : responses;
                }
            } else {
                response = handleMessage(request, context);
            }
        } catch (JsonProcessingException ex) {
            response = errorResponse(null, -32700, "Parse error");
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, "MCP handler error", ex);
            response = errorResponse(null, -32603, "Internal error");
        }
        if (response == null) {
            return null;
        }
        try {
            return mapper.writeValueAsString(response);
        } catch (JsonProcessingException ex) {
            LOG.log(Level.WARNING, "MCP response could not be serialized", ex);
            try {
                return mapper.writeValueAsString(errorResponse(null, -32603, "Internal error"));
            } catch (JsonProcessingException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    private Map<String, Object> handleMessage(JsonNode message, McpCallContext context) {
        if (message == null || !message.isObject()) {
            return errorResponse(null, -32600, "Invalid request");
        }
        JsonNode methodNode = message.get("method");
        JsonNode idNode = message.get("id");
        boolean validId = idNode == null || idNode.isNull() || idNode.isTextual() || idNode.isNumber();
        if (!"2.0".equals(message.path("jsonrpc").asText()) || !validId) {
            return errorResponse(null, -32600, "Invalid request");
        }
        if (methodNode == null) {
            // Responses are accepted without a reply. This server has no outstanding requests.
            if (idNode != null && (message.has("result") || message.has("error"))) {
                return null;
            }
            return errorResponse(null, -32600, "Invalid request: missing method");
        }
        if (!methodNode.isTextual()) {
            return errorResponse(null, -32600, "Invalid request: invalid method");
        }
        boolean notification = idNode == null;
        Object id = idNode == null || idNode.isNull() ? null : mapper.convertValue(idNode, Object.class);
        try {
            JsonNode paramsNode = message.get("params");
            if (paramsNode != null && !paramsNode.isObject()) {
                return notification ? null : errorResponse(id, -32602, "Invalid params");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> params = paramsNode == null
                    ? Map.of() : mapper.convertValue(paramsNode, Map.class);
            String method = methodNode.asText();
            LOG.log(Level.FINE, "MCP method: {0}, id: {1}", new Object[]{method, id});
            Map<String, Object> response = switch (method) {
                case "initialize" -> handleInitialize(id);
                case "tools/list" -> handleToolsList(id, context);
                case "tools/call" -> handleToolsCall(id, params, context);
                case "ping" -> successResponse(id, Map.of());
                default -> errorResponse(id, -32601, "Method not found: " + method);
            };
            return notification ? null : response;
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "MCP handler error", ex);
            return notification ? null : errorResponse(id, -32603, "Internal error");
        }
    }

    private Map<String, Object> handleInitialize(Object id) {
        Map<String, Object> capabilities = new LinkedHashMap<>();
        capabilities.put("tools", Map.of("listChanged", false));

        Map<String, Object> serverInfo = new LinkedHashMap<>();
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", "1.0.0");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", MCP_PROTOCOL_VERSION);
        result.put("capabilities", capabilities);
        result.put("serverInfo", serverInfo);

        return successResponse(id, result);
    }

    private Map<String, Object> handleToolsList(Object id, McpCallContext context) {
        List<McpToolProvider.McpToolDefinition> tools = registry.getTools(context);
        List<Map<String, Object>> toolList = new ArrayList<>();
        for (McpToolProvider.McpToolDefinition tool : tools) {
            Map<String, Object> toolMap = new LinkedHashMap<>();
            toolMap.put("name", tool.name());
            toolMap.put("description", tool.description());
            toolMap.put("inputSchema", tool.inputSchema());
            toolList.add(toolMap);
        }
        return successResponse(id, Map.of("tools", toolList));
    }

    private Map<String, Object> handleToolsCall(Object id, Map<String, Object> params,
            McpCallContext context) {
        String name = (String) params.get("name");
        if (name == null) {
            return errorResponse(id, -32602, "Invalid params: missing tool name");
        }
        if (!context.offeredTools().contains(name)) {
            return errorResponse(id, -32602, "Tool not enabled: " + name);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> arguments = (Map<String, Object>) params.getOrDefault("arguments", Map.of());
        try {
            Map<String, Object> toolResult = registry.executeTool(name, arguments, context);
            List<Map<String, Object>> content = new ArrayList<>();
            Object text = toolResult.get("text");
            if (text != null) {
                content.add(Map.of("type", "text", "text", text.toString()));
            } else {
                content.add(Map.of("type", "text", "text", mapper.writeValueAsString(toolResult)));
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("content", content);
            result.put("isError", "error".equals(toolResult.get("status")));
            return successResponse(id, result);
        } catch (IllegalArgumentException ex) {
            return errorResponse(id, -32602, ex.getMessage());
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "Tool execution failed: " + name, ex);
            List<Map<String, Object>> content = List.of(
                    Map.of("type", "text", "text",
                            "Error (" + ex.getClass().getSimpleName() + "): " + ex.getMessage()));
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("content", content);
            result.put("isError", true);
            return successResponse(id, result);
        }
    }

    private static Map<String, Object> successResponse(Object id, Map<String, Object> result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("result", result);
        return response;
    }

    private static Map<String, Object> errorResponse(Object id, int code, String message) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("jsonrpc", "2.0");
        response.put("id", id);
        response.put("error", Map.of("code", code, "message", message));
        return response;
    }
}
