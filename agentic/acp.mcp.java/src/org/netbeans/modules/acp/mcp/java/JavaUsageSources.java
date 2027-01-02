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
package org.netbeans.modules.acp.mcp.java;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.lang.model.element.TypeElement;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.TreePathHandle;
import org.netbeans.modules.acp.mcp.tools.refactoring.UsageSources;
import org.openide.filesystems.FileObject;
import org.openide.util.Lookup;
import org.openide.util.lookup.Lookups;
import org.openide.util.lookup.ServiceProvider;

/** The usages of a Java source are those of the types it declares. */
@ServiceProvider(service = UsageSources.class)
public final class JavaUsageSources implements UsageSources {

    @Override
    public List<Lookup> of(FileObject file) throws IOException {
        if (!"text/x-java".equals(file.getMIMEType()) && !"java".equals(file.getExt())) { // NOI18N
            return List.of();
        }
        JavaSource javaSource = JavaSource.forFileObject(file);
        if (javaSource == null) {
            throw new IOException("Could not analyze Java source: " + file.getPath());
        }
        List<Lookup> sources = new ArrayList<>();
        javaSource.runUserActionTask(controller -> {
            if (controller.toPhase(JavaSource.Phase.RESOLVED).compareTo(JavaSource.Phase.RESOLVED) < 0) {
                throw new IOException("Could not resolve Java source: " + file.getPath());
            }
            List<? extends TypeElement> types = controller.getTopLevelElements();
            if (types == null) {
                throw new IOException("Could not resolve Java source: " + file.getPath());
            }
            for (TypeElement type : types) {
                sources.add(Lookups.singleton(
                        TreePathHandle.create(controller.getTrees().getPath(type), controller)));
            }
        }, true);
        return sources;
    }
}
