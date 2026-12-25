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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Who a tool is listed for or called by: the client's folder and what it may
 * reach. The server builds one per client (for an ACP session from the
 * session's directories) and passes it to every {@link McpToolProvider} call.
 * <p>
 * Providers keep the tools' effects inside what the context allows: the open
 * projects in {@link #workspace()} (all open projects when it is
 * {@code null}), plus the folders of {@link #allowedWrites()}.
 * {@link ProjectPathGuard} applies that rule to a path.
 *
 * @param workspace     the client's folder, absolute and normalized, or
 *                      {@code null} for all open projects
 * @param allowedWrites further folders the client may change, absolute and
 *                      normalized; empty for none
 * @param offeredTools  the names of the tools this client sees, so that a
 *                      description names only tools the client has; empty when
 *                      the listing is not for a client, as in
 *                      {@link #OPEN_PROJECTS}. The server decides what a client
 *                      may call; providers need not check it again.
 * @param canAskUser    whether the client can ask its user before a change
 *                      outside these bounds, so that a tool may offer to make it
 *                      when called again with an explicit permission. ACP
 *                      sessions cannot.
 */
public record McpCallContext(Path workspace, List<Path> allowedWrites, Set<String> offeredTools,
        boolean canAskUser) {

    /**
     * No client: all open projects, no further folders, no user to ask. Used
     * for the IDE's own listing of the tools.
     */
    public static final McpCallContext OPEN_PROJECTS = new McpCallContext(null, List.of(), Set.of(), false);

    public McpCallContext {
        workspace = workspace == null ? null : absolute(workspace);
        List<Path> folders = new ArrayList<>(allowedWrites.size());
        for (Path folder : allowedWrites) {
            folders.add(absolute(folder));
        }
        allowedWrites = List.copyOf(folders);
        offeredTools = Set.copyOf(offeredTools);
    }

    private static Path absolute(Path path) {
        return Objects.requireNonNull(path).toAbsolutePath().normalize();
    }
}
