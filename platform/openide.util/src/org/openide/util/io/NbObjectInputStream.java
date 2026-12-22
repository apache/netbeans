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
package org.openide.util.io;

import org.openide.util.Lookup;
import org.openide.util.BaseUtilities;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidObjectException;
import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.ObjectStreamClass;
import java.io.Serializable;

import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.openide.util.Exceptions;


// note: keep method resolveObject consistent with NbObjectOutputStream.replaceObject

/** Controlled deserialization stream using the system class loader.
* Employs the classloader available from lookup (currently that used for modules).
* Also contains static methods to safely read objects that might have problems
* during deserialization that should not corrupt the stream. The stream also provides
* support for changing name of stored classes.
*
* @see #readClassDescriptor
*/
public class NbObjectInputStream extends ObjectInputStream {
    /** Classloading strategy. It has two arguments.
     * The descriptor of the class to load and classloader to load the class
     * with (or {@code null}) to use existing strategy classloaders.
     */
    private final Strategy strategy;
    /** check to use on subsequent loads or {@code null} */
    private transient Check check;

    /** Create a new object input.
    * @param is underlying input stream
     * @throws IOException when I/O problems occur
    */
    public NbObjectInputStream(InputStream is) throws IOException {
        this(is, AllModules.INSTANCE);
    }

    /** Creates new object input stream with a custom classloading strategy.
     *
     * @param is underlying input stream
     * @param strategy the strategy to use when loading classes
     * @throws IOException when I/O problems occur
     */
    NbObjectInputStream(InputStream is, Strategy strategy) throws IOException {
        super(is);
        this.strategy = strategy;
        try {
            enableResolveObject(true);
        } catch (SecurityException ex) {
            throw new IOException(ex.toString());
        }
    }

    /* Uses NetBeans module classloader to load the class.
     * @param v description of the class to load
     */
    @Override
    protected Class<?> resolveClass(ObjectStreamClass v) throws IOException, ClassNotFoundException {
        Check current = check;
        if (current != null && current.waitingForInstanceOf() == null) {
            Class<?> clazz = strategy.loadWithCheck(current, v.getName());
            if (current.isExpectedType(clazz)) {
                // class is expected, no further checks
                check = null;
                // and mark it's loader safe
                strategy.markAsSafe(clazz.getClassLoader());
            } else {
                if (current.canBeReplacer(clazz)) {
                    // support replacer-like pattern
                    strategy.markAsSafe(clazz.getClassLoader());
                    check = current.withAwaitInstanceOf(clazz.getDeclaringClass());
                } else {
                    throw new IOException("Expecting " + current.onlyAllow().getName() + " but got " + clazz.getName());
                }
            }
            return clazz;
        } else {
            return strategy.loadSafe(v.getName());
        }
    }

    @Override
    protected Object resolveObject(Object obj) throws IOException {
        Check current = check;
        if (current != null) {
            Class<?> waitingForInstanceOf = current.waitingForInstanceOf();
            if (waitingForInstanceOf != null && waitingForInstanceOf.isInstance(obj)) {
                // enable checks again
                check = current.withoutAwaiting();
            }
        }
        return obj;
    }

    /** Provides a special handling for renaming of serialized classes.
     * <P>
     * Often, as the time goes the serialized classes evolve. They can be moved
     * to new packages, renamed or changed (by a mistake) to not reflect the
     * version of class stored in previous sessions.
     * <P>
     * This method deals with some of this incompatibilites and provides the
     * module owners a way how to fix some of them.
     * <P>
     * When a class is read, the {@link org.openide.util.BaseUtilities#translate(String)} is consulted
     * to find out what whether the name of the class is listed there and
     * what new value is assigned to it. This allows complete rename of the
     * serialized class. For example:
     * <code>org.netbeans.core.NbMainExplorer</code>
     * can be renamed to
     * <code>org.netbeans.core.ui.NbExp</code> - of course supposing that
     * the new class is able to read the serialized fields of the old one.
     * <P>
     * Another useful feature of this method is the ability to supress wrong
     * <code>serialVersionUID</code>. This was causing us a lot of problems,
     * because people were forgetting to specify the <code>serialVersionUID</code>
     * field in their sources and then it was hard to recover from it. Right
     * now we have a solution: Just use {@link org.openide.util.BaseUtilities#translate(String)} framework
     * to assing your class <code>org.yourpackage.YourClass</code> the same
     * name as it had e.g. <code>org.yourpackage.YourClass</code>. This will
     * be interpreted by this method as a hit to suppress <code>serialVersionUID</code>
     * and the <code>NbObjectInputStream</code> will ignore its value.
     * <P>
     * Please see {@link org.openide.util.BaseUtilities#translate(String)} to learn how your module
     * can provide list of classes that changed name or want to suppress <code>serialVersionUID</code>.
     *
     */
    @Override
    protected ObjectStreamClass readClassDescriptor() throws IOException, ClassNotFoundException {
        ObjectStreamClass ose = super.readClassDescriptor();

        String name = ose.getName();
        String newN = BaseUtilities.translate(name);

        if (name == newN) {
            // no translation
            return ose;
        }

        // otherwise reload the ObjectStreamClass to contain the local copy
        Class<?> clazz = strategy.loadSafe(newN);
        ObjectStreamClass newOse = ObjectStreamClass.lookup(clazz);

        // #28021 - it is possible that lookup return null. In that case the conversion
        // table contains class which is not Serializable or Externalizable.
        if (newOse == null) {
            throw new java.io.NotSerializableException(newN);
        }

        return newOse;
    }

    /** Reads an object from the given object input.
    * The object had to be saved by the {@link NbObjectOutputStream#writeSafely} method.
    *
    * @param oi object input
    * @return the read object
    * @exception IOException if IO error occured
    * @exception SafeException if the operation failed but the stream is ok
    *    for further reading
    */
    public static Object readSafely(ObjectInput oi) throws IOException {
        int size = oi.readInt();
        byte[] byteArray = new byte[size];
        oi.readFully(byteArray, 0, size);

        try {
            ByteArrayInputStream bis = new ByteArrayInputStream(byteArray);
            NbObjectInputStream ois = new NbObjectInputStream(bis);
            Object obj = ois.readObject();
            bis.close();

            return obj;
        } catch (Exception exc) {
            // encapsulate all exceptions into safe exception
            throw new SafeException(exc);
        } catch (LinkageError le) {
            throw new SafeException(new InvocationTargetException(le));
        }
    }

    /** Skips an object from the given object input without loading it.
    * The object had to be saved by the {@link NbObjectOutputStream#writeSafely} method.
    *
    * @param oi object input
    * @exception IOException if an I/O error occurred
    */
    public static void skipSafely(ObjectInput oi) throws IOException {
        int size = oi.readInt();
        oi.skip(size);
    }

    /** Loads next object. Sets an <em>expected next class</em> that is supposed
     * to be loaded. If the class being loaded isn't assignable to the <em>expected type</em>
     * then an exception is thrown. Preferrably unassignable objects aren't
     * even attempted to be deserialized at all.
     *
     * @param <T> expected type
     * @param ois stream to read from - gets a special treatment if {@link NbObjectInputStream}
     * @param type the expected type to be loaded
     * @return instance of the expected type
     * @throws IOException
     * @throws ClassNotFoundException
     * @throws ClassCastException
     */
    static <T> T readObject(ObjectInputStream ois, Class<T> type) throws IOException, ClassNotFoundException {
        Objects.requireNonNull(ois);
        Object raw;
        if (ois instanceof NbObjectInputStream nois) {
            Check prev = nois.check;
            try {
                nois.check = new Check(type, null);
                raw = nois.readObject();
                Check after = nois.check;
                if (after != null && after.waitingForInstanceOf() instanceof Class<?> pending) {
                    throw new InvalidObjectException(
                        "Waiting for "
                        + pending.getName()
                        + " instance, but none found when returning "
                        + raw.getClass().getName()
                    );
                }
            } finally {
                nois.check = prev;
            }
        } else {
            raw = ois.readObject();
        }
        return type.cast(raw);
    }

    /** Additional check on subsequent class load. Used in cooperation with
     * {@link #readObject(java.io.ObjectInputStream, java.lang.Class)} method
     * that sets an <em>expected class</em> to be loaded. A special care is
     * taken to support a <em>replacer pattern</em> often used in the NetBeans
     * code. Classloading is limitted when loading resolvers.
     */
    private record Check(Class<?> onlyAllow, Class<?> waitingForInstanceOf) {
        Check withAwaitInstanceOf(Class<?> declaringClass) {
            assert waitingForInstanceOf() == null;
            return new Check(onlyAllow(), declaringClass);
        }

        private Check withoutAwaiting() {
            assert waitingForInstanceOf() != null;
            return new Check(onlyAllow(), null);
        }

        private boolean isExpectedType(Class<?> clazz) {
            return onlyAllow().isAssignableFrom(clazz);
        }

        /**
         * Detects "replacer pattern" used in NetBeans code base. A replacer is
         * an inner class which will then return its declaring class. This
         * method deals also with subclasses and their replacers.
         */
        private boolean canBeReplacer(Class<?> possibleReplacer) throws SecurityException {
            Class<?> ownerOfReplacer = possibleReplacer.getDeclaringClass();
            if (ownerOfReplacer == null) {
                return false;
            } else {
                for (Class<?> toCheck = onlyAllow();
                        Serializable.class.isAssignableFrom(toCheck);
                        toCheck = toCheck.getSuperclass()) {
                    if (toCheck.isAssignableFrom(ownerOfReplacer)) {
                        return true;
                    }
                }
                return false;
            }
        }
    }

    static interface Strategy {
        public Class<?> loadSafe(String name) throws ClassNotFoundException;
        public Class<?> loadWithCheck(Check current, String name) throws ClassNotFoundException;
        public void markAsSafe(ClassLoader clazz);
    }

    static final class AllModules implements Strategy {
        static final AllModules INSTANCE = new AllModules();

        private AllModules() {
        }

        @Override
        public Class<?> loadSafe(String className) throws ClassNotFoundException {
            ClassLoader cl = getNBClassLoader();
            try {
                return Class.forName(className, false, cl);
            } catch (ClassNotFoundException cnfe) {
                String msg = "Offending classloader: " + cl; // NOI18N
                throw Exceptions.attachMessage(cnfe, msg);
            }
        }

        @Override
        public Class<?> loadWithCheck(Check current, String name) throws ClassNotFoundException {
            return loadSafe(name);
        }

        @Override
        public void markAsSafe(ClassLoader clazz) {
        }

        /** Lazy create default NB classloader for use during deserialization. */
        private static ClassLoader getNBClassLoader() {
            ClassLoader c = Lookup.getDefault().lookup(ClassLoader.class);

            return (c != null) ? c : ClassLoader.getSystemClassLoader();
        }
    }

    static Strategy incrementalStrategy(ClassLoader initial) {
        return new IncrementalLoaders(initial, AllModules::getNBClassLoader);
    }

    static final class IncrementalLoaders implements Strategy {
        private final Set<ClassLoader> known = new LinkedHashSet<>();
        private final Supplier<ClassLoader> all;

        IncrementalLoaders(ClassLoader initial, Supplier<ClassLoader> all) {
            this.known.add(initial);
            this.all = all;
        }

        @Override
        public Class<?> loadSafe(String className) throws ClassNotFoundException {
            ClassNotFoundException cnfe = null;
            for (ClassLoader cl : known) {
                try {
                    return Class.forName(className, false, cl);
                } catch (ClassNotFoundException ex) {
                    cnfe = ex;
                }
            }
            String msg = "Offending classloaders: " + known; // NOI18N
            throw Exceptions.attachMessage(cnfe, msg);
        }

        @Override
        public Class<?> loadWithCheck(Check current, String name) throws ClassNotFoundException {
            ClassNotFoundException failure = null;
            for (ClassLoader loader : known) {
                try {
                    return Class.forName(name, false, loader);
                } catch (ClassNotFoundException ex) {
                    failure = ex;
                }
            }
            try {
                Class<?> clazz = Class.forName(name, false, all.get());
                return clazz;
            } catch (ClassNotFoundException ex) {
                if (failure != null) {
                    ex.addSuppressed(failure);
                }
                throw ex;
            }
        }

        @Override
        public void markAsSafe(ClassLoader loader) {
            known.add(loader);
        }
    }
}
