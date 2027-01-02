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
package org.netbeans.modules.j2ee.jpa.verification;

import java.util.HashMap;
import java.util.Map;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.modules.j2ee.persistence.api.EntityClassScope;
import org.netbeans.modules.j2ee.persistence.spi.EntityClassScopeFactory;
import org.netbeans.modules.j2ee.persistence.spi.EntityClassScopeProvider;
import org.netbeans.modules.j2ee.persistence.spi.support.EntityMappingsMetadataModelHelper;
import org.openide.filesystems.FileObject;
import org.openide.util.lookup.ServiceProvider;

/**
 * Provides the JPA metadata model for test sources, one model per source root.
 */
@ServiceProvider(service = EntityClassScopeProvider.class)
public class TestEntityClassScopeProvider implements EntityClassScopeProvider {

    private final Map<FileObject, EntityClassScope> scopes = new HashMap<>();

    @Override
    public synchronized EntityClassScope findEntityClassScope(FileObject fo) {
        ClassPath source = ClassPath.getClassPath(fo, ClassPath.SOURCE);
        FileObject root = source != null ? source.findOwnerRoot(fo) : null;
        if (root == null) {
            return null;
        }
        return scopes.computeIfAbsent(root, r -> {
            EntityMappingsMetadataModelHelper helper = EntityMappingsMetadataModelHelper.create(
                    ClassPath.getClassPath(r, ClassPath.BOOT),
                    ClassPath.getClassPath(r, ClassPath.COMPILE),
                    source);
            return EntityClassScopeFactory.createEntityClassScope(helper::getDefaultEntityMappingsModel);
        });
    }
}
