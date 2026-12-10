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
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Properties;
import org.netbeans.junit.NbTestCase;
import org.openide.util.BaseUtilities;

/**
 * The Felix storage must be empty after the netigso-bundles cache is lost.
 * If files stay in the old storage (for example jars that another JVM holds
 * open on Windows), Felix reuses the stale bundleN folders and installs
 * bundles with the wrong manifest.
 */
public class NetigsoStorageCleanupTest extends NbTestCase {
    private File cacheDir;

    public NetigsoStorageCleanupTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        cacheDir = new File(getWorkDir(), "cache");
        cacheDir.mkdirs();
    }

    public void testCleanStorageDeletesAllStorageFolders() throws Exception {
        touch(new File(cacheDir, "netigso/bundle1/bundle.info"));
        touch(new File(cacheDir, "netigso-2/bundle1/version0.0/bundle.jar"));
        File stampFile = touch(new File(cacheDir, "netigso-bundles"));
        File otherFolder = touch(new File(cacheDir, "netigso-other/keep.txt")).getParentFile();

        String storage = Netigso.cleanStorage(cacheDir);

        assertEquals("netigso", storage);
        assertFalse("old storage deleted", new File(cacheDir, "netigso").exists());
        assertFalse("old numbered storage deleted", new File(cacheDir, "netigso-2").exists());
        assertTrue("stamp file is not a storage folder", stampFile.isFile());
        assertTrue("unrelated folder kept", otherFolder.isDirectory());
    }

    public void testCleanStorageDeletesFoldersLeftByEarlierRename() throws Exception {
        touch(new File(cacheDir, "netigso.deleted/bundle1/bundle.info"));
        touch(new File(cacheDir, "netigso-1.deleted/bundle1/bundle.info"));
        File otherFolder = touch(new File(cacheDir, "other.deleted/keep.txt")).getParentFile();

        String storage = Netigso.cleanStorage(cacheDir);

        assertEquals("netigso", storage);
        assertFalse("renamed storage deleted", new File(cacheDir, "netigso.deleted").exists());
        assertFalse("renamed numbered storage deleted", new File(cacheDir, "netigso-1.deleted").exists());
        assertTrue("unrelated folder kept", otherFolder.isDirectory());
    }

    public void testCleanStorageKeepsFolderThatCannotBeRenamed() throws Exception {
        File info = touch(new File(cacheDir, "netigso/bundle1/bundle.info"));

        String storage = Netigso.cleanStorage(cacheDir, (from, to) -> false);

        assertEquals("netigso-1", storage);
        assertTrue("folder in use is left whole", info.isFile());
        assertFalse("new storage does not exist yet", new File(cacheDir, "netigso-1").exists());
    }

    public void testDeleteStoragesKeepsCurrentStorage() throws Exception {
        touch(new File(cacheDir, "netigso/bundle1/bundle.info"));
        File current = touch(new File(cacheDir, "netigso-1/bundle1/bundle.info"));

        Netigso.deleteStorages(cacheDir, "netigso-1", File::renameTo);

        assertFalse("old storage deleted", new File(cacheDir, "netigso").exists());
        assertTrue("current storage kept", current.isFile());
    }

    public void testCleanStorageSelectsNewFolderWhenFilesStay() throws Exception {
        if (!BaseUtilities.isWindows()) {
            log("Only Windows refuses to delete an open file");
            return;
        }
        File jar = touch(new File(cacheDir, "netigso/bundle1/version0.0/bundle.jar"));
        touch(new File(cacheDir, "netigso/bundle1/bundle.info"));
        RandomAccessFile open = new RandomAccessFile(jar, "r");
        String storage;
        try {
            storage = Netigso.cleanStorage(cacheDir);
        } finally {
            open.close();
        }

        assertEquals("netigso-1", storage);
        assertFalse("new storage has no stale bundle folders", new File(cacheDir, "netigso-1").exists());
        assertTrue("storage in use is left whole", new File(cacheDir, "netigso/bundle1/bundle.info").isFile());
        assertTrue("open jar kept", jar.isFile());
        assertFalse("no renamed folder left", new File(cacheDir, "netigso.deleted").exists());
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

    private static File touch(File f) throws IOException {
        f.getParentFile().mkdirs();
        new FileOutputStream(f).close();
        return f;
    }
}
