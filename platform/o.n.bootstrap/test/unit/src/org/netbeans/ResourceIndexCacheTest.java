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
    private String originalUser;

    public ResourceIndexCacheTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        File user = new File(getWorkDir(), "user");
        originalUser = System.setProperty("netbeans.user", user.getPath());
        File modules = new File(user, "modules");
        modules.mkdirs();
        a = new File(modules, "a.jar");
        TestFileUtils.writeZipFile(a, "pkgA/r.txt:A", "pkgA/sub/s.txt:A", "top.txt:A");
        b = new File(modules, "b.jar");
        TestFileUtils.writeZipFile(b, "pkgB/r.txt:B");
    }

    @Override
    protected void tearDown() throws Exception {
        ResourceIndexCache.setInstance(null);
        if (originalUser == null) {
            System.clearProperty("netbeans.user");
        } else {
            System.setProperty("netbeans.user", originalUser);
        }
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

    public void testIgnoresCorruptCache() throws Exception {
        ResourceIndexCache broken = new ResourceIndexCache(null, null,
                new ByteArrayInputStream(new byte[] {0, 3, 'a', 'b'}));
        assertNull(broken.findImpl(a));
    }

    /**
     * Stamps does not notice a change of a jar outside the clusters, such as
     * one from the netbeans.patches.* properties.
     */
    public void testChangedJarOutsideClustersIsListedAgain() throws Exception {
        // a sibling whose name starts like the user directory is outside, too
        File outside = new File(getWorkDir(), "user-patches");
        outside.mkdirs();
        File patch = new File(outside, "patch.jar");
        TestFileUtils.writeZipFile(patch, "other/r.txt:P1");

        ResourceIndexCache cache = new ResourceIndexCache(null, null, null);
        ResourceIndexCache.setInstance(cache);
        JarClassLoader before = new JarClassLoader(Arrays.asList(patch, b), new ProxyClassLoader[0]);
        assertNotNull(before.findResource("pkgB/r.txt"));
        before.releaseJars();
        ResourceIndexCache reloaded = reload(flush(cache));

        TestFileUtils.writeZipFile(patch, "pkgB/r.txt:P2");
        ResourceIndexCache.setInstance(reloaded);
        JarClassLoader after = new JarClassLoader(Arrays.asList(patch, b), new ProxyClassLoader[0]);
        String found = after.findResource("pkgB/r.txt").toString();
        after.releaseJars();
        assertTrue("the changed patch wins: " + found, found.contains("patch.jar"));
        assertNull("not cached", reloaded.findImpl(patch));
        assertNotNull("a jar in a cluster is cached", reloaded.findImpl(b));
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
        return flush(cache);
    }

    private static byte[] flush(ResourceIndexCache cache) throws Exception {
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
