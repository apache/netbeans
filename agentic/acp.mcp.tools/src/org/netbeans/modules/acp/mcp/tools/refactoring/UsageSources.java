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
package org.netbeans.modules.acp.mcp.tools.refactoring;

import java.io.IOException;
import java.util.List;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;

/**
 * What the usages of a file are the usages of, besides the file itself: the
 * elements it declares in its language, such as the types of a Java source.
 * Registered in the default lookup by the module of a language, so that the
 * generic tools need none.
 */
public interface UsageSources {

    /**
     * @return the lookups of the elements of the file to find the usages of,
     *         empty if the file is not in this language
     * @throws IOException if the file cannot be analyzed
     */
    List<Lookup> of(FileObject file) throws IOException;
}
