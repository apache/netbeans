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

import java.io.IOException;
import java.util.List;
import org.openide.filesystems.FileObject;

/**
 * Resolves externally changed files of documents that have unsaved modifications.
 *
 * <p>When the file backing an open, modified document is changed externally,
 * the editor by default asks the user to reload the document which discards
 * the unsaved changes. An implementation registered in the default
 * {@link org.openide.util.Lookup} may instead merge the external change with
 * the unsaved document content.
 *
 * <p>When no implementation is registered or it reports a conflict the
 * original "reload it?" behavior is kept.
 *
 * @since org.openide.text 6.105
 */
public interface ExternalChangeResolver {

    /**
     * Attempts to merge the externally changed file content with the unsaved
     * document content.
     *
     * @param file the file that has been externally changed
     * @param base the content of the file at the last known synchronization
     *        point (document load or save), {@code null} when unknown
     * @param docContent the current unsaved content of the document
     * @return the merge result or {@code null} when the external change
     *         cannot be merged without a conflict
     */
    MergeResult mergeExternalChange(FileObject file, String base, String docContent) throws IOException;

    /**
     * The result of a successful external change merge.
     *
     * @since org.openide.text 6.105
     */
    record MergeResult(String newBase, List<Edit> edits) { }

    /**
     * A single edit to be applied to the document content to turn it into
     * the merged content: replaces the {@code length} characters starting
     * at {@code offset} with {@code text}. Offsets refer to the document
     * content passed to {@link #mergeExternalChange} and the list of edits
     * is in ascending offset order without overlapping ranges.
     *
     * @since org.openide.text 6.105
     */
    record Edit(int offset, int length, String text) { }
}
