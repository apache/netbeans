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

package org.openide.text;

import java.awt.GraphicsEnvironment;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.VetoableChangeListener;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.swing.text.StyledDocument;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import junit.framework.Test;
import junit.framework.TestSuite;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.openide.DialogDescriptor;
import org.openide.DialogDisplayer;
import org.openide.NotifyDescriptor;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.LocalFileSystem;
import org.openide.util.Lookup;
import org.openide.util.lookup.AbstractLookup;
import org.openide.util.lookup.InstanceContent;
import org.openide.windows.CloneableOpenSupport;
import org.openide.windows.CloneableTopComponent;

/**
 * Externally changed file of a modified document is merged by a registered
 * {@link ExternalChangeResolver} instead of asking the user to reload.
 */
public class ExternalChangeMergeTest extends NbTestCase implements CloneableEditorSupport.Env {

    public static Test suite() {
        return GraphicsEnvironment.isHeadless() ? new TestSuite() : new TestSuite(ExternalChangeMergeTest.class);
    }

    static {
        System.setProperty("org.openide.windows.DummyWindowManager.VISIBLE", "false"); // NOI18N
    }

    /** the support to work with */
    private CES support;
    private FileObject fo;

    // Env variables
    private String content = "a\n"; // NOI18N
    private Date date = new Date(1000);
    private boolean modified = false;
    private final List<PropertyChangeListener> propL = new ArrayList<>();
    private VetoableChangeListener vetoL;

    private static ExternalChangeMergeTest RUNNING;

    public ExternalChangeMergeTest(String testName) {
        super(testName);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MockServices.setServices(DD.class, StubResolver.class);
        StubResolver.calls = 0;
        StubResolver.baseArg = null;
        StubResolver.docArg = null;
        StubResolver.next = null;
        DD.message = null;

        clearWorkDir();
        LocalFileSystem fs = new LocalFileSystem();
        fs.setRootDirectory(getWorkDir());
        fo = fs.getRoot().createData("test", "txt");

        content = "a\n"; // NOI18N
        date = new Date(1000);
        modified = false;

        InstanceContent ic = new InstanceContent();
        ic.add(fo);
        support = new CES(this, new AbstractLookup(ic));
        RUNNING = this;
    }

    public void testMergeExternalChange() throws Exception {
        StyledDocument doc = support.openDocument();
        assertFalse("Not modified", support.isModified());

        doc.insertString(doc.getLength(), "user\n", null);
        assertTrue("Modified after edit", support.isModified());

        // document "a\nuser\n" gets "ext\n" inserted after the first line
        StubResolver.next = new ExternalChangeResolver.MergeResult("a\next\n",
            List.of(new ExternalChangeResolver.Edit(2, 0, "ext\n")));

        // external change of the file
        content = "a\next\n"; // NOI18N
        Date newDate = new Date(2000);
        fireTime(date, newDate);
        waitEQ();

        assertEquals("Merged content", "a\next\nuser\n", doc.getText(0, doc.getLength()));
        assertTrue("Still modified", support.isModified());
        assertEquals("Resolver called once", 1, StubResolver.calls);
        assertEquals("Base content", "a\n", StubResolver.baseArg);
        assertEquals("Document content", "a\nuser\n", StubResolver.docArg);
        assertNull("No dialog asked", DD.message);
    }

    public void testUnmodifiedDocumentUpdated() throws Exception {
        StyledDocument doc = support.openDocument();
        assertFalse("Not modified", support.isModified());
        assertFalse("No undo", support.getUndoRedo().canUndo());

        // document "a\n" gets "ext\n" inserted after the first line
        StubResolver.next = new ExternalChangeResolver.MergeResult("a\next\n",
            List.of(new ExternalChangeResolver.Edit(2, 0, "ext\n")));

        // external change of the file
        content = "a\next\n"; // NOI18N
        Date newDate = new Date(2000);
        fireTime(date, newDate);
        waitEQ();

        assertEquals("Updated content", "a\next\n", doc.getText(0, doc.getLength()));
        assertFalse("Still unmodified", support.isModified());
        assertFalse("Update is not undoable", support.getUndoRedo().canUndo());
        assertEquals("Resolver called once", 1, StubResolver.calls);
        assertEquals("Base content", "a\n", StubResolver.baseArg);
        assertEquals("Document content", "a\n", StubResolver.docArg);
        assertNull("No dialog asked", DD.message);
    }

    public void testUnmodifiedConflictFallsBackToReload() throws Exception {
        StyledDocument doc = support.openDocument();
        assertFalse("Not modified", support.isModified());

        StubResolver.next = null; // conflict

        // external change of the file
        content = "a\next\n"; // NOI18N
        Date newDate = new Date(2000);
        fireTime(date, newDate);
        waitForContent(doc, "a\next\n"); // NOI18N

        assertEquals("Reloaded content", "a\next\n", doc.getText(0, doc.getLength())); // NOI18N
        assertFalse("Still unmodified after reload", support.isModified());
        assertEquals("Resolver called once", 1, StubResolver.calls);
        assertNull("No dialog asked", DD.message);
    }

    public void testConflictFallsBackToDialog() throws Exception {
        StyledDocument doc = support.openDocument();
        doc.insertString(doc.getLength(), "user\n", null);
        assertTrue("Modified after edit", support.isModified());

        StubResolver.next = null; // conflict

        Date newDate = new Date(2000);
        fireTime(date, newDate);
        waitEQ();

        assertEquals("Unchanged content", "a\nuser\n", doc.getText(0, doc.getLength()));
        assertEquals("Resolver called once", 1, StubResolver.calls);
        assertNotNull("Dialog asked", DD.message);
    }

    public void testNoResolverFallsBackToDialog() throws Exception {
        MockServices.setServices(DD.class); // no resolver registered
        StyledDocument doc = support.openDocument();
        doc.insertString(doc.getLength(), "user\n", null);
        assertTrue("Modified after edit", support.isModified());

        Date newDate = new Date(2000);
        fireTime(date, newDate);
        waitEQ();

        assertEquals("Unchanged content", "a\nuser\n", doc.getText(0, doc.getLength()));
        assertEquals("Resolver not called", 0, StubResolver.calls);
        assertNotNull("Dialog asked", DD.message);
    }

    //
    // Helpers
    //

    private void fireTime(Date oldDate, Date newDate) {
        List<PropertyChangeListener> ls;
        synchronized (this) {
            ls = new ArrayList<>(propL);
        }
        PropertyChangeEvent ev = new PropertyChangeEvent(this, CloneableEditorSupport.Env.PROP_TIME, oldDate, newDate);
        for (PropertyChangeListener l : ls) {
            l.propertyChange(ev);
        }
    }

    private void waitEQ() throws InterruptedException, java.lang.reflect.InvocationTargetException {
        javax.swing.SwingUtilities.invokeAndWait(new Runnable() {
            @Override
            public void run() {
            }
        });
    }

    /**
     * Waits for the document content to reach the expected value (the
     * fallback reload task runs asynchronously in the test harness).
     */
    private void waitForContent(StyledDocument doc, String expected) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            waitEQ();
            if (expected.equals(doc.getText(0, doc.getLength()))) {
                return;
            }
            Thread.sleep(50);
        }
        fail("Timed out waiting for content " + expected);
    }

    //
    // Implementation of the CloneableEditorSupport.Env
    //

    @Override
    public synchronized void addPropertyChangeListener(PropertyChangeListener l) {
        propL.add(l);
    }

    @Override
    public synchronized void removePropertyChangeListener(PropertyChangeListener l) {
        propL.remove(l);
    }

    @Override
    public synchronized void addVetoableChangeListener(VetoableChangeListener l) {
        assertNull("This is the first veto listener", vetoL);
        vetoL = l;
    }

    @Override
    public synchronized void removeVetoableChangeListener(VetoableChangeListener l) {
        assertEquals("Removing the right veto one", l, vetoL);
        vetoL = null;
    }

    @Override
    public CloneableOpenSupport findCloneableOpenSupport() {
        return RUNNING.support;
    }

    @Override
    public String getMimeType() {
        return "text/plain"; // NOI18N
    }

    @Override
    public Date getTime() {
        return date;
    }

    @Override
    public InputStream inputStream() throws IOException {
        return new ByteArrayInputStream(content.getBytes());
    }

    @Override
    public OutputStream outputStream() throws IOException {
        throw new IOException("Not implemented");
    }

    @Override
    public boolean isValid() {
        return true;
    }

    @Override
    public boolean isModified() {
        return modified;
    }

    @Override
    public void markModified() throws IOException {
        modified = true;
    }

    @Override
    public void unmarkModified() {
        modified = false;
    }

    /**
     * Stub resolver returning the pre-configured result.
     */
    public static final class StubResolver implements ExternalChangeResolver {
        static int calls;
        static String baseArg;
        static String docArg;
        static MergeResult next;

        @Override
        public MergeResult mergeExternalChange(FileObject file, String base, String docContent) {
            calls++;
            baseArg = base;
            docArg = docContent;
            return next;
        }
    }

    /**
     * Our own dialog displayer.
     */
    public static final class DD extends DialogDisplayer {
        static Object message;

        @Override
        public java.awt.Dialog createDialog(DialogDescriptor descriptor) {
            throw new IllegalStateException("Not implemented");
        }

        @Override
        public Object notify(NotifyDescriptor descriptor) {
            message = descriptor.getMessage();
            return NotifyDescriptor.NO_OPTION;
        }
    }

    /**
     * Implementation of the CES.
     */
    private static final class CES extends CloneableEditorSupport {
        CES(Env env, Lookup l) {
            super(env, l);
        }

        public CloneableTopComponent.Ref getRef() {
            return allEditors;
        }

        @Override
        protected String messageName() {
            return "Name"; // NOI18N
        }

        @Override
        protected String messageOpened() {
            return "Opened"; // NOI18N
        }

        @Override
        protected String messageOpening() {
            return "Opening"; // NOI18N
        }

        @Override
        protected String messageSave() {
            return "Save"; // NOI18N
        }

        @Override
        protected String messageToolTip() {
            return "ToolTip"; // NOI18N
        }
    }
}
