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
import java.util.List;
import javax.swing.Action;
import org.netbeans.spi.project.ActionProvider;
import org.openide.execution.ExecutionEngine;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.LifecycleManager;
import org.openide.util.Lookup;
import org.openide.util.NbBundle.Messages;
import org.openide.windows.IOProvider;
import org.openide.windows.InputOutput;

/**
 * Executes bld build commands as processes:
 * <ul>
 * <li>{@code build} — {@code bld compile}</li>
 * <li>{@code rebuild} — {@code bld clean compile}</li>
 * <li>{@code clean} — {@code bld clean}</li>
 * <li>{@code run} — {@code bld run}</li>
 * <li>{@code test} — {@code bld test}</li>
 * <li>{@code test.single} — {@code bld test --select-class=&lt;FQCN&gt;};
 *     plain {@code bld test} for projects whose test command takes no
 *     options (as reported by the MCP server; e.g. base projects with
 *     a single plain test main class)</li>
 * </ul>
 *
 * @author mbien
 */
@Messages({
    "# {0} - the project name",
    "LBL_BuildAction={0} - Build",
    "# {0} - the project name",
    "LBL_RebuildAction={0} - Rebuild",
    "# {0} - the project name",
    "LBL_CleanAction={0} - Clean",
    "# {0} - the project name",
    "LBL_RunAction={0} - Run",
    "# {0} - the project name",
    "LBL_TestAction={0} - Test",
    "# {0} - the FQCN of the test class",
    "LBL_TestSingleAction={0} - Test Single"
})
final class BldActionProvider implements ActionProvider {

    private final BldProject project;

    BldActionProvider(BldProject project) {
        this.project = project;
    }

    @Override
    public String[] getSupportedActions() {
        return new String[]{
            COMMAND_BUILD, COMMAND_REBUILD, COMMAND_CLEAN,
            COMMAND_RUN, COMMAND_TEST, COMMAND_TEST_SINGLE
        };
    }

    @Override
    public boolean isActionEnabled(String command, Lookup context) {
        if (command == null) {
            return false;
        }
        return switch (command) {
            case COMMAND_BUILD, COMMAND_REBUILD, COMMAND_CLEAN, COMMAND_RUN, COMMAND_TEST -> true;
            case COMMAND_TEST_SINGLE -> binaryName(context.lookup(FileObject.class)) != null;
            default -> false;
        };
    }

    @Override
    public void invokeAction(String command, Lookup context) throws IllegalArgumentException {
        if (!isActionEnabled(command, context)) {
            throw new IllegalArgumentException("Unknown or not enabled command " + command); //NOI18N
        }
        String name = project.getModel().name();
        switch (command) {
            case COMMAND_BUILD -> start(command, Bundle.LBL_BuildAction(name), List.of("compile")); //NOI18N
            case COMMAND_REBUILD -> start(command, Bundle.LBL_RebuildAction(name), List.of("clean", "compile")); //NOI18N
            case COMMAND_CLEAN -> start(command, Bundle.LBL_CleanAction(name), List.of("clean")); //NOI18N
            case COMMAND_RUN -> start(command, Bundle.LBL_RunAction(name), List.of("run")); //NOI18N
            case COMMAND_TEST -> start(command, Bundle.LBL_TestAction(name), List.of("test")); //NOI18N
            case COMMAND_TEST_SINGLE ->  {
                String fqcn = binaryName(context.lookup(FileObject.class));
                // base projects have a single plain test main class and
                // their test command takes no options; a plain run
                // executes exactly that class
                List<String> argv = project.getModel().testTakesOptions()
                        ? List.of("test", "--select-class=" + fqcn) //NOI18N
                        : List.of("test"); //NOI18N
                start(command, Bundle.LBL_TestSingleAction(fqcn), argv);
            }
            default -> throw new IllegalArgumentException("Unknown or not enabled command " + command); //NOI18N
        }
    }

    private void start(String action, String displayName, List<String> argv) {
        LifecycleManager.getDefault().saveAll();
        Runnable retrigger = () -> start(action, displayName, argv);
        BldExecutor.StopAction stop = new BldExecutor.StopAction();
        InputOutput io = IOProvider.getDefault().getIO(displayName, new Action[]{stop});
        BldExecutor executor = new BldExecutor(project, action, displayName, argv, io, retrigger, stop);
        stop.setExecutor(executor);
        ExecutionEngine.getDefault().execute(displayName, executor, io);
    }

    /**
     * The fully qualified name of the test class represented by the given
     * file, or {@code null} if it is not under the test source root.
     */
    private String binaryName(FileObject fo) {
        if (fo == null) {
            return null;
        }
        FileObject testRoot = project.getModel().srcTestJava();
        if (testRoot == null || !FileUtil.isParentOf(testRoot, fo)) {
            return null;
        }
        File root = FileUtil.toFile(testRoot);
        File f = FileUtil.toFile(fo);
        if (root == null || f == null) {
            return null;
        }
        String rel = root.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '.');
        if (rel.endsWith(".java")) { //NOI18N
            rel = rel.substring(0, rel.length() - 5);
        }
        return rel;
    }

}
