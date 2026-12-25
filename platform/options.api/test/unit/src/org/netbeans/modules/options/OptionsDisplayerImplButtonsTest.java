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
package org.netbeans.modules.options;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.netbeans.junit.NbTestCase;
import org.openide.filesystems.FileChangeListener;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;

/**
 * Config FS events must not touch Swing on the delivering thread, must not
 * run on the EDT synchronously, and bursts of events must be coalesced.
 */
public class OptionsDisplayerImplButtonsTest extends NbTestCase {

    private OptionsDisplayerImpl impl;

    public OptionsDisplayerImplButtonsTest(String name) {
        super(name);
    }

    @Override
    protected void tearDown() throws Exception {
        if (impl != null) {
            FileChangeListener fcl = (FileChangeListener) field("fcl").get(impl);
            FileUtil.getConfigRoot().getFileSystem().removeFileChangeListener(fcl);
        }
        super.tearDown();
    }

    public void testFSEventsUpdateButtonsOnEDTCoalesced() throws Exception {
        impl = new OptionsDisplayerImpl(false);
        RecordingButton classic = new RecordingButton();
        RecordingButton export = new RecordingButton();
        RecordingButton imp = new RecordingButton();
        field("bClassic").set(impl, classic);
        field("btnExport").set(impl, export);
        field("btnImport").set(impl, imp);

        // Keep the EDT busy: FS event delivery must not wait for it.
        final CountDownLatch edtBlocked = new CountDownLatch(1);
        final CountDownLatch releaseEdt = new CountDownLatch(1);
        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                edtBlocked.countDown();
                try {
                    releaseEdt.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        assertTrue(edtBlocked.await(10, TimeUnit.SECONDS));

        final AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread fsThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    FileObject folder = FileUtil.createFolder(FileUtil.getConfigRoot(), "OptionsDisplayerImplButtonsTest");
                    for (int i = 0; i < 20; i++) {
                        folder.createData("f" + i);
                    }
                } catch (Throwable t) {
                    failure.set(t);
                }
            }
        }, "fs-event-thread");
        fsThread.start();
        fsThread.join(10000);
        assertFalse("FS event delivery blocked while the EDT was busy", fsThread.isAlive());
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        assertEquals("no Swing call on the FS event thread", 0, classic.calls() + export.calls() + imp.calls());

        releaseEdt.countDown();
        impl.updateButtonsTask.waitFinished();
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                // flush pending EDT updates
            }
        });

        for (RecordingButton b : new RecordingButton[] {classic, export, imp}) {
            assertEquals("burst of events coalesced into one update", 1, b.calls());
            assertTrue("setVisible called on the EDT", b.allOnEDT());
        }
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field f = OptionsDisplayerImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static final class RecordingButton extends JButton {
        private static final long serialVersionUID = 1L;
        private final transient List<Boolean> onEDT = Collections.synchronizedList(new ArrayList<Boolean>());

        @Override
        public void setVisible(boolean visible) {
            onEDT.add(SwingUtilities.isEventDispatchThread());
            super.setVisible(visible);
        }

        int calls() {
            return onEDT.size();
        }

        boolean allOnEDT() {
            synchronized (onEDT) {
                return !onEDT.contains(Boolean.FALSE);
            }
        }
    }
}
