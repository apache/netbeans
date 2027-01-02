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

package org.netbeans.nbbuild;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Prints GitHub Actions workflow commands ({@code ::group::} etc.)
 * directly to the process output, as the Ant logging pipeline would
 * prefix the line with the task name and break the command syntax.
 *
 * @author Jaroslav Tulach
 */
public final class GithubActionsGroup {

    /** Raw standard output of this process. */
    private static final OutputStream RAW_OUT = new FileOutputStream(FileDescriptor.out);

    private GithubActionsGroup() {
    }

    /** Whether we are running on GitHub Actions. */
    public static boolean isGitHubActions() {
        return "true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"));
    }

    /** Prints one workflow command line to the process output. */
    public static synchronized void print(String message) {
        try {
            RAW_OUT.write((message + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
            RAW_OUT.flush();
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot write GitHub Actions command", ex);
        }
    }
}
