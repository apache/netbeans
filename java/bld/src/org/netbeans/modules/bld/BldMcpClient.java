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

package org.netbeans.modules.bld;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.json.simple.JSONObject;
import org.json.simple.JSONValue;
import org.openide.filesystems.FileUtil;

/**
 * A minimal MCP (Model Context Protocol) client over stdio.
 * <p>
 * Only the parts needed to read the {@code bld://project} resource and
 * the tool list are implemented: the {@code initialize} request, the
 * {@code notifications/initialized} notification and the
 * {@code resources/read} and {@code tools/list} requests.
 * <p>
 * Each invocation starts a fresh {@code bld mcp} process, sends the whole
 * conversation in one batch and closes the process' stdin.
 * The server answers every message and terminates on EOF, after which the
 * complete output is parsed for the model and the tool list.
 *
 * @author mbien
 */
final class BldMcpClient {

    private static final Logger LOGGER = Logger.getLogger(BldMcpClient.class.getName());
    private static final String PROTOCOL_VERSION = "2025-06-18"; //NOI18N
    /**
     * How long to wait for the MCP server to answer. The bld wrapper forks a
     * fresh JVM whose bootstrap alone takes 15-20 s, so the deadline must
     * cover the whole process lifecycle, not just the response.
     */
    private static final long TIMEOUT_MS = 60_000;

    private BldMcpClient() {}

    /**
     * The result of reading the bld MCP server: the project model
     * ({@code bld://project} resource) and whether the project's
     * {@code test} command accepts JUnit console launcher options
     * (from the {@code test} tool's description in {@code tools/list}).
     *
     * @param model the parsed project model or {@code null} if none was
     *              provided
     * @param testTakesOptions whether the test command takes JUnit
     *             console launcher options or {@code null} if the server
     *             does not report a test tool
     */
    record McpRead(JSONObject model, Boolean testTakesOptions) {}

    /**
     * Reads the {@code bld://project} resource from the project's bld MCP
     * server ({@code bld mcp}).
     *
     * @param project the project whose model should be read
     * @return the parsed read or {@code null} if nothing could be read
     * within the timeout
     * @throws IOException if the process could not be started or the wait
     * for it was interrupted
     */
    static McpRead readProjectModel(BldProject project) throws IOException {
        return readModel(project.bldCommand("mcp"), FileUtil.toFile(project.getProjectDirectory())); //NOI18N
    }

    /**
     * Starts the process given by the command in the given directory and
     * reads the {@code bld://project} resource and the tool list from it.
     *
     * @param cmd the command of the MCP stdio server to start
     * @param dir the working directory to run it in
     * @return the parsed read or {@code null} if nothing could be read
     * within the timeout
     * @throws IOException if the process could not be started or the wait
     * for it was interrupted
     */
    static McpRead readModel(List<String> cmd, File dir) throws IOException {
        Process p = new ProcessBuilder(cmd)
                .directory(dir)
                .redirectErrorStream(true)  // stderr is merged into stdout, findResponse skips the non-JSON lines
                .start();
        // not try-with-resources: close() waits without a deadline for the
        // stream task to finish, and on the timeout path the process has
        // only been asked to die, it has not terminated yet
        ExecutorService streams = Executors.newVirtualThreadPerTaskExecutor();
        try {
            Future<byte[]> out = streams.submit(() -> p.getInputStream().readAllBytes());
            sendConversation(p);
            byte[] bytes;
            try {
                bytes = out.get(TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                // the server should terminate on EOF, destroy the process to
                // release its resources and any build lock it holds
                p.destroyForcibly();
                LOGGER.log(Level.WARNING, "The bld MCP server of {0} did not answer within {1} ms: {2}", new Object[] { dir, TIMEOUT_MS, String.join(" ", cmd) });
                return null;
            } catch (ExecutionException ee) {
                LOGGER.log(Level.WARNING, "Reading the bld MCP server output of " + dir + " failed", ee.getCause());
                return null;
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted while waiting for the bld MCP server", ie);
            }
            String output = new String(bytes, StandardCharsets.UTF_8);
            JSONObject model = parseModel(findResponse(output, 2));
            if (model == null) {
                LOGGER.log(Level.WARNING, "The bld MCP server of {0} did not provide a model: {1}", new Object[] { dir, String.join(" ", cmd) });
            }
            return new McpRead(model, testTakesOptions(findResponse(output, 3)));
        } finally {
            streams.shutdownNow();
        }
    }

    /**
     * Sends the whole MCP conversation to the process and closes its stdin
     * to signal EOF: the server answers every message and terminates when
     * the input runs out. Closing also flushes a final message that was not
     * newline-terminated.
     */
    private static void sendConversation(Process p) throws IOException {
        try (OutputStream out = p.getOutputStream()) {
            request(out, 1, "initialize", "{\"protocolVersion\":\"" + PROTOCOL_VERSION + "\",\"capabilities\":{},\"clientInfo\":{\"name\":\"netbeans-bld\",\"version\":\"1.0\"}}"); //NOI18N
            notify(out, "notifications/initialized"); //NOI18N
            request(out, 2, "resources/read", "{\"uri\":\"bld://project\"}"); //NOI18N
            request(out, 3, "tools/list", "{}");
        }
    }

    private static void request(OutputStream out, int id, String method, String params) throws IOException {
        write(out, "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"" + method + "\",\"params\":" + params + "}");
    }

    private static void notify(OutputStream out, String method) throws IOException {
        write(out, "{\"jsonrpc\":\"2.0\",\"method\":\"" + method + "\"}");
    }

    private static void write(OutputStream out, String s) throws IOException {
        // the MCP stdio transport is newline-delimited JSON: the server
        // reads whole lines, so every message needs a trailing \n
        out.write((s + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /**
     * Extracts the model from the {@code resources/read} response.
     *
     * @return the model or {@code null} if the response does not contain one
     */
    private static JSONObject parseModel(JSONObject res) {
        if (res == null || !(res.get("result") instanceof JSONObject result)) { //NOI18N
            return null;
        }
        if (!(result.get("contents") instanceof List<?> contents) || contents.isEmpty()) { //NOI18N
            return null;
        }
        if (!(contents.getFirst() instanceof JSONObject c) || !(c.get("text") instanceof String text)) { //NOI18N
            return null;
        }
        return JSONValue.parse(text) instanceof JSONObject m ? m : null;
    }

    /**
     * Extracts whether the project's {@code test} command accepts JUnit
     * console launcher options from the {@code tools/list} response: the
     * JUnit-based test command reports JUnit in its description, the
     * plain one (base projects, a single test main class) does not.
     *
     * @param res the {@code tools/list} response or {@code null}
     * @return {@code true}/{@code false} if a test tool is reported,
     *         {@code null} if it cannot be determined
     */
    static Boolean testTakesOptions(JSONObject res) {
        if (res == null || !(res.get("result") instanceof JSONObject result)) { //NOI18N
            return null;
        }
        if (!(result.get("tools") instanceof List<?> tools)) { //NOI18N
            return null;
        }
        for (Object o : tools) {
            if (o instanceof JSONObject t && "test".equals(t.get("name")) //NOI18N
                    && t.get("description") instanceof String d) { //NOI18N
                return d.contains("JUnit"); //NOI18N
            }
        }
        return null;
    }

    /**
     * Finds the JSON-RPC response with the given id in the server's complete
     * output, ignoring non-JSON noise (e.g. log lines written to stdout).
     *
     * @return the response or {@code null} if there is none
     */
    private static JSONObject findResponse(String output, int id) {
        for (String line : output.lines().toArray(String[]::new)) {
            line = line.strip();
            if (line.isEmpty()) {
                continue;
            }
            try {
                // json-simple parses integers as Long, so compare by value
                if (JSONValue.parse(line) instanceof JSONObject obj && obj.get("id") instanceof Number n && n.intValue() == id) { //NOI18N
                    return obj;
                }
            } catch (RuntimeException ex) {
                // not JSON (e.g. log noise on stdout): ignore
            }
        }
        return null;
    }

}
