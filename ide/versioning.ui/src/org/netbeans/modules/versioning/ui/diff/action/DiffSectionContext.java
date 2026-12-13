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
package org.netbeans.modules.versioning.ui.diff.action;

import java.io.File;
import org.netbeans.api.diff.Difference;
import org.netbeans.editor.BaseDocument;
import org.openide.filesystems.FileObject;

/**
 * Context describing a single diff section (change) in the editor gutter.
 *
 * <p>The context is passed to {@link DiffSectionButtonProvider}s so they can
 * decide whether (and which) button to offer for the section.
 *
 * @since 1.58.0
 */
public interface DiffSectionContext {

    /**
     * @return the file the section belongs to, or null if unknown
     */
    FileObject getFileObject();

    /**
     * @return the file on disk the section belongs to, or null if unknown
     */
    File getFile();

    /**
     * @return the difference (change) the section represents
     */
    Difference getDifference();

    /**
     * @return the full text of the base (first) side of the diff, or null
     *         if the base content is unavailable
     */
    String getBaseText();

    /**
     * @return the editor document of the working (second) side, or null if
     *         the diff is not shown in an editor
     */
    BaseDocument getDocument();

}
