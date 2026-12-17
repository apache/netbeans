/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package org.netbeans.nbbuild;

import org.apache.tools.ant.taskdefs.optional.junit.JUnitTask;

public final class GithubActionsJUnitTask extends JUnitTask {

    private static final boolean GITHUB_ACTIONS = "true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS"));
    private String currentSuite;

    public GithubActionsJUnitTask() throws Exception {
        super();
    }

    @Override
    protected void handleOutput(String line) {
        super.handleOutput(line);
    }

    @Override
    public void log(String message, int msgLevel) {
        if (GITHUB_ACTIONS && message.startsWith("Testsuite: ")) {
            closeSuite();
            currentSuite = message.substring("Testsuite: ".length());
            GithubActionsGroup.print("::group::" + currentSuite);
        }
        super.log(message, msgLevel);
        if (GITHUB_ACTIONS && currentSuite != null && message.startsWith("Tests run: ")) {
            closeSuite();
        }
    }

    @Override
    public void execute() {
        try {
            super.execute();
        } finally {
            closeSuite();
        }
    }

    private void closeSuite() {
        if (currentSuite != null) {
            GithubActionsGroup.print("::endgroup::");
            currentSuite = null;
        }
    }
}
