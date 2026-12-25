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
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.instrument.IllegalClassFormatException;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.JarURLConnection;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.security.CodeSource;
import java.security.PermissionCollection;
import java.security.Policy;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.jar.Attributes;
import java.util.jar.Attributes.Name;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import org.openide.util.BaseUtilities;
import org.openide.util.Exceptions;

/**
 * A ProxyClassLoader capable of loading classes from a set of jar files
 * and local directories.
 *
 * @author  Petr Nejedly
 */
public class JarClassLoader extends ProxyClassLoader {
    //
    // When making changes to this file, check if
    // platform/netbinox/src/org/netbeans/modules/netbinox/JarBundleFile.java
    // should also be adjusted. At least the multi-release handling is similar.
    //

    private static Stamps cache;
    private static final String META_INF = "META-INF/";
    private static final Name MULTI_RELEASE = new Name("Multi-Release");
    private static final int BASE_VERSION = 8;
    private static final int RUNTIME_VERSION = Runtime.version().feature();

    @SuppressWarnings("PackageVisibleField") // used by NetigsoFramework
    static Archive archive = new Archive();

    static void initializeCache() {
        cache = Stamps.getModulesJARs();
        archive = new Archive(cache);
        PackageAttrsCache.initialize();
        ResourceIndexCache.initialize(cache);
    }

    /**
     * Creates a new archive or updates existing archive with the necessary
     * resources gathered so far. It also stops gatheing and serving
     * additional request, if it was still doing so.
     */
    public static void saveArchive() {
        if (cache != null) {
            try {
                archive.save(cache);
            } catch (IOException ioe) {
                LOGGER.log(Level.WARNING, "saving archive", ioe);
            }
        } else {
            archive.stopGathering();
            archive.stopServing();
        }
    }

    /** Check whether the archive has already been populated during
     * previous executions.
     *
     * @return true, if the archive is ready and non-empty
     * @since 2.61
     */
    public static boolean isArchivePopulated() {
        return archive != null && archive.isPopulated();
    }

    static {
        ProxyURLStreamHandlerFactory.register();
    }

    private static final Logger LOGGER = Logger.getLogger(JarClassLoader.class.getName());

    private final Source[] sources;
    private final Module module;
    /** Set on first use by {@link #resourceIndex()}; immutable once set. */
    private volatile ResourceIndex resourceIndex;
    private final Object resourceIndexLock = new Object();
    /** Guarded by {@link #resourceIndexLock}. */
    private boolean buildingResourceIndex;

    /**
     * Creates new JarClassLoader.
     * Gives transitive flag as true.
     *
     * @param files
     * @param parents
     */
    public JarClassLoader(List<File> files, ClassLoader[] parents) {
        this(files, parents, true, null);
    }

    public JarClassLoader(List<File> files, ClassLoader[] parents, boolean transitive) {
        this(files, parents, transitive, null);
    }

    /**
     * Creates new JarClassLoader.
     *
     * @param files
     * @param parents
     * @param transitive
     * @param mod
     * @since org.netbeans.core/1 > 1.6
     * @see ProxyClassLoader#ProxyClassLoader(ClassLoader[],boolean)
     */
    public JarClassLoader(List<File> files, ClassLoader[] parents, boolean transitive, Module mod) {
        super(parents, transitive);
        this.module = mod;
        List<Source> l = new ArrayList<>(files.size());
        try {
            for (File file : files) {
                l.add(Source.create(file, this));
            }
        } catch (IOException exc) {
            throw new IllegalArgumentException(exc.getMessage());
        }
        sources = l.toArray(Source[]::new);
        // overlaps with old packages doesn't matter,PCL uses sets.
        addCoveredPackages(getCoveredPackages(module, sources));
    }

    /**
     * Returns the resource index, building it on first use.
     * Building it lists every source, which can open jars that the
     * archive cache would otherwise keep closed. So the build waits until a
     * lookup needs it, and a loader with a single source gets no index:
     * there is nothing to narrow.
     */
    private ResourceIndex resourceIndex() {
        ResourceIndex idx = resourceIndex;
        if (idx != null) {
            return idx;
        }
        synchronized (resourceIndexLock) {
            idx = resourceIndex;
            if (idx != null) {
                return idx;
            }
            if (buildingResourceIndex) {
                // re-entered from the build on this thread: consult every source
                return ResourceIndex.NONE;
            }
            buildingResourceIndex = true;
            try {
                idx = sources.length > 1 ? ResourceIndex.build(sources) : ResourceIndex.NONE;
            } finally {
                buildingResourceIndex = false;
            }
            resourceIndex = idx;
            return idx;
        }
    }

    /** Allows to specify the right permissions, OneModuleClassLoader does it differently.
     */
    protected PermissionCollection getPermissions( CodeSource cs ) {
        return Policy.getPolicy().getPermissions(cs);
    }


    protected Package definePackage(String name, Manifest man, URL url)
    throws IllegalArgumentException {
        if (man == null) {
            return definePackage(name, null, null, null, null, null, null, null);
        }

        String path = name.replace('.', '/').concat("/"); // NOI18N
        String[] arr = PackageAttrsCache.findPackageAttrs(url, man, path);
        URL sealBase = "true".equalsIgnoreCase(arr[6]) ? url : null; // NOI18N
        return definePackage(name, arr[0], arr[1], arr[2],
            arr[3], arr[4], arr[5], sealBase);
    }

    /**
     * Bytecode patching helper
     */
    private PatchByteCode patchingBytecode;

    @Override
    protected Class<?> doLoadClass(String pkgName, String name) {
        String path = name.replace('.', '/').concat(".class"); // NOI18N

        // look up the Sources and return a class based on their content
        int[] candidates = resourceIndex().candidates(path);
        if (candidates != null) {
            for (int pos : candidates) {
                Class<?> c = defineClassFrom(sources[pos], pkgName, name, path);
                if (c != null) {
                    return c;
                }
            }
            // every other source listed its content without this class
            return null;
        }
        for (Source src : sources) {
            Class<?> c = defineClassFrom(src, pkgName, name, path);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /**
     * Defines a class from the content of one source.
     *
     * @return the class, or {@code null} if {@code src} has no data for {@code path}
     */
    private Class<?> defineClassFrom(Source src, String pkgName, String name, String path) {
        byte[] data = src.getClassData(path);
        if (data == null) {
            return null;
        }
        synchronized (sources) {
            if (patchingBytecode == null) {
                Enumeration<URL> res = findResources("META-INF/.bytecodePatched"); // NOI18N
                if (res.hasMoreElements()) {
                    LOGGER.log(Level.FINE, "Patching bytecode in {0}", this);
                }
                patchingBytecode = PatchByteCode.fromStream(res, this);
            }
        }
        try {
            data = patchingBytecode.apply(name, data);
        } catch (IOException | RuntimeException x) {
            LOGGER.log(Level.INFO, "Could not bytecode-patch " + name, x);
        }

        // Note that we assume that if we are defining a class in this package,
        // we should also define the package! Thus recurse==false.
        // However special packages might be defined in a parent and then we want
        // to have the same Package object, proper sealing check, etc.; so be safe,
        // overhead is probably small (check in parents, nope, check super which
        // delegates to system loaders).
        Package pkg = getPackageFast(pkgName, true);
        if (pkg != null) {
            // XXX full sealing check, URLClassLoader does something more
            if (pkg.isSealed() && !pkg.isSealed(src.getURL())) throw new SecurityException("sealing violation"); // NOI18N
        } else {
            class DelayedManifest extends Manifest {
                private Manifest delegate;

                private Manifest delegate() {
                    if (delegate == null) {
                        Manifest m;
                        m = module == null || src != sources[0] ? src.getManifest() : module.getManifest();
                        if (m == null) {
                            m = new Manifest();
                        }
                        delegate = m;
                        return m;
                    }
                    return delegate;
                }

                @Override
                public Attributes getMainAttributes() {
                    return delegate().getMainAttributes();
                }

                @Override
                public Attributes getAttributes(String name) {
                    return delegate().getAttributes(name);
                }

                @Override
                public Map<String, Attributes> getEntries() {
                    return delegate().getEntries();
                }
            }
            Manifest man = new DelayedManifest();

            try {
                definePackage(pkgName, man, src.getURL());
            } catch (IllegalArgumentException x) {
                // #156478: possibly a race condition defining packages in parallel parents? Ignore.
                LOGGER.log(Level.FINE, null, x);
            }
        }
        try {
            data = NbInstrumentation.patchByteCode(this, name, src.getProtectionDomain(), data);
        } catch (IllegalClassFormatException ex) {
            LOGGER.log(Level.WARNING, "Problems patching" + name, ex);
        }
        return defineClass (name, data, 0, data.length, src.getProtectionDomain());
    }
    // look up the jars and return a resource based on a content of jars
    @Override
    public URL findResource(String name) {
        int[] candidates = resourceIndex().candidates(name);
        int count = candidates != null ? candidates.length : sources.length;
        for (int i = 0; i < count; i++) {
            URL item = sources[candidates != null ? candidates[i] : i].getResource(name);
            if (item != null) {
                return item;
            }
        }
        return null;
    }

    @Override
    public Enumeration<URL> findResources(String name) {
        // look up the jars and return a resource based on a content of jars
        int[] candidates = resourceIndex().candidates(name);
        int count = candidates != null ? candidates.length : sources.length;
        List<URL> v = new ArrayList<>(Math.min(count, 3));
        for (int i = 0; i < count; i++) {
            URL item = sources[candidates != null ? candidates[i] : i].getResource(name);
            if (item != null) {
                v.add(item);
            }
        }
        return Collections.enumeration(v);
    }

    public @Override void destroy() {
        super.destroy ();
        for (Source src : sources) {
            try {
                src.destroy();
            } catch (IOException ioe) {
                LOGGER.log(Level.WARNING, "could not destroy " + src, ioe);
            }
        }
        // release the index memory; later lookups consult every source
        resourceIndex = ResourceIndex.NONE;
    }

    /** package-private method useful only for testing.
     * Used from JarClassLoaderTest to force close before reopening. */
    void releaseJars() throws IOException {
        for (Source src : sources) {
            if (src instanceof JarSource jarSource) {
                jarSource.doCloseJar();
            }
        }
    }

    /**
     * Maps a package directory to the positions, in a loader's sources, of
     * the sources that have entries in it. Immutable, so lookups need no
     * lock.
     * <p>
     * The index is keyed by directory rather than by full name: it is about
     * 20 times smaller, and a lookup of a missing name in a known package,
     * such as a localized bundle, still reaches only the sources that have
     * that package instead of all of them.
     */
    private static final class ResourceIndex {
        /** An index that knows no directory: every source is consulted. */
        static final ResourceIndex NONE = new ResourceIndex(Collections.emptyMap(), new int[0]);

        /** Ascending positions of the sources that have entries in each directory. */
        private final Map<String, int[]> listed;
        /** Ascending positions of the sources that gave no list. */
        private final int[] unlisted;

        private ResourceIndex(Map<String, int[]> listed, int[] unlisted) {
            this.listed = listed;
            this.unlisted = unlisted;
        }

        static ResourceIndex build(Source[] sources) {
            Map<String, int[]> listed = new HashMap<>();
            int[] unlisted = new int[sources.length];
            int unlistedCount = 0;
            for (int pos = 0; pos < sources.length; pos++) {
                Collection<String> keys = keysOf(sources[pos]);
                if (keys == null) {
                    unlisted[unlistedCount++] = pos;
                    continue;
                }
                // most directories are in one source only: share one array for them
                int[] onlyThis = {pos};
                for (String key : keys) {
                    int[] prev = listed.get(key);
                    if (prev == null) {
                        listed.put(key, onlyThis);
                    } else if (prev[prev.length - 1] != pos) {
                        int[] next = Arrays.copyOf(prev, prev.length + 1);
                        next[prev.length] = pos;
                        listed.put(key, next);
                    }
                }
            }
            if (listed.isEmpty()) {
                return NONE;
            }
            return new ResourceIndex(listed, Arrays.copyOf(unlisted, unlistedCount));
        }

        /**
         * @return the directories a source has entries in, from the startup
         *   cache when it has them, or {@code null} if the source gives no list
         */
        private static Collection<String> keysOf(Source src) {
            File jar = src.indexFile();
            if (jar != null) {
                String[] cached = ResourceIndexCache.find(jar);
                if (cached != null) {
                    return Arrays.asList(cached);
                }
            }
            Collection<String> names = src.listResources();
            if (names == null) {
                return null;
            }
            Set<String> keys = new HashSet<>();
            for (String name : names) {
                keys.add(keyOf(name));
            }
            if (jar != null) {
                ResourceIndexCache.store(jar, keys);
            }
            return keys;
        }

        /**
         * Returns the index key of a name: its directory, without the
         * trailing slash, or {@code ""} for the default package.
         * A directory entry {@code a/b/} gets the key of {@code a/b}, because
         * {@code JarFile.getEntry("a/b")} also finds {@code a/b/}.
         */
        static String keyOf(String name) {
            int end = name.endsWith("/") ? name.length() - 1 : name.length();
            int slash = end == 0 ? -1 : name.lastIndexOf('/', end - 1);
            return slash <= 0 ? "" : name.substring(0, slash);
        }

        /**
         * Finds the sources to consult for a name.
         * For a name in a listed directory these are the sources that have
         * entries in that directory plus those that gave no list, in source
         * order, so the first source that has the name still wins.
         *
         * @return ascending source positions, or {@code null} if no source
         *   lists the directory and every source must be consulted
         */
        int[] candidates(String name) {
            if (listed.isEmpty()) {
                return null;
            }
            int[] has = listed.get(keyOf(name));
            if (has == null || unlisted.length == 0) {
                return has;
            }
            int[] merged = new int[has.length + unlisted.length];
            int i = 0, j = 0, k = 0;
            while (i < has.length && j < unlisted.length) {
                merged[k++] = has[i] < unlisted[j] ? has[i++] : unlisted[j++];
            }
            while (i < has.length) {
                merged[k++] = has[i++];
            }
            while (j < unlisted.length) {
                merged[k++] = unlisted[j++];
            }
            return merged;
        }
    }

    private abstract static class Source {
        private URL url;
        private ProtectionDomain pd;
        protected JarClassLoader jcl;
        private static Map<String,Source> sources = new HashMap<>();
        private Boolean multiRelease;

        public Source(URL url) {
            this.url = url;
        }

        public final URL getURL() {
            return url;
        }

        public abstract String getPath();

        public final ProtectionDomain getProtectionDomain() {
            if (pd == null) {
                CodeSource cs = new CodeSource(url, (Certificate[])null);
                pd = new ProtectionDomain(cs, jcl.getPermissions(cs));
            }
            return pd;
        }

        public final URL getResource(String name) {
            try {
                return doGetResource(name);
            } catch (IOException | RuntimeException e) {
                // can't get the resource. E.g. already closed JarFile
                LOGGER.log(Level.FINE, null, e);
            }
            return null;
        }

        protected abstract URL doGetResource(String name) throws IOException;

        public final byte[] getClassData(String path) {
            try {
                return readClass(path);
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "looking up " + path, e);
            }
            return null;
        }

        protected abstract byte[] readClass(String path) throws IOException;

        public Manifest getManifest() {
            return null;
        }

        protected abstract void listCoveredPackages(Set<String> known, StringBuilder save);

        /**
         * Lists the names of all entries (class files and directories
         * included) this source can serve, for the class loader's resource
         * index.
         * The list must be complete: a source that lists its resources is
         * not consulted for names missing from the list, as long as some
         * other source lists them.
         *
         * @return the resource names, or {@code null} if this source cannot
         *   give a complete and stable list; such a source is consulted for
         *   every lookup
         */
        protected Collection<String> listResources() {
            return null;
        }

        /**
         * @return the file whose directories the startup cache may keep, or
         *   {@code null} if this source is not cached
         */
        protected File indexFile() {
            return null;
        }

        protected void destroy() throws IOException {
            // relatively slow (millis instead of micros),
            // but rare enough to not matter
            sources.values().remove(this);
        }

        static Source create(File f, JarClassLoader jcl) throws IOException {
            boolean directory;
            if (f.getName().endsWith("jar")) {
                directory = false;
            } else {
                directory = f.isDirectory();
            }
            Source src = directory ? new DirSource(f) : new JarSource(f);
            src.jcl = jcl;
            // should better use the same string as other indexes
            // this way, there are currently 3 similar long Strings per
            // JarClassLoader instance - its URL, its identifier
            // in Archive.sources map and this one
            sources.put(src.getPath(), src);
            return src;
        }

        @Override
        public String toString() {
            return url.toString();
        }

        protected boolean isMultiRelease() {
            Manifest man = getManifest();
            if(man == null) {
                return false;
            }
            if(multiRelease != null) {
                return multiRelease;
            }
            if (man.getMainAttributes().containsKey(MULTI_RELEASE)) {
                String multiReleaseString = (String) man.getMainAttributes().get(MULTI_RELEASE);
                multiRelease = Boolean.valueOf(multiReleaseString);
            } else {
                multiRelease = false;
            }
            return multiRelease;
        }

    }

    static void dumpFiles(File f, int retry) {
        for (File checkFile = f;; checkFile = checkFile.getParentFile()) {
            if (checkFile == null) {
                LOGGER.log(Level.INFO, "file {0} is null. # of retries {1}", new Object[]{f, retry}); // NOI18N
                break;
            }
            if (checkFile.exists()) {
                LOGGER.log(Level.INFO, "file {0} exists. # of retries {1}", new Object[]{f, retry}); // NOI18N
                if (checkFile.isDirectory()) {
                    LOGGER.log(Level.INFO, "{0} is directory and contains: {1}", new Object[]{f, Arrays.toString(f.list())}); // NOI18N
                } else {
                    LOGGER.log(Level.INFO, "{0} isDirectory: {1}, isFile: {2} size: {3}", new Object[]{f, f.isDirectory(), f.isFile(), f.length()}); // NOI18N
                }
                break;
            }
            LOGGER.log(Level.INFO, "{0} does not exist, # of retries {1}", new Object[]{f, retry}); // NOI18N
        }
    }

    private static class JarSource extends Source implements ArchiveResources {
        private String resPrefix;
        private File file;

        private Future<JarFile> fjar;
        private boolean dead;
        private int requests;
        private int used;
        private volatile int[] versions;
        private volatile Reference<Manifest> manifest;
        /** #141110: expensive to repeatedly look for them */
        private final Set<String> nonexistentResources = Collections.synchronizedSet(new HashSet<>());
        private final Set<File> warnedFiles = Collections.synchronizedSet(new HashSet<>()); // #183696

        JarSource(File file) throws IOException {
            this(file, toURI(file));
        }
        private JarSource(File file, String resPrefix) throws IOException {
            super(URI.create(resPrefix).toURL()); // NOI18N
            this.resPrefix = resPrefix; // NOI18N;
            this.file = file;
        }

        @Override
        public String getPath() {
            return file.getPath();
        }

        private static String toURI(final File file) {
            class VFile extends File {
                public VFile() {
                    super(file.getPath());
                }

                @Override
                public boolean isDirectory() {
                    return false;
                }

                @Override
                public File getAbsoluteFile() {
                    return this;
                }
            }
            return "jar:" + BaseUtilities.toURI(new VFile()) + "!/"; // NOI18N
        }

        @Override
        @SuppressWarnings("NestedAssignment")
        public Manifest getManifest() {
            {
                Manifest man;
                if (manifest != null && (man = manifest.get()) != null) {
                    return man;
                }
            }
            try {
                byte[] arr = archive.getData(this, "META-INF/MANIFEST.MF");
                if (arr == null) {
                    return null;
                }
                final Manifest man = new Manifest(new ByteArrayInputStream(arr));
                manifest = new SoftReference<>(man);
                return man;
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING, "Cannot read manifest for " + getPath(), ex);
                return null;
            }
        }

        JarFile getJarFile(final String forWhat) throws IOException {
            FutureTask<JarFile> init = null;
            synchronized(sources) {
                requests++;
                used++;
                if (fjar == null) {
                    fjar = sources.get(this);
                    if (fjar == null) {
                        init = new FutureTask<>(() -> {
                            int retry = 0;
                            for (;;) {
                                try {
                                    long now = System.currentTimeMillis();
                                    JarFile ret;
                                    try {
                                        ret = new JarFile(file, false);
                                    } catch (FileNotFoundException | NoSuchFileException ex) {
                                        throw (ZipException)new ZipException(ex.getMessage()).initCause(ex);
                                    }
                                    long took = System.currentTimeMillis() - now;
                                    opened(JarClassLoader.JarSource.this, forWhat);
                                    if (took > 500) {
                                        LOGGER.log(Level.WARNING, "Opening {0} took {1} ms", new Object[]{file, took}); // NOI18N
                                    }
                                    return ret;
                                } catch (ZipException zip) {
                                    if (file.exists() && retry++ < 3) {
                                        LOGGER.log(Level.WARNING, "Error opening " + file + " (exists=" + file.exists() + ") retry: " + retry, zip); // NOI18N
                                        opened(JarClassLoader.JarSource.this, "ziperror");
                                        continue;
                                    }
                                    dumpFiles(file, retry);
                                    throw zip;
                                }
                            }
                        });
                        fjar = init;
                        sources.put(this, init);
                    }
                }
            }
            if (init != null) init.run();
            return callGet();
        }

        private void releaseJarFile() {
            synchronized(sources) {
                assert used > 0;
                used--;
            }
        }


        @Override
        protected URL doGetResource(String name) throws IOException  {
            byte[] buf = archive.getData(this, name);
            if (buf == null) return null;
            if (LOGGER.isLoggable(Level.FINER)) {
                LOGGER.log(Level.FINER, "Loading {0} from {1}", new Object[] {name, file.getPath()});
            }
            try {
                return new URL(null, resPrefix + new URI(null, name, null).getRawPath(), new JarURLStreamHandler(jcl));
            } catch (URISyntaxException x) {
                throw new IOException(name + " in " + resPrefix + ": " + x.toString(), x);
            }
        }

        @Override
        protected byte[] readClass(String path) throws IOException {
            try {
                if ((! path.startsWith(META_INF)) && isMultiRelease() && RUNTIME_VERSION > BASE_VERSION) {
                    int[] vers = getVersions();
                    for (int version: vers) {
                        byte[] data = archive.getData(this, "META-INF/versions/" + version + "/" + path);
                        if (data != null) {
                            return data;
                        }
                    }
                }
                return archive.getData(this, path);
            } catch (ZipException ex) {
                dumpFiles(file, -1);
                throw ex;
            }
        }

        /**
         * @return versions for which a {@code META-INF/versions/NUMBER} entry exists.
         * The order is from largest version to lowest. Only versions supported by
         * the runtime VM are reported.
         */
        private int[] getVersions() {
            if (versions != null) {
                return versions;
            }
            try {
                Set<Integer> vers = new TreeSet<>(Collections.reverseOrder());
                for(int i = BASE_VERSION; i <= RUNTIME_VERSION; i++) {
                    String directory = "META-INF/versions/" + i;
                    byte[] data = archive.getData(this, directory);
                    if (data != null && data.length == 0) {
                        vers.add(i);
                    }
                }
                int[] ret = new int[vers.size()];
                int i = 0;
                for (Integer ver : vers) {
                    ret[i] = ver;
                    i++;
                }
                versions = ret;
                return ret;
            } catch (IOException ioe) {
                if (warnedFiles.add(file)) {
                    LOGGER.log(Level.WARNING, "problems with " + file, ioe);
                    dumpFiles(file, -1);
                }
            }
            return new int[0];
        }

        @Override
        protected Collection<String> listResources() {
            try {
                JarFile jf = getJarFile("index"); // NOI18N
                try {
                    List<String> names = new ArrayList<>(jf.size());
                    Enumeration<JarEntry> en = jf.entries();
                    while (en.hasMoreElements()) {
                        JarEntry je = en.nextElement();
                        String name = je.getName();
                        names.add(name);
                        String base = je.isDirectory() ? null : unversionedName(name);
                        if (base != null) {
                            // readClass serves META-INF/versions/N/x under the name x
                            names.add(base);
                        }
                    }
                    return names;
                } finally {
                    releaseJarFile();
                }
            } catch (IOException ex) {
                // unreadable now: leave it out of the index, so it is still consulted
                LOGGER.log(Level.FINE, "Cannot index " + file, ex);
                return null;
            }
        }

        @Override
        protected File indexFile() {
            return file;
        }

        /**
         * @return {@code x} for an entry {@code META-INF/versions/N/x},
         *   otherwise {@code null}
         */
        static String unversionedName(String entry) {
            final String prefix = "META-INF/versions/"; // NOI18N
            if (!entry.startsWith(prefix)) {
                return null;
            }
            int slash = entry.indexOf('/', prefix.length());
            if (slash == prefix.length() || slash == -1 || slash == entry.length() - 1) {
                return null;
            }
            for (int i = prefix.length(); i < slash; i++) {
                if (!Character.isDigit(entry.charAt(i))) {
                    return null;
                }
            }
            return entry.substring(slash + 1);
        }

        @Override
        public byte[] resource(String path) throws IOException {
            if (nonexistentResources.contains(path)) {
                return null;
            }
            JarFile jf;
            try {
                jf = getJarFile(path);
            } catch (ZipException ex) {
                if (warnedFiles.add(file)) {
                    LOGGER.log(Level.INFO, "Cannot open " + file, ex);
                    dumpFiles(file, -1);
                }
                return null;
            }
            try {
                ZipEntry ze = jf.getEntry(path);
                if (ze == null) {
                    nonexistentResources.add(path);
                    return null;
                }

                if (LOGGER.isLoggable(Level.FINER)) {
                    LOGGER.log(Level.FINER, "Loading {0} from {1}", new Object[] {path, file.getPath()});
                }

                int len = (int)ze.getSize();
                byte[] data = new byte[len];
                InputStream is = jf.getInputStream(ze);
                int count = 0;
                while (count < len) {
                    count += is.read(data, count, len-count);
                }
                return data;
            } finally {
                releaseJarFile();
            }
        }


        @Override
        protected void listCoveredPackages(Set<String> known, StringBuilder save) {
            try {
                JarFile src = getJarFile("pkg");

                Enumeration<JarEntry> en = src.entries();
                while (en.hasMoreElements()) {
                    JarEntry je = en.nextElement();
                    if (! je.isDirectory()) {
                        String itm = je.getName();
                        int slash = itm.lastIndexOf('/');
                        if (slash == -1) {
                            // resource in default package
                            String res = "default/" + je.getName();
                            if (known.add(res)) {
                                save.append(res).append(',');
                            }
                            continue;
                        }
                        if (itm.startsWith("META-INF/versions/")) {
                            int endOfVersion = itm.indexOf("/", 18) + 1;
                            if (endOfVersion > 0 && endOfVersion < itm.length() && endOfVersion < slash) {
                                String pkg = itm.substring(endOfVersion, slash).replace('/', '.');
                                if (known.add(pkg)) {
                                    save.append(pkg).append(',');
                                }
                            }
                            continue;
                        } else if (itm.startsWith("META-INF/")) {
                            String res = itm.substring(8); // "/services/pkg.Service"
                            if (known.add(res)) save.append(res).append(',');
                            continue;
                        }
                        String pkg = slash > 0 ? itm.substring(0, slash).replace('/', '.') : "";
                        if (known.add(pkg)) {
                            save.append(pkg).append(',');
                        }
                    }
                }
            } catch (ZipException | FileNotFoundException x) { // Unix
                if (warnedFiles.add(file)) {
                    LOGGER.log(Level.INFO, "Cannot open " + file, x);
                    dumpFiles(file, -1);
                }
            } catch (IOException ioe) { // Windows
                if (warnedFiles.add(file)) {
                    LOGGER.log(Level.WARNING, "problems with " + file, ioe);
                    dumpFiles(file, -1);
                }
            } finally {
                releaseJarFile();
            }
        }


        @Override
        protected void destroy() throws IOException {
            super.destroy();
            if (dead) {
                return;
            }

            File orig = file;

            if (!orig.isFile()) {
                // Can happen when a test module is deleted:
                // the physical JAR has already been deleted
                // when the module was disabled. In this case it
                // is possible that a classloader request for something
                // in the JAR could still come in. Does it matter?
                // See comment in Module.cleanup.
                return;
            }

            String name = orig.getName();
            String prefix, suffix;
            int idx = name.lastIndexOf('.');
            if (idx == -1) {
                prefix = name;
                suffix = null;
            } else {
                prefix = name.substring(0, idx);
                suffix = name.substring(idx);
            }

            while (prefix.length() < 3) {
                prefix += "x"; // NOI18N
            }
            File temp = Files.createTempFile(prefix, suffix).toFile();
            temp.deleteOnExit();

            try (InputStream is = new FileInputStream(orig); OutputStream os = new FileOutputStream(temp)) {
                is.transferTo(os);
            }

            doCloseJar();
            file = temp;
            dead = true;
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.log(Level.FINE, "#21114: replacing {0} with {1}", new Object[] {orig, temp});
            }
        }

        private JarFile callGet() throws IOException {
            boolean interrupted = false;
            JarFile ret;
            for (;;) {
                try {
                    ret = fjar.get();
                    break;
                } catch (InterruptedException ex) {
                    interrupted = true;
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    if (cause instanceof IOException ioe) {
                        // This is important for telling general IOException from ZipException
                        // down the stack.
                        throw ioe;
                    } else {
                        throw new IOException(cause);
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            return ret;
        }

        private void doCloseJar() throws IOException {
            JarFile jar = null;
            synchronized(sources) {
                if (fjar != null) {
                    jar = callGet();
                    if (sources.remove(this) == null) {
                        LOGGER.log(Level.WARNING, "Can''t remove {0}", this);
                    }
                    LOGGER.log(Level.FINE, "Closing JAR {0}", jar.getName());
                    fjar = null;
                    LOGGER.log(Level.FINE, "Remaining open JARs: {0}", sources.size());
                }
            }
            if (jar != null) jar.close();
        }

        /** Delete any temporary JARs we were holding on to.
         * Also close any other JARs in our list.
         */
        @Override
        protected void finalize() throws Throwable {
            super.finalize();

            doCloseJar();

            if (dead) {
                LOGGER.log(Level.FINE, "#21114: closing and deleting temporary JAR {0}", file);
                if (file.isFile() && !file.delete()) {
                    LOGGER.log(Level.FINE, "(but failed to delete {0})", file);
                }
            }
        }

        // JarFile pool tracking
        private static final Map<JarSource, Future<JarFile>> sources = new HashMap<>();
        private static int LIMIT = Integer.getInteger("org.netbeans.JarClassLoader.limit_fd", 300);

        static void opened(JarSource source, String forWhat) {
            synchronized (sources) {
                if (sources.size() > LIMIT) {
                    // close something
                    JarSource toClose = toClose(source);
                    try {
                        toClose.doCloseJar();
                    } catch (IOException ioe) {
                        LOGGER.log(Level.INFO, "closing " + toClose, ioe);
                    }
                }
                if (LOGGER.isLoggable(Level.FINE)) {
                    LOGGER.log(Level.FINE, "Opening module JAR {0} for {1}", new Object[] {source.file, forWhat});
                    LOGGER.log(Level.FINE, "Currently open JARs: {0}", sources.size());
                }
            }
        }

        // called under lock(sources)
        private static JarSource toClose(JarSource notThisOne) {
            assert Thread.holdsLock(sources);

            int min = Integer.MAX_VALUE;
            JarSource candidate = null;
            for (JarSource act : sources.keySet()) {
                // aging: slight exponential decay of all opened sources?
                act.requests = 5*act.requests/6;

                if (act.used > 0) continue;
                if (act.requests < min) {
                    min = act.requests;
                    candidate = act;
                }
            }

            assert candidate != null;
            assert candidate != notThisOne : "Closing just opened JarSource: " + notThisOne;
            return candidate;
        }

        @Override
        public String getIdentifier() {
            String tmp = getURL().toExternalForm();
            if (tmp.startsWith("jar:file:") && tmp.endsWith("!/")) {
                String path = tmp.substring(9, tmp.length() - 2).replace("%20", " ");
                if (BaseUtilities.isWindows()) {
                    if (path.startsWith("/")) { // NOI18N
                        path = path.substring(1);
                    }
                    path = path.replace('/', File.separatorChar);
                }
                return Stamps.findRelativePath(path) + "!/";
            }
            return tmp;
        }
    }

    private static class DirSource extends Source {
        File dir;
        Manifest manifest;

        DirSource(File file) throws MalformedURLException {
            super(BaseUtilities.toURI(file).toURL());
            dir = file;
        }

        @Override
        public Manifest getManifest() {
            Manifest mf = manifest;
            if (mf != null) {
                return mf;
            }
            File maniF = new File(new File(dir, "META-INF"), "MANIFEST.MF");
            mf = new Manifest();
            if (maniF.canRead()) {
                try (InputStream istm = new FileInputStream(maniF)) {
                    mf.read(istm);
                } catch (IOException ex) {
                    Exceptions.printStackTrace(ex);
                }
            }
            manifest = mf;
            return mf;
        }

        @Override
        public String getPath() {
            return dir.getPath();
        }

        @Override
        protected URL doGetResource(String name) throws MalformedURLException {
            File resFile = new File(dir, name);
            return resFile.exists() ? BaseUtilities.toURI(resFile).toURL() : null;
        }

        @Override
        protected byte[] readClass(String path) throws IOException {
            File clsFile = new File(dir, path.replace('/', File.separatorChar));
            if (!clsFile.exists()) return null;

            try (InputStream is = new FileInputStream(clsFile)) {
                return is.readAllBytes();
            }
        }

        @Override
        protected void listCoveredPackages(Set<String> known, StringBuilder save) {
            appendAllChildren(known, save, dir, "");
        }

        private static void appendAllChildren(Set<String> known, StringBuilder save, File dir, String prefix) {
            File[] children = dir.listFiles();
            if (children == null) {
                // missing or unreadable directory: nothing to cover
                LOGGER.log(Level.FINE, "Cannot list {0}", dir);
                return;
            }
            boolean populated = false;
            for (File f : children) {
                if (f.isDirectory()) {
                    appendAllChildren(known, save, f, prefix + f.getName() + '.');
                } else {
                    if (prefix.length() == 0) {
                        // resource in default package
                        String res = "default/" + f.getName();
                        if (known.add(res)) {
                            save.append(res).append(',');
                        }
                        continue;
                    }
                    populated = true;
                    if (prefix.startsWith("META-INF.")) {
                       String res = prefix.substring(8).replace('.', '/').concat(f.getName());
                       if (known.add(res)) save.append(res).append(',');
                    }
                }
            }
            if (populated) {
                String pkg = prefix;
                if (pkg.endsWith(".")) pkg = pkg.substring(0, pkg.length()-1);
                if (known.add(pkg)) save.append(pkg).append(',');
            }
        }
    }

    private static Iterable<String> getCoveredPackages(Module mod, Source[] sources) {
        if (mod != null) {
            Set<String> ret = mod.getCoveredPackages();
            if (ret != null) {
                return ret;
            }
        }

        Set<String> known = new HashSet<>();
        Manifest m = mod == null ? null : mod.getManifest();
        if (m != null) {
            assert mod != null;
            Attributes attr = m.getMainAttributes();
            String pack = attr.getValue("Covered-Packages"); // NOI18N
            if (pack != null) {
                known.addAll(Arrays.asList(pack.split(",", -1)));
                mod.registerCoveredPackages(known);
                return known;
            }
        }

        // not precomputed/cached, analyze
        StringBuilder save = new StringBuilder();
        for (Source s : sources) s.listCoveredPackages(known, save);

        if (save.length() > 0) save.setLength(save.length()-1);
        if (mod != null) {
            mod.registerCoveredPackages(known);
        }
        return known;
    }

    @SuppressWarnings("PackageVisibleInnerClass") // Testing
    static class JarURLStreamHandler extends URLStreamHandler {

        private static final URLStreamHandler fallback = new URLStreamHandler() {
            protected @Override URLConnection openConnection(URL u) throws IOException {
                return URI.create(u.toString()).toURL().openConnection();
            }
        };

        private final URLStreamHandler originalJarHandler;
        private ClassLoader loader;

        JarURLStreamHandler(URLStreamHandler originalJarHandler) {
            this.originalJarHandler = originalJarHandler;
        }

        private JarURLStreamHandler(ClassLoader l) {
            this(fallback);
            this.loader = l;
        }

        /**
         * Creates URLConnection for URL with res protocol.
         * @param u URL for which the URLConnection should be created
         * @return URLConnection
         * @throws IOException
         */
        @Override
        protected JarURLConnection openConnection(URL u) throws IOException {
            String url = u.getFile();//toExternalForm();
            int bang = url.indexOf("!/");
            if (bang == -1) {
                throw new IOException("Malformed JAR-protocol URL: " + u);
            }
            String filePath = url.substring(0, bang);
            String jar;
            AGAIN: for (;;) try {
                final URI uri = new URI(filePath);
                if (uri.getScheme().equals("file")) {
                    jar = BaseUtilities.toFile(uri).getPath();
                } else {
                    jar = null;
                }
                break;
            } catch (URISyntaxException x) {
                if (filePath.contains(" ")) {
                    filePath = filePath.replace(" ", "%20");
                    continue;
                }
                throw new IOException(x);
            }
            Source _src = Source.sources.get(jar);
            if (LOGGER.isLoggable(Level.FINE)) {
                LOGGER.log(Level.FINER, "openConnection for {0} jar: {1} src: {2}", new Object[]{u, jar, _src});
            }
            if (_src == null) {
                try {
                    Method m = URLStreamHandler.class.getDeclaredMethod("openConnection", URL.class);
                    m.setAccessible(true);
                    JarURLConnection ret = (JarURLConnection) m.invoke(originalJarHandler, u);
                    if (LOGGER.isLoggable(Level.FINER)) {
                        LOGGER.log(Level.FINER, "Calling original {0} yields {1}", new Object[]{originalJarHandler, ret});
                    }
                    return ret;
                } catch (IllegalAccessException | NoSuchMethodException | InvocationTargetException | RuntimeException e) {
                    throw new IOException(e.toString(), e);
                }
            }
            String _name = url.substring(bang + 2);
            try {
                _name = new URI(_name).getPath();
            } catch (URISyntaxException x) {
                throw new IOException("Decoding " + u + ": " + x.getMessage(), x);
            }
            if (LOGGER.isLoggable(Level.FINER)) {
                LOGGER.log(Level.FINER, "creating NbJarURLConnection({0},{1},{2})", new Object[]{u, _src, _name});
            }
            return new NbJarURLConnection (u, _src, _name, loader);
        }

        @Override
        protected void parseURL(URL u, String spec, int start, int limit) {
            if (spec.startsWith("/")) {
                setURL(
                    u, "jar", u.getHost(), u.getPort(),
                    u.getAuthority(), u.getUserInfo(),
                    u.getFile().replaceFirst("!/.*$", "!" + spec), // NOI18N
                    u.getQuery(), u.getRef()
                );
            } else {
                super.parseURL(u, spec, start, limit);
            }
        }

    }

    /** URLConnection for URL with res protocol.
     *
     */
    private static class NbJarURLConnection extends JarURLConnection {
        private final JarSource src;
        private final String name;
        private byte[] data;
        private InputStream iStream;
        private final ClassLoader loader;

        /**
         * Creates new URLConnection
         * @param url the parameter for which the connection should be
         * created
         */
        private NbJarURLConnection(URL url, Source src, String name, ClassLoader l) throws MalformedURLException {
            super(url);
            this.src = (JarSource)src;
            this.name = name;
            this.loader = l;
        }

        private boolean isFolder() {
            return name.length() == 0 || name.endsWith("/");
        }

        @Override
        public void connect() throws IOException {
            if (isFolder()) {
                return; // #139087: odd but harmless
            }
            if (data == null) {
                data = src.getClassData(name);
                if (data == null) {
                    throw new FileNotFoundException(getURL().toString());
                }
            }
        }

        @Override
        public long getLastModified() {
            return Stamps.getModulesJARs().lastModified();
        }

        @Override
        public String getContentType() {
            String contentType = guessContentTypeFromName(name);
            if (contentType == null) {
                contentType = "content/unknown";
            }
            return contentType;
        }

        public @Override int getContentLength() {
            if (isFolder()) {
                return -1;
            }
            try {
                this.connect();
                return data.length;
            } catch (IOException e) {
                return -1;
            }
        }


        public @Override InputStream getInputStream() throws IOException {
            if (isFolder()) {
                throw new IOException("Cannot open a folder"); // NOI18N
            }
            this.connect();
            if (iStream == null) iStream = new ByteArrayInputStream(data);
            return iStream;
        }

        @Override
        public JarFile getJarFile() throws IOException {
            return new JarFile(src.file); // #134424
        }

        @SuppressWarnings("rawtypes")
        public @Override Object getContent(Class[] classes) throws IOException {
            if (Arrays.asList(classes).contains(ClassLoader.class)) {
                return loader;
            } else {
                return super.getContent(classes);
            }
        }
    }
}
