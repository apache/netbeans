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

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import org.netbeans.api.editor.mimelookup.MimeLookup;
import org.netbeans.api.editor.mimelookup.MimePath;
import org.netbeans.api.editor.settings.SimpleValueNames;
import org.netbeans.api.queries.FileEncodingQuery;
import org.netbeans.modules.diff.builtin.provider.ThreeWayLineMerger;
import org.openide.filesystems.FileObject;
import org.openide.text.ExternalChangeResolver;
import org.openide.util.lookup.ServiceProvider;

/**
 * Merges externally changed text files with unsaved document modifications
 * using a line-based three-way merge.
 */
@ServiceProvider(service = ExternalChangeResolver.class)
public class ExternalChangeResolverImpl implements ExternalChangeResolver {

    private static final Logger LOG = Logger.getLogger(ExternalChangeResolverImpl.class.getName()); // NOI18N

    /**
     * Do not try to merge files larger than this - the merge runs on the
     * event thread and should stay fast.
     */
    private static final long MAX_SIZE = 1024 * 1024;

    @Override
    public MergeResult mergeExternalChange(FileObject file, String base, String docContent) throws IOException {
        if (file == null || base == null || docContent == null || !file.isData()) {
            return null;
        }
        if (!isMergeEnabled()) {
            return null;
        }
        String mime = file.getMIMEType();
        if (mime == null || !mime.startsWith("text/")) { // NOI18N
            return null;
        }
        if (file.getSize() > MAX_SIZE) {
            return null;
        }
        String external = readContent(file);
        if (external == null) {
            return null;
        }
        String merged = ThreeWayLineMerger.merge(base, docContent, external);
        if (merged == null) {
            return null;
        }
        return new MergeResult(external, ThreeWayLineMerger.editsTo(docContent, merged));
    }

    private static String readContent(FileObject file) throws IOException {
        try (InputStream is = file.getInputStream()) {
            return new String(is.readAllBytes(), FileEncodingQuery.getEncoding(file));
        } catch (IOException ex) {
            LOG.log(Level.FINE, "Cannot read externally changed file " + file, ex); // NOI18N
            return null;
        }
    }

    // TODO strong LazyConstant candidate
    private static boolean isMergeEnabled() {
        class LazyConstant {
            private static final AtomicBoolean ENABLED = installListener();
        }
        return LazyConstant.ENABLED.get();
    }

    private static AtomicBoolean installListener() {
        AtomicBoolean enabled = new AtomicBoolean(true);
        Preferences prefs = MimeLookup.getLookup(MimePath.EMPTY).lookup(Preferences.class);
        if (prefs != null) {
            enabled.set(prefs.getBoolean(SimpleValueNames.MERGE_EXTERNAL_CHANGES, true));
            prefs.addPreferenceChangeListener(ev -> enabled.set(prefs.getBoolean(SimpleValueNames.MERGE_EXTERNAL_CHANGES, true)));
        }
        return enabled;
    }
}