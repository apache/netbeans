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
package org.netbeans.modules.acp.ui.chat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import junit.framework.TestCase;

public class AcpSessionDirectoryTest extends TestCase {

    private Path root;
    private String project;
    private String configured;
    private String selected;

    @Override
    protected void setUp() throws Exception {
        root = Files.createTempDirectory("acp-session-directory");
        project = folder("project");
        configured = folder("configured");
        selected = folder("selected");
    }

    @Override
    protected void tearDown() throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }

    public void testConfiguredFolderWinsWhenTheAgentTakesNoFurtherFolders() {
        assertEquals(configured, AcpChatTopComponent.sessionDirectory(project, configured, selected, false));
    }

    public void testProjectWinsWhenTheAgentTakesFurtherFolders() {
        assertEquals(project, AcpChatTopComponent.sessionDirectory(project, configured, selected, true));
    }

    public void testWithoutAUsableConfiguredFolderTheProject() {
        assertEquals(project, AcpChatTopComponent.sessionDirectory(project, null, selected, false));
        assertEquals("a missing folder", project, AcpChatTopComponent.sessionDirectory(project,
                root.resolve("missing").toString(), selected, false));
        assertEquals("a relative path", project,
                AcpChatTopComponent.sessionDirectory(project, "configured", selected, false));
    }

    public void testWithoutProjectTheChosenFolderThenTheConfiguredOne() {
        for (boolean further : new boolean[]{false, true}) {
            assertEquals(selected, AcpChatTopComponent.sessionDirectory(null, null, selected, further));
            assertEquals(configured, AcpChatTopComponent.sessionDirectory(null, configured, null, further));
            assertNull("ask the user", AcpChatTopComponent.sessionDirectory(null, null, null, further));
        }
        assertEquals(selected, AcpChatTopComponent.sessionDirectory(null, configured, selected, true));
    }

    private String folder(String name) throws IOException {
        return Files.createDirectory(root.resolve(name)).toFile().getAbsolutePath();
    }
}
