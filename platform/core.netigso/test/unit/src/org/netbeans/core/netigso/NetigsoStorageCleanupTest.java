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
package org.netbeans.core.netigso;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.Properties;
import org.netbeans.junit.NbTestCase;

/**
 * The name of the Felix storage folder is kept in the netigso-bundles cache,
 * so that the next start uses the same folder.
 */
public class NetigsoStorageCleanupTest extends NbTestCase {
    public NetigsoStorageCleanupTest(String name) {
        super(name);
    }

    public void testStorageNameIsReadFromCacheProperties() {
        Properties p = new Properties();
        p.setProperty("org.foo", "org.foo");
        p.setProperty(Netigso.STORAGE_KEY, "netigso-3");

        assertEquals("netigso-3", Netigso.readStorageName(p));
        assertNull("key is not a bundle", p.getProperty(Netigso.STORAGE_KEY));
        assertEquals("bundles kept", "org.foo", p.getProperty("org.foo"));
    }

    public void testStorageNameDefaultsForOldOrInvalidCache() {
        assertEquals("cache written before the fix", "netigso", Netigso.readStorageName(new Properties()));
        Properties p = new Properties();
        p.setProperty(Netigso.STORAGE_KEY, "../userdir");
        assertEquals("only netigso folders are accepted", "netigso", Netigso.readStorageName(p));
    }

    public void testFlushCachesWritesStorageName() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream os = new DataOutputStream(bytes);
        new Netigso().flushCaches(os);
        os.close();

        Properties p = new Properties();
        p.load(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals("netigso", p.getProperty(Netigso.STORAGE_KEY));
    }
}
