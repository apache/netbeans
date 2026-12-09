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
 * An entry is used only while the jar keeps the length and modification
 * time it had when it was listed.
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

    /** @return the cached directories of {@code jar}, or {@code null} if not cached or out of date */
    static String[] find(File jar) {
        ResourceIndexCache c = instance;
        return c == null ? null : c.findImpl(jar);
    }

    /** Records the directories of {@code jar}, to be saved with the next cache flush. */
    static void store(File jar, Collection<String> keys) {
        ResourceIndexCache c = instance;
        if (c != null) {
            c.storeImpl(jar, keys);
        }
    }

    private static final class Entry {
        final long length;
        final long lastModified;
        final String[] keys;

        Entry(long length, long lastModified, String[] keys) {
            this.length = length;
            this.lastModified = lastModified;
            this.keys = keys;
        }

        boolean matches(File jar) {
            return length == jar.length() && lastModified == jar.lastModified();
        }
    }

    private final Stamps stamps;
    private final String cacheName;
    /** Read from disk; never modified. */
    private final Map<String, Entry> loaded;
    /** Listed in this session; overrides {@link #loaded}. */
    private final Map<String, Entry> listed = new ConcurrentHashMap<>();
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

    private static Map<String, Entry> read(InputStream is) {
        if (is == null) {
            return Collections.emptyMap();
        }
        Map<String, Entry> map = new HashMap<>();
        try {
            DataInputStream dis = new DataInputStream(is);
            for (;;) {
                String path = Stamps.readRelativePath(dis);
                if (path.isEmpty()) {
                    return map;
                }
                long length = dis.readLong();
                long lastModified = dis.readLong();
                String[] keys = new String[dis.readInt()];
                for (int i = 0; i < keys.length; i++) {
                    keys[i] = dis.readUTF();
                }
                map.put(path, new Entry(length, lastModified, keys));
            }
        } catch (IOException ex) {
            LOG.log(Level.INFO, "Cannot read resource index cache", ex);
            return Collections.emptyMap();
        }
    }

    String[] findImpl(File jar) {
        String path = jar.getPath();
        Entry e = listed.get(path);
        if (e == null) {
            e = loaded.get(path);
        }
        return e != null && e.matches(jar) ? e.keys : null;
    }

    void storeImpl(File jar, Collection<String> keys) {
        listed.put(jar.getPath(), new Entry(jar.length(), jar.lastModified(), keys.toArray(new String[0])));
        if (stamps != null && saveScheduled.compareAndSet(false, true)) {
            stamps.scheduleSave(this, cacheName, false);
        }
    }

    @Override
    public void flushCaches(DataOutputStream os) throws IOException {
        Map<String, Entry> all = new LinkedHashMap<>(loaded);
        all.putAll(listed);
        for (Map.Entry<String, Entry> en : all.entrySet()) {
            Entry e = en.getValue();
            if (!e.matches(new File(en.getKey()))) {
                continue;
            }
            Stamps.writeRelativePath(en.getKey(), os);
            os.writeLong(e.length);
            os.writeLong(e.lastModified);
            os.writeInt(e.keys.length);
            for (String key : e.keys) {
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
