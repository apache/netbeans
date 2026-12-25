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

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.AbstractAction;
import javax.swing.Action;
import org.netbeans.spi.project.ui.support.BuildExecutionSupport;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.ImageUtilities;
import org.openide.util.NbBundle.Messages;
import org.openide.windows.InputOutput;

/**
 * Executes a bld command line as a process in a background thread, pumping
 * stdout/stderr into the given console and reporting progress through
 * {@link BuildExecutionSupport} (same pattern as the Maven command line
 * executor).
 *
 * @author mbien
 */
final class BldExecutor implements Runnable {

    private static final Logger LOGGER = Logger.getLogger(BldExecutor.class.getName());

    private final BldProject project;
    private final String action;
    private final String displayName;
    private final List<String> argv;
    private final InputOutput io;
    private final Runnable retrigger;
    private final StopAction stopAction;
    private final BldItem item;
    private volatile Process process;
    private volatile int result = -1;

    BldExecutor(BldProject project, String action, String displayName, List<String> argv,
            InputOutput io, Runnable retrigger, StopAction stopAction) {
        this.project = project;
        this.action = action;
        this.displayName = displayName;
        this.argv = argv;
        this.io = io;
        this.retrigger = retrigger;
        this.stopAction = stopAction;
        this.item = new BldItem();
    }

    /** The process exit code, or {@code -1} if not finished yet. */
    int result() {
        return result;
    }

    @Override
    public void run() {
        BuildExecutionSupport.registerRunningItem(item);
        setStopRunning(true);
        try {
            List<String> cmd = project.bldCommand(argv.toArray(String[]::new));
            io.getOut().println(String.join(" ", cmd));
            int exit = -1;
            try {
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(FileUtil.toFile(project.getProjectDirectory()));
                pb.redirectErrorStream(true);
                putJavaFirstOnPath(pb, BldProjectSettings.getHomeDir(project.activePlatform()));
                Process p = pb.start();
                process = p;
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        io.getOut().println(line);
                    }
                }
                exit = p.waitFor();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                io.getErr().println("Interrupted"); //NOI18N
            } catch (IOException ex) {
                LOGGER.log(Level.FINE, "bld execution failed", ex);
                io.getErr().println(ex.getMessage());
            } finally {
                process = null;
            }
            result = exit;
            if (exit != 0) {
                io.getErr().println("Process exited with code " + exit + "."); //NOI18N
            }
        } finally {
            setStopRunning(false);
            // closing the output stream changes the output tab's state to stopped
            io.getOut().close();
            BuildExecutionSupport.registerFinishedItem(item);
            project.getModel().scheduleRefresh();
        }
    }

    private void stop() {
        Process p = process;
        if (p != null) {
            p.destroy();
        }
    }

    /**
     * Enables or disables the stop button on the output tab. Runs on the
     * event queue (unless already on it or headless), as it touches a
     * Swing action.
     */
    private void setStopRunning(boolean running) {
        if (stopAction == null) {
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        Runnable r = () -> stopAction.setRunning(running);
        if (EventQueue.isDispatchThread()) {
            r.run();
        } else {
            EventQueue.invokeLater(r);
        }
    }

    /**
     * Prepends the {@code bin} directory of the given Java home to the
     * child's {@code PATH}: the processes bld forks for {@code run} and
     * {@code test} resolve their {@code java} through {@code PATH}, so they
     * use the same JDK the wrapper (the build) runs on.
     */
    private static void putJavaFirstOnPath(ProcessBuilder pb, File javaHome) {
        if (javaHome == null) {
            return;
        }
        String javaBin = javaHome.getPath() + File.separator + "bin"; //NOI18N
        // The environment key is case-sensitive on Unix ("PATH") but not on
        // Windows ("Path"). Reuse the existing key if present, else default.
        String key = findPathKey(pb.environment());
        String path = pb.environment().get(key);
        pb.environment().put(key, javaBin + File.pathSeparator + (path != null ? path : "")); //NOI18N
    }

    private static String findPathKey(Map<String, String> env) {
        for (String k : env.keySet()) {
            if ("path".equalsIgnoreCase(k)) { //NOI18N
                return k;
            }
        }
        return File.pathSeparatorChar == ';' ? "Path" : "PATH"; //NOI18N
    }

    /**
     * The stop button shown on the execution's output tab. It is enabled
     * while the process runs and, when invoked, destroys the process. The
     * executor is wired in after construction (the tab is created before the
     * executor that owns the process).
     */
    static final class StopAction extends AbstractAction {

        private volatile BldExecutor executor;

        @Messages({
            "LBL_Stop=Stop",
            "TT_Stop=Stop the currently executing build"
        })
        @SuppressWarnings("OverridableMethodCallInConstructor")
        StopAction() {
            putValue(Action.SMALL_ICON, ImageUtilities.loadImageIcon("org/netbeans/modules/bld/resources/stop.png", false)); //NOI18N
            putValue(Action.NAME, Bundle.LBL_Stop());
            putValue(Action.SHORT_DESCRIPTION, Bundle.TT_Stop());
            setEnabled(false);
        }

        void setExecutor(BldExecutor executor) {
            this.executor = executor;
        }

        void setRunning(boolean running) {
            setEnabled(running);
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            BldExecutor ex = executor;
            if (ex != null) {
                setEnabled(false);
                ex.stop();
            }
        }

    }

    /** The item shown in the Build window (and history) for this execution. */
    private final class BldItem implements BuildExecutionSupport.ActionItem {

        @Override
        public String getDisplayName() {
            return displayName;
        }

        @Override
        public void repeatExecution() {
            retrigger.run();
        }

        @Override
        public boolean isRunning() {
            return process != null;
        }

        @Override
        public void stopRunning() {
            stop();
        }

        @Override
        public String getAction() {
            return action;
        }

        @Override
        public FileObject getProjectDirectory() {
            return project.getProjectDirectory();
        }

        @Override
        public int hashCode() {
            return 41 * getAction().hashCode() + getProjectDirectory().hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null || getClass() != obj.getClass()) {
                return false;
            }
            BldItem other = (BldItem) obj;
            return getAction().equals(other.getAction())
                    && Objects.equals(getProjectDirectory(), other.getProjectDirectory());
        }

    }

}
