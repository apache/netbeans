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

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;
import org.openide.util.NbPreferences;

/**
 * Where the HTTP transport listens: a host, a port, {@code 0} for any free one,
 * and the path of the MCP endpoint. By default {@code 127.0.0.1} on any free
 * port at {@code /mcp}. Kept in the module's preferences and set in the
 * options panel.
 * <p>
 * The host is one IP address of the machine, which is also the host of the URL
 * given to agents. A host name is refused: the server would listen on one of
 * its addresses while agents may connect to another, and looking it up could
 * block. A wildcard address, such as {@code 0.0.0.0} or {@code ::}, is refused
 * too: it would listen on every network of the machine at once.
 *
 * @param host the address to listen on: an IP literal, never a wildcard address
 * @param port the port, {@code 0} for any free port
 * @param path the endpoint's path, such as {@code /mcp}
 */
public record McpHttpEndpoint(String host, int port, String path) {

    // Before DEFAULT, whose constructor uses them.
    private static final String OCTET = "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])"; // NOI18N
    /** An IPv4 literal in dotted-quad form: the short forms, such as {@code 0}, are refused. */
    private static final Pattern IPV4 = Pattern.compile(OCTET + "(\\." + OCTET + "){3}"); // NOI18N
    /** An IPv6 literal, without brackets. */
    private static final Pattern IPV6 = Pattern.compile("[0-9A-Fa-f:.]*:[0-9A-Fa-f:.]*"); // NOI18N
    /** An IPv4 loopback literal: 127.0.0.0/8. */
    private static final Pattern IPV4_LOOPBACK = Pattern.compile("127(\\." + OCTET + "){3}"); // NOI18N
    /** Segments of URI unreserved characters, or the root alone. */
    private static final Pattern PATH = Pattern.compile("/|(/[A-Za-z0-9._~-]+)+"); // NOI18N

    public static final String DEFAULT_HOST = "127.0.0.1"; // NOI18N
    public static final int ANY_PORT = 0;
    public static final String DEFAULT_PATH = "/mcp"; // NOI18N
    public static final McpHttpEndpoint DEFAULT = new McpHttpEndpoint(DEFAULT_HOST, ANY_PORT, DEFAULT_PATH);

    static final String KEY_HOST = "httpHost"; // NOI18N
    static final String KEY_PORT = "httpPort"; // NOI18N
    static final String KEY_PATH = "httpPath"; // NOI18N

    public McpHttpEndpoint {
        host = normalizeHost(host);
        if (!isValidHost(host)) {
            throw new IllegalArgumentException("Invalid host: " + host);
        }
        if (!isValidPort(port)) {
            throw new IllegalArgumentException("Invalid port: " + port);
        }
        path = normalizePath(path);
        if (!isValidPath(path)) {
            throw new IllegalArgumentException("Invalid path: " + path);
        }
    }

    /**
     * @param host a host, normalized or not
     * @return whether {@link #normalizeHost} makes it an IP literal other than
     *         a wildcard address; never a host name
     */
    public static boolean isValidHost(String host) {
        InetAddress address = ipLiteral(normalizeHost(host));
        return address != null && !address.isAnyLocalAddress();
    }

    /** The address to listen on; parsed, never looked up. */
    public InetAddress address() {
        return ipLiteral(host);
    }

    /**
     * Whether a host is a wildcard address, such as {@code 0.0.0.0} or
     * {@code ::}, which stands for every address of the machine.
     */
    public static boolean isWildcardHost(String host) {
        InetAddress address = ipLiteral(normalizeHost(host));
        return address != null && address.isAnyLocalAddress();
    }

    /**
     * Parses an IP literal; never looks a name up: {@code getByName} parses a
     * dotted-quad IPv4 literal, and rejects a bracketed invalid IPv6 one.
     *
     * @param host a host, without brackets
     * @return its address, or {@code null} if it is not an IP literal
     */
    public static InetAddress ipLiteral(String host) {
        if (host == null) {
            return null;
        }
        String literal;
        if (IPV4.matcher(host).matches()) {
            literal = host;
        } else if (IPV6.matcher(host).matches()) {
            literal = "[" + host + "]"; // NOI18N
        } else {
            return null;
        }
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException | RuntimeException ex) {
            return null;
        }
    }

    /**
     * Trims the host and drops the brackets around an IPv6 literal.
     *
     * @return the normalized host, or {@code null} for {@code null}
     */
    public static String normalizeHost(String host) {
        if (host == null) {
            return null;
        }
        String result = host.strip();
        if (result.length() > 1 && result.startsWith("[") && result.endsWith("]")) { // NOI18N
            result = result.substring(1, result.length() - 1);
        }
        return result;
    }

    /**
     * Whether a host names this machine's loopback interface: {@code localhost},
     * an IPv4 literal in {@code 127.0.0.0/8}, or the IPv6 literal {@code ::1}.
     * A name is never resolved, so that this does not block and DNS cannot
     * make another host pass for loopback. {@code localhost} is accepted in a
     * request's {@code Host} header, never as the endpoint's host.
     */
    public static boolean isLoopbackHost(String host) {
        String h = normalizeHost(host);
        if (h == null) {
            return false;
        }
        h = h.toLowerCase(Locale.ROOT);
        return h.equals("localhost") || IPV4_LOOPBACK.matcher(h).matches() // NOI18N
                || h.equals("::1") || h.equals("0:0:0:0:0:0:0:1"); // NOI18N
    }

    /** Whether the endpoint is reachable from this machine only. */
    public boolean isLoopback() {
        return isLoopbackHost(host);
    }

    /** The host to put in URLs: the host, with brackets around an IPv6 literal. */
    public String urlHost() {
        return host.indexOf(':') >= 0 ? "[" + host + "]" : host; // NOI18N
    }

    public static boolean isValidPort(int port) {
        return port >= 0 && port <= 0xFFFF;
    }

    /**
     * @param path a path, normalized or not
     * @return whether {@link #normalizePath} makes it a valid endpoint path
     */
    public static boolean isValidPath(String path) {
        String normalized = normalizePath(path);
        if (normalized == null || !PATH.matcher(normalized).matches()) {
            return false;
        }
        for (String segment : normalized.split("/")) { // NOI18N
            if (segment.equals(".") || segment.equals("..")) { // NOI18N
                return false;
            }
        }
        return true;
    }

    /**
     * Trims the path, adds a leading slash and drops the trailing ones.
     *
     * @return the normalized path, or {@code null} for {@code null}
     */
    public static String normalizePath(String path) {
        if (path == null) {
            return null;
        }
        String result = path.strip();
        if (!result.startsWith("/")) { // NOI18N
            result = "/" + result; // NOI18N
        }
        while (result.length() > 1 && result.endsWith("/")) { // NOI18N
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    /** The URL of this endpoint, on the given port when it listens on any free one. */
    public String url(int actualPort) {
        return "http://" + urlHost() + ":" + actualPort + path; // NOI18N
    }

    /** The URL as configured, for messages: {@code *} stands for any free port. */
    public String describe() {
        return port == ANY_PORT ? "http://" + urlHost() + ":*" + path : url(port); // NOI18N
    }

    /** The configured endpoint; the default for missing or invalid values. */
    public static McpHttpEndpoint load() {
        return load(preferences());
    }

    static McpHttpEndpoint load(Preferences prefs) {
        String host = prefs.get(KEY_HOST, DEFAULT_HOST);
        int port = prefs.getInt(KEY_PORT, ANY_PORT);
        String path = prefs.get(KEY_PATH, DEFAULT_PATH);
        return new McpHttpEndpoint(isValidHost(host) ? host : DEFAULT_HOST,
                isValidPort(port) ? port : ANY_PORT,
                isValidPath(path) ? path : DEFAULT_PATH);
    }

    public void store() {
        store(preferences());
    }

    void store(Preferences prefs) {
        if (DEFAULT_HOST.equals(host)) {
            prefs.remove(KEY_HOST);
        } else {
            prefs.put(KEY_HOST, host);
        }
        if (port == ANY_PORT) {
            prefs.remove(KEY_PORT);
        } else {
            prefs.putInt(KEY_PORT, port);
        }
        if (DEFAULT_PATH.equals(path)) {
            prefs.remove(KEY_PATH);
        } else {
            prefs.put(KEY_PATH, path);
        }
    }

    private static Preferences preferences() {
        return NbPreferences.forModule(McpHttpEndpoint.class);
    }
}
