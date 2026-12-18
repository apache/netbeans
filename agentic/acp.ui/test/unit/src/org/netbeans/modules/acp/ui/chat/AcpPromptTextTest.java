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

import junit.framework.TestCase;

public class AcpPromptTextTest extends TestCase {

    public void testUserTextComesFirst() {
        String prompt = AcpChatSession.promptText("Fix the build",
                "## Project Context\n\n- **Project name**: ACP UI\n", "Referenced file: /p/A.java\n```\nclass A {}\n```\n\n");
        assertTrue(prompt, prompt.startsWith("Fix the build\n\n## Project Context"));
        assertTrue(prompt, prompt.indexOf("Project Context") < prompt.indexOf("Referenced file"));
        assertTrue(prompt, prompt.endsWith("```"));
    }

    public void testWithoutContextOrAttachmentsOnlyTheText() {
        assertEquals("Hello", AcpChatSession.promptText("Hello", null, ""));
        assertEquals("Hello\n\nReferenced file: /p/A.java",
                AcpChatSession.promptText("Hello", "  ", "Referenced file: /p/A.java\n"));
    }
}
