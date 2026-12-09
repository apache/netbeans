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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.netbeans.junit.NbTestCase;
import org.openide.util.test.TestFileUtils;

/** The startup cache of the jar directories. */
public class ResourceIndexCacheTest extends NbTestCase {

    private static final Logger JCL_LOG = Logger.getLogger(JarClassLoader.class.getName());

    private File a;
    private File b;

    public ResourceIndexCacheTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        a = new File(getWorkDir(), "a.jar");
        TestFileUtils.writeZipFile(a, "pkgA/r.txt:A", "pkgA/sub/s.txt:A", "top.txt:A");
        b = new File(getWorkDir(), "b.jar");
        TestFileUtils.writeZipFile(b, "pkgB/r.txt:B");
    }

    @Override
    protected void tearDown() throws Exception {
        ResourceIndexCache.setInstance(null);
    }

    public void testStoresDirectoriesOfIndexedJars() throws Exception {
        ResourceIndexCache cache = new ResourceIndexCache(null, null, null);
        ResourceIndexCache.setInstance(cache);
        JarClassLoader jcl = new JarClassLoader(Arrays.asList(a, b), new ProxyClassLoader[0]);
        assertNotNull(jcl.findResource("pkgB/r.txt"));

        assertEquals(set("pkgA", "pkgA/sub", ""), set(cache.findImpl(a)));
        assertEquals("directory entry pkgB/ is keyed under its parent", set("pkgB", ""), set(cache.findImpl(b)));
    }

    public void testSurvivesFlushAndReload() throws Exception {
        ResourceIndexCache reloaded = reload(prepare());

        assertEquals(set("pkgA", "pkgA/sub", ""), set(reloaded.findImpl(a)));
        assertEquals("directory entry pkgB/ is keyed under its parent", set("pkgB", ""), set(reloaded.findImpl(b)));
    }

    public void testIgnoresChangedJar() throws Exception {
        ResourceIndexCache reloaded = reload(prepare());
        long stamp = a.lastModified();
        TestFileUtils.writeZipFile(a, "other/r.txt:A2");
        a.setLastModified(stamp + 10_000);

        assertNull(reloaded.findImpl(a));
        assertNotNull(reloaded.findImpl(b));
    }

    public void testIgnoresCorruptCache() throws Exception {
        ResourceIndexCache broken = new ResourceIndexCache(null, null,
                new ByteArrayInputStream(new byte[] {0, 3, 'a', 'b'}));
        assertNull(broken.findImpl(a));
    }

    public void testCachedIndexOpensOnlyTheNeededJar() throws Exception {
        ResourceIndexCache.setInstance(reload(prepare()));
        assertEquals("only b.jar is opened", 1, opensForLookup("pkgB/r.txt"));
        assertEquals("missing name in a known package opens only its jar", 1, opensForLookup("pkgB/Bundle_qq.properties"));

        ResourceIndexCache.setInstance(new ResourceIndexCache(null, null, null));
        assertEquals("without the cache every jar is listed", 2, opensForLookup("pkgB/r.txt"));
    }

    /** Indexes a and b with a fresh cache and returns the flushed bytes. */
    private byte[] prepare() throws Exception {
        ResourceIndexCache cache = new ResourceIndexCache(null, null, null);
        ResourceIndexCache.setInstance(cache);
        JarClassLoader jcl = new JarClassLoader(Arrays.asList(a, b), new ProxyClassLoader[0]);
        assertNotNull(jcl.findResource("pkgA/r.txt"));
        jcl.releaseJars();
        ResourceIndexCache.setInstance(null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DataOutputStream os = new DataOutputStream(out)) {
            cache.flushCaches(os);
        }
        return out.toByteArray();
    }

    private static ResourceIndexCache reload(byte[] bytes) {
        return new ResourceIndexCache(null, null, new ByteArrayInputStream(bytes));
    }

    /** @return how many jars a new loader opens for its first lookup of {@code name} */
    private int opensForLookup(String name) throws Exception {
        JarClassLoader jcl = new JarClassLoader(Arrays.asList(a, b), new ProxyClassLoader[0]);
        jcl.releaseJars();
        int[] opens = {0};
        Handler h = new Handler() {
            @Override
            public void publish(LogRecord r) {
                if (r.getMessage() != null && r.getMessage().startsWith("Opening module JAR")) {
                    opens[0]++;
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        Level old = JCL_LOG.getLevel();
        JCL_LOG.setLevel(Level.FINE);
        JCL_LOG.addHandler(h);
        try {
            jcl.findResource(name);
        } finally {
            JCL_LOG.removeHandler(h);
            JCL_LOG.setLevel(old);
            jcl.releaseJars();
        }
        return opens[0];
    }

    private static Set<String> set(String... values) {
        return values == null ? null : new HashSet<>(Arrays.asList(values));
    }
}
