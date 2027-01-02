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
package org.netbeans;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Startup cache of the package directories of each jar, so that
 * {@link JarClassLoader} can build its resource index without opening jars.
 * Like the other caches of {@link Stamps#getModulesJARs()}, it is dropped as
 * a whole when a cluster's {@code .lastModified} changes, which anything that
 * changes a module jar (build, autoupdate) must touch.
 * Nothing watches a jar outside the clusters, such as a patch from a
 * {@code netbeans.patches.*} property or the temporary copy of a reloadable
 * module, so such a jar is not cached and gets listed in every session.
 */
final class ResourceIndexCache implements Stamps.Updater {
    private static final Logger LOG = Logger.getLogger(ResourceIndexCache.class.getName());
    private static volatile ResourceIndexCache instance;

    private static final String CACHE = "resource-index.dat"; // NOI18N

    static void initialize(Stamps stamps) {
        instance = new ResourceIndexCache(stamps, CACHE, stamps.asStream(CACHE));
    }

    /** For tests: replaces the cache in use, or turns caching off with {@code null}. */
    static void setInstance(ResourceIndexCache cache) {
        instance = cache;
    }

    /** @return the cached directories of {@code jar}, or {@code null} if not cached */
    static String[] find(File jar) {
        ResourceIndexCache c = instance;
        return c == null ? null : c.findImpl(jar);
    }

    /**
     * Records the directories of {@code jar}, to be saved with the next cache
     * flush. Ignores a jar outside the clusters.
     */
    static void store(File jar, Collection<String> keys) {
        ResourceIndexCache c = instance;
        if (c != null) {
            c.storeImpl(jar, keys);
        }
    }

    private final Stamps stamps;
    private final String cacheName;
    /** Read from disk; never modified. */
    private final Map<String, String[]> loaded;
    /** Listed in this session; overrides {@link #loaded}. */
    private final Map<String, String[]> listed = new ConcurrentHashMap<>();
    private final AtomicBoolean saveScheduled = new AtomicBoolean();

    /**
     * @param stamps where to save, or {@code null} to never save
     * @param is the saved cache, or {@code null} if there is none
     */
    ResourceIndexCache(Stamps stamps, String cacheName, InputStream is) {
        this.stamps = stamps;
        this.cacheName = cacheName;
        this.loaded = read(is);
    }

    private static Map<String, String[]> read(InputStream is) {
        if (is == null) {
            return Collections.emptyMap();
        }
        Map<String, String[]> map = new HashMap<>();
        try {
            DataInputStream dis = new DataInputStream(is);
            for (;;) {
                String path = Stamps.readRelativePath(dis);
                if (path.isEmpty()) {
                    return map;
                }
                String[] keys = new String[dis.readInt()];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = dis.readUTF();
                }
                map.put(path, keys);
            }
        } catch (IOException ex) {
            LOG.log(Level.INFO, "Cannot read resource index cache", ex);
            return Collections.emptyMap();
        }
    }

    String[] findImpl(File jar) {
        String path = jar.getPath();
        String[] keys = listed.get(path);
        return keys != null ? keys : loaded.get(path);
    }

    void storeImpl(File jar, Collection<String> keys) {
        if (!Clusters.contains(jar.getPath())) {
            return;
        }
        listed.put(jar.getPath(), keys.toArray(new String[0]));
        if (stamps != null && saveScheduled.compareAndSet(false, true)) {
            stamps.scheduleSave(this, cacheName, false);
        }
    }

    @Override
    public void flushCaches(DataOutputStream os) throws IOException {
        Map<String, String[]> all = new LinkedHashMap<>(loaded);
        all.putAll(listed);
        for (Map.Entry<String, String[]> en : all.entrySet()) {
            Stamps.writeRelativePath(en.getKey(), os);
            os.writeInt(en.getValue().length);
            for (String key : en.getValue()) {
                os.writeUTF(key);
            }
        }
        Stamps.writeRelativePath("", os);
    }

    @Override
    public void cacheReady() {
        saveScheduled.set(false);
    }
}
