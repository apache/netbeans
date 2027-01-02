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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Vector;
import org.apache.tools.ant.BuildEvent;
import org.apache.tools.ant.BuildListener;
import org.apache.tools.ant.Project;
import org.apache.tools.ant.Target;
import org.apache.tools.ant.Task;
import org.apache.tools.ant.taskdefs.optional.junit.JUnitTask;

/**
 * Collapses the build log on GitHub Actions into expandable sections:
 * one group per module build (the generated {@code all-*} targets, see
 * {@link InsertModuleAllTargets}) and one per JUnit test suite (the
 * {@code Testsuite: } line of the {@code brief} formatter).
 * A no-op outside of GitHub Actions.
 *
 * @author Jaroslav Tulach
 */
public final class GithubActionsLogListener extends Task implements BuildListener {

    /** Prefix written by the brief JUnit formatter at the start of a suite. */
    private static final String TESTSUITE_PREFIX = "Testsuite: ";

    private enum Kind {
        /** Group around a module build (a generated all-* target). */
        MODULE,
        /** Group around a single JUnit test suite. */
        SUITE
    }

    /** One open group. */
    private static final class Entry {
        final Kind kind;
        /** For MODULE: the target which opened the group, closed by identity. */
        final Object owner;
        Entry(Kind kind, Object owner) {
            this.kind = kind;
            this.owner = owner;
        }
    }

    private final Deque<Entry> openGroups = new ArrayDeque<>();

    /**
     * Registers the listener at the front of the project's listener
     * list so that it sees each line before the default AntLogger
     * echoes it: the suite group has to open on the very
     * {@code Testsuite: } line. No-op if already registered.
     */
    @Override
    public void execute() {
        if (!GithubActionsGroup.isGitHubActions()) {
            log("Not on GitHub Actions, build log grouping disabled", Project.MSG_DEBUG);
            return;
        }
        Project project = getProject();
        // a snapshot copy of the current listener list
        Vector<BuildListener> listeners = project.getBuildListeners();
        for (BuildListener listener : listeners) {
            if (listener.getClass().getName().equals(GithubActionsLogListener.class.getName())) {
                return;
            }
        }
        for (BuildListener listener : listeners) {
            project.removeBuildListener(listener);
        }
        project.addBuildListener(this);
        for (BuildListener listener : listeners) {
            project.addBuildListener(listener);
        }
        log("GitHub Actions build log grouping enabled", Project.MSG_DEBUG);
    }

    @Override
    public void buildStarted(BuildEvent ev) {
    }

    @Override
    public void buildFinished(BuildEvent ev) {
        // close anything left open, e.g. after a crash without taskFinished
        Entry entry;
        while (true) {
            synchronized (openGroups) {
                entry = openGroups.poll();
            }
            if (entry == null) {
                return;
            }
            GithubActionsGroup.print("::endgroup::");
        }
    }

    @Override
    public void targetStarted(BuildEvent ev) {
    }

    @Override
    public void targetFinished(BuildEvent ev) {
    }

    @Override
    public void taskStarted(BuildEvent ev) {
        Target current = ev.getTarget();
        if (!current.getName().startsWith("all-")) {
            return;
        }
        boolean open;
        synchronized (openGroups) {
            Entry top = openGroups.peek();
            open = top == null || top.kind != Kind.MODULE || top.owner != current;
            if (open) {
                openGroups.push(new Entry(Kind.MODULE, current));
            }
        }
        if (open) {
            String label = current.getDescription();
            if (label == null) {
                label = current.getName();
            }
            GithubActionsGroup.print("::group::" + label);
        }
    }

    @Override
    public void taskFinished(BuildEvent ev) {
        Task task = ev.getTask();
        Entry entry;
        synchronized (openGroups) {
            Entry top = openGroups.peek();
            if ("junit".equals(task.getTaskName())) {
                // close the suite of this run, if any
                if (top != null && top.kind == Kind.SUITE) {
                    entry = openGroups.pop();
                } else {
                    entry = null;
                }
            } else if (top != null && top.kind == Kind.MODULE
                    && top.owner == ev.getTarget()
                    && isLastTask((Target) top.owner, task)) {
                entry = openGroups.pop();
            } else {
                entry = null;
            }
        }
        if (entry != null) {
            GithubActionsGroup.print("::endgroup::");
        }
    }

    private static boolean isLastTask(Target target, Task task) {
        Task[] tasks = target.getTasks();
        return tasks.length > 0 && task == tasks[tasks.length - 1];
    }

    @Override
    public void messageLogged(BuildEvent ev) {
        Task task = ev.getTask();
        if (!(task instanceof JUnitTask)) {
            return;
        }
        String message = ev.getMessage();
        if (message == null || !message.startsWith(TESTSUITE_PREFIX)) {
            return;
        }
        Entry entry;
        synchronized (openGroups) {
            Entry top = openGroups.peek();
            if (top != null && top.kind == Kind.SUITE) {
                entry = openGroups.pop();
            } else {
                entry = null;
            }
            openGroups.push(new Entry(Kind.SUITE, null));
        }
        if (entry != null) {
            GithubActionsGroup.print("::endgroup::");
        }
        GithubActionsGroup.print("::group::" + message.substring(TESTSUITE_PREFIX.length()));
    }
}