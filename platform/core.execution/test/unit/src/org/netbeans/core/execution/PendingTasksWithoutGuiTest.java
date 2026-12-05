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
package org.netbeans.core.execution;

import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.event.ActionEvent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import javax.swing.AbstractAction;
import org.netbeans.core.startup.CLIOptions;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.actions.ActionManager;
import org.openide.util.RequestProcessor;

/**
 * Without a GUI ({@code --nogui}, as the language server runs, or headless)
 * the pending tasks dialog can neither be shown nor answered. Exit must then
 * wait for the tasks to finish and go on, instead of being refused (the IDE
 * used to stay alive after {@code LifecycleManager.exit()} with a project
 * being scanned).
 */
public class PendingTasksWithoutGuiTest extends NbTestCase {

    public PendingTasksWithoutGuiTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        // the launcher's --nogui; the flag is static and stays off for this VM
        new CLIOptions().cli(new String[] { "--nogui" });
        assertFalse("GUI is off", CLIOptions.isGui());
        MockServices.setServices(NoDialogs.class);
        // NbTestCase sets the property, and it bypasses the pending tasks check
        System.clearProperty("netbeans.full.hack");
    }

    @Override
    protected void tearDown() throws Exception {
        System.setProperty("netbeans.full.hack", "true");
        MockServices.setServices();
        super.tearDown();
    }

    /** Fails the test as soon as a dialog is requested. */
    public static final class NoDialogs extends DialogDisplayer {
        @Override
        public Object notify(NotifyDescriptor descriptor) {
            throw new AssertionError("No dialog without a GUI: " + descriptor.getMessage());
        }

        @Override
        public Dialog createDialog(DialogDescriptor descriptor) {
            throw new AssertionError("No dialog without a GUI: " + descriptor.getTitle());
        }
    }

    /** An action that runs until {@link #release()}. */
    private static final class BlockingAction extends AbstractAction implements Runnable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private RequestProcessor.Task task;

        @Override
        public void actionPerformed(ActionEvent e) {
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException ex) {
                fail("No InterruptedException please");
            }
        }

        @Override
        public void run() {
            ActionManager.getDefault().invokeAction(this, new ActionEvent(this, 0, ""));
        }

        void start() throws InterruptedException {
            task = RequestProcessor.getDefault().post(this);
            started.await();
        }

        void release() {
            release.countDown();
            task.waitFinished();
        }
    }

    public void testClosingWaitsForPendingTasksWithoutGui() throws Exception {
        assertEquals("No tasks now", 0, Install.getPendingTasks().size());
        BlockingAction b = new BlockingAction();
        b.start();
        try {
            assertEquals("One action in progress", 1, Install.getPendingTasks().size());

            Future<Boolean> closing = new RequestProcessor("closing").submit(new Install.Closing());
            try {
                closing.get(1, TimeUnit.SECONDS);
                fail("Closing must wait while a task is pending");
            } catch (TimeoutException ex) {
                // expected: still waiting
            }
            assertFalse("No dialog was requested", closing.isDone());

            // after the approval the modules close: the second hook records, but
            // does not wait for, what is still running
            new Install.Down().run();
            assertFalse("Closing is still waiting", closing.isDone());

            b.release();
            assertEquals("Closing approved once the task has finished", Boolean.TRUE, closing.get(10, TimeUnit.SECONDS));
        } finally {
            b.release();
        }
        assertEquals("Action finished", 0, Install.getPendingTasks().size());
    }

    /** The exit sequence calls the hook from the event queue; waiting there must
     * keep the queue dispatching, or the tasks could never finish. */
    public void testClosingOnEventQueueKeepsDispatching() throws Exception {
        assertEquals("No tasks now", 0, Install.getPendingTasks().size());
        BlockingAction b = new BlockingAction();
        b.start();
        try {
            final Object[] result = new Object[1];
            final CountDownLatch returned = new CountDownLatch(1);
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    try {
                        result[0] = new Install.Closing().call();
                    } catch (Exception ex) {
                        result[0] = ex;
                    }
                    returned.countDown();
                }
            });
            assertFalse("Closing waits while a task is pending", returned.await(1, TimeUnit.SECONDS));

            final CountDownLatch dispatched = new CountDownLatch(1);
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    dispatched.countDown();
                }
            });
            assertTrue("Events are dispatched while waiting", dispatched.await(5, TimeUnit.SECONDS));

            b.release();
            assertTrue("Closing returned once the task has finished", returned.await(10, TimeUnit.SECONDS));
            assertEquals(Boolean.TRUE, result[0]);
        } finally {
            b.release();
        }
        new Install.Down().run(); // nothing pending: returns at once
        assertEquals("Action finished", 0, Install.getPendingTasks().size());
    }
}
