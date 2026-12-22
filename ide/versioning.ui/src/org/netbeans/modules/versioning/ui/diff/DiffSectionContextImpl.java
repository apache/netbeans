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
package org.netbeans.modules.versioning.ui.diff;

import java.io.File;
import org.netbeans.api.diff.Difference;
import org.netbeans.editor.BaseDocument;
import org.netbeans.modules.versioning.ui.diff.action.DiffSectionContext;
import org.openide.filesystems.FileObject;

record DiffSectionContextImpl(
        FileObject fileObject, File file, Difference difference, String baseText, BaseDocument document
) implements DiffSectionContext {

    @Override
    public FileObject getFileObject() {
        return fileObject;
    }

    @Override
    public File getFile() {
        return file;
    }

    @Override
    public Difference getDifference() {
        return difference;
    }

    @Override
    public String getBaseText() {
        return baseText;
    }

    @Override
    public BaseDocument getDocument() {
        return document;
    }

}
