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

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.openide.modules.OnStart;

/**
 * Creates the socket folder with the IDE, before any agent starts: sandboxes
 * commonly expose a configured folder only if it exists when they start, and
 * the socket server itself starts with the first session, after its agent.
 */
@OnStart
public final class McpServerStartup implements Runnable {

    private static final Logger LOG = Logger.getLogger(McpServerStartup.class.getName());

    @Override
    public void run() {
        Path directory = McpSocketServer.defaultDirectory();
        try {
            McpSocketServer.createOwnerOnlyDirectory(directory);
        } catch (IOException | RuntimeException ex) {
            LOG.log(Level.FINE, "Could not create the MCP socket folder " + directory, ex);
        }
    }
}
