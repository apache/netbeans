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

package org.netbeans.modules.diff;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.prefs.Preferences;
import javax.swing.SwingUtilities;
import org.netbeans.api.editor.mimelookup.MimePath;
import org.netbeans.api.editor.mimelookup.test.MockMimeLookup;
import org.netbeans.api.editor.settings.SimpleValueNames;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.openide.filesystems.FileLock;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.filesystems.MIMEResolver;
import org.openide.text.ExternalChangeResolver;
import org.openide.util.NbPreferences;
import org.openide.util.lookup.Lookups;

/**
 * Test of the editor options gate in {@link ExternalChangeResolverImpl}.
 */
public final class ExternalChangeResolverImplTest extends NbTestCase {

    public ExternalChangeResolverImplTest(String name) {
        super(name);
    }

    // Disjoint changes, so the merge is conflict-free
    // (same input as ThreeWayLineMergerTest#testDisjointChanges)
    private static final String BASE = "1\n2\n3\n4\n5\n";
    private static final String DOC = "1\n2X\n3\n4\n5\n";
    private static final String EXTERNAL = "1\n2\n3\n4X\n5\n";
    private static final String MERGED = "1\n2X\n3\n4X\n5\n";

    private static final Preferences PREFS =
        NbPreferences.forModule(ExternalChangeResolverImplTest.class);

    private ExternalChangeResolverImpl resolver;
    private FileObject externalFile;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MockServices.setServices(MockMimeLookup.class, TestMimeResolver.class);
        MockMimeLookup.setLookup(MimePath.EMPTY, Lookups.fixed(PREFS));
        clearAndAwait();
        resolver = new ExternalChangeResolverImpl();

        FileObject root = FileUtil.createMemoryFileSystem().getRoot();
        externalFile = root.createData("merge.txt");
        try (FileLock lock = externalFile.lock()) {
            try (OutputStream os = externalFile.getOutputStream(lock)) {
                os.write(EXTERNAL.getBytes(StandardCharsets.UTF_8));
            }
            externalFile.refresh();
        }
    }

    @Override
    protected void tearDown() throws Exception {
        clearAndAwait();
        super.tearDown();
    }

    public void testMergeByDefault() throws Exception {
        assertMerged(resolver.mergeExternalChange(externalFile, BASE, DOC));
    }

    public void testMergeWhenEnabled() throws Exception {
        putAndAwait(SimpleValueNames.MERGE_EXTERNAL_CHANGES, true);
        assertMerged(resolver.mergeExternalChange(externalFile, BASE, DOC));
    }

    public void testNoMergeWhenDisabled() throws Exception {
        putAndAwait(SimpleValueNames.MERGE_EXTERNAL_CHANGES, true);
        assertMerged(resolver.mergeExternalChange(externalFile, BASE, DOC));
        // the cached state must be updated by the preference change listener
        putAndAwait(SimpleValueNames.MERGE_EXTERNAL_CHANGES, false);
        assertNull(resolver.mergeExternalChange(externalFile, BASE, DOC));
    }

    /**
     * Puts the preference and waits for the change event to be processed.
     * The JDK dispatches preference change events on the event dispatch
     * thread, which the test thread would otherwise race with.
     */
    private static void putAndAwait(String key, boolean value) throws Exception {
        PREFS.putBoolean(key, value);
        awaitEdt();
    }

    private static void clearAndAwait() throws Exception {
        PREFS.clear();
        awaitEdt();
    }

    private static void awaitEdt() throws Exception {
        // a no-op queued behind the (already posted) change event
        SwingUtilities.invokeAndWait(() -> { });
    }

    private void assertMerged(ExternalChangeResolver.MergeResult result) {
        assertNotNull(result);
        assertEquals(EXTERNAL, result.newBase());
        StringBuilder sb = new StringBuilder(DOC);
        // apply from the end so the earlier offsets stay valid
        for (int i = result.edits().size() - 1; i >= 0; i--) {
            ExternalChangeResolver.Edit e = result.edits().get(i);
            sb.replace(e.offset(), e.offset() + e.length(), e.text());
        }
        assertEquals(MERGED, sb.toString());
    }

    /**
     * Resolves the MIME type of the test file, so the resolver's
     * text-only check passes without the real MIME registry.
     */
    public static final class TestMimeResolver extends MIMEResolver {

        public TestMimeResolver() {
            super("text/x-test"); // NOI18N
        }

        @Override
        public String findMIMEType(FileObject fo) {
            return "text/x-test"; // NOI18N
        }
    }
}