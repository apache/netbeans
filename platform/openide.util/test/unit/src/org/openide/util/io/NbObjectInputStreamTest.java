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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class NbObjectInputStreamTest {

    @Test
    public void incrementalLoadersAddTrustedLoader() throws Exception {
        ClassLoader first = singleClassLoader(LoaderPayload.class);
        ClassLoader second = singleClassLoader(AnotherPayload.class);
        NbObjectInputStream.Strategy loaders =
            new NbObjectInputStream.IncrementalLoaders(first, () -> first);

        assertEquals(LoaderPayload.class.getName(),
                loaders.loadSafe(LoaderPayload.class.getName()).getName());
        try {
            loaders.loadSafe(AnotherPayload.class.getName());
            fail("Class must not be visible before its loader is added");
        } catch (ClassNotFoundException expected) {
            // expected
        }

        loaders.markAsSafe(second);
        assertEquals(AnotherPayload.class.getName(),
                loaders.loadSafe(AnotherPayload.class.getName()).getName());
    }

    @Test
    public void readClassFromRequestedClassLoader() throws Exception {
        String name = LoaderPayload.class.getName();
        ClassLoader parent = LoaderPayload.class.getClassLoader();
        ClassLoader child = classLoaderFor(parent, LoaderPayload.class);
        Class<?> childType = Class.forName(name, true, child);
        Constructor<?> constructor = childType.getConstructor(String.class);
        Object original = constructor.newInstance("child");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new NbObjectOutputStream(bytes)) {
            output.writeObject(original);
        }

        NbObjectInputStream.IncrementalLoaders strategy = new NbObjectInputStream.IncrementalLoaders(childType.getClassLoader(), childType::getClassLoader);
        Object copy;
        try (
            NbObjectInputStream input = new NbObjectInputStream(
                new ByteArrayInputStream(bytes.toByteArray()
            ), strategy)
        ) {
            copy = NbObjectInputStream.readObject(input, childType);
        }

        assertEquals(childType, copy.getClass());
        assertEquals(original.toString(), copy.toString());
    }

    @Test
    public void readAssignableChildFromAnotherLoader() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ChildPayload.class);
        Class<?> baseType = Class.forName(BasePayload.class.getName(), true, baseLoader);
        ClassLoader childLoader = singleClassLoader(ChildPayload.class, baseLoader);
        Class<?> childType = Class.forName(ChildPayload.class.getName(), true, childLoader);
        Object original = childType.getConstructor(String.class).newInstance("child");

        Object copy = readWithStrategy(original, baseType, baseLoader, childLoader);

        assertEquals(childType, copy.getClass());
        assertEquals(original.toString(), copy.toString());
    }

    @Test
    public void readAssignableChildArrayFromAnotherLoader() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ChildPayload.class);
        Class<?> baseType = Class.forName(BasePayload.class.getName(), true, baseLoader);
        ClassLoader childLoader = singleClassLoader(ChildPayload.class, baseLoader);
        Class<?> childType = Class.forName(ChildPayload.class.getName(), true, childLoader);
        Object single = childType.getConstructor(String.class).newInstance("child");
        Object[] original = (Object[]) Array.newInstance(single.getClass(), 1);
        original[0] = single;

        Object[] copy = (Object[]) readWithStrategy(original, baseType.arrayType(), baseLoader, childLoader);

        assertEquals(childType.arrayType(), copy.getClass());
        assertEquals(original.length, copy.length);
        assertEquals(original[0].toString(), copy[0].toString());
    }

    @Test
    public void rejectNonAssignableChildFromAnotherLoader() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ChildPayload.class);
        Class<?> unrelatedType = Class.forName(UnrelatedPayload.class.getName(), true, baseLoader);
        ClassLoader childLoader = singleClassLoader(ChildPayload.class, baseLoader);
        Class<?> childType = Class.forName(ChildPayload.class.getName(), true, childLoader);
        Object original = childType.getConstructor(String.class).newInstance("child");

        try {
            readWithStrategy(original, unrelatedType, baseLoader, childLoader);
            fail("A child that is not assignable to the requested type must be rejected");
        } catch (IOException expected) {
            assertEquals("Expecting " + unrelatedType.getName() + " but got " + childType.getName(),
                    expected.getMessage());
        }
    }

    @Test
    public void readResolverFromSameLoader() throws Exception {
        ResolverPayload original = new ResolverPayload(true, "same");

        Object copy = readWithStrategy(
            original, ResolverPayload.class,
            ResolverPayload.class.getClassLoader(), ResolverPayload.class.getClassLoader()
        );

        assertEquals(ResolverPayload.class, copy.getClass());
        assertEquals("same", ((ResolverPayload) copy).value());
    }

    @Test
    public void readResolverFromAnotherLoader() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ResolverPayload.class, ResolverPayload.Resolver.class, LoaderText.class);
        ClassLoader resolverLoader = classLoaderFor(baseLoader, ResolverPayload.class,
                ResolverPayload.Resolver.class);
        ClassLoader textLoader = singleClassLoader(LoaderText.class, resolverLoader);
        Class<?> baseType = Class.forName(ResolverPayload.class.getName(), true, resolverLoader);
        Class<?> resolverType = Class.forName(ResolverPayload.class.getName(), true, resolverLoader);
        Class<?> textType = Class.forName(LoaderText.class.getName(), true, textLoader);
        Object text = textType.getConstructor(String.class).newInstance("another");
        Object original = resolverType.getConstructor(boolean.class, CharSequence.class).newInstance(false, text);

        assertReadObjectFails(original, new NbObjectInputStream.IncrementalLoaders(baseLoader, () -> resolverLoader));
        Object copy = readWithStrategy(original, baseType, baseLoader, textLoader);

        assertEquals(baseType, copy.getClass());
        Object value = baseType.getMethod("value").invoke(copy);
        assertEquals(textType, value.getClass());
        assertEquals("another", value.toString());
    }

    @Test
    public void readResolverFromAnotherLoaderFailsWithDefault() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ResolverPayload.class, ResolverPayload.Resolver.class, LoaderText.class);
        ClassLoader resolverLoader = classLoaderFor(baseLoader, ResolverPayload.class,
                ResolverPayload.Resolver.class);
        ClassLoader textLoader = singleClassLoader(LoaderText.class, resolverLoader);
        Class<?> baseType = Class.forName(ResolverPayload.class.getName(), true, resolverLoader);
        Class<?> resolverType = Class.forName(ResolverPayload.class.getName(), true, resolverLoader);
        Class<?> textType = Class.forName(LoaderText.class.getName(), true, textLoader);
        Object text = textType.getConstructor(String.class).newInstance("another");
        Object original = resolverType.getConstructor(boolean.class, CharSequence.class).newInstance(true, text);

        assertReadObjectFails(original, new NbObjectInputStream.IncrementalLoaders(baseLoader, () -> resolverLoader));
        try {
            Object copy = readWithStrategy(original, baseType, baseLoader, textLoader);
            fail("Unexpected result: " + copy);
        } catch (ClassNotFoundException ex) {
            assertEquals(
                "Cannot load LoaderText class just by regular readObject()",
                "org.openide.util.io.LoaderText", ex.getMessage()
            );
        }
    }

    @Test
    public void readExpectedTypeCanLoadImplementationFromAnotherLoader() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ExpectedPayload.class, LoaderText.class);
        ClassLoader expectedLoader = singleClassLoader(ExpectedPayload.class, baseLoader);
        ClassLoader textLoader = singleClassLoader(LoaderText.class, expectedLoader);
        Class<?> expectedType = Class.forName(ExpectedPayload.class.getName(), true, expectedLoader);
        Class<?> textType = Class.forName(LoaderText.class.getName(), true, textLoader);
        Object text = textType.getConstructor(String.class).newInstance("expected");
        Object original = expectedType.getConstructor(boolean.class, CharSequence.class).newInstance(false, text);

        assertReadObjectFails(original, new NbObjectInputStream.IncrementalLoaders(baseLoader, () -> expectedLoader));
        Object copy = readWithStrategy(original, expectedType,baseLoader, textLoader);

        assertEquals(expectedType, copy.getClass());
        Object value = expectedType.getMethod("value").invoke(copy);
        assertEquals(textType, value.getClass());
        assertEquals("expected", value.toString());
    }

    @Test
    public void readExpectedTypeCanLoadImplementationFromAnotherLoaderFailsWithDefault() throws Exception {
        ClassLoader parent = NbObjectInputStreamTest.class.getClassLoader();
        ClassLoader baseLoader = blockingLoader(parent, ExpectedPayload.class, LoaderText.class);
        ClassLoader expectedLoader = singleClassLoader(ExpectedPayload.class, baseLoader);
        ClassLoader textLoader = singleClassLoader(LoaderText.class, expectedLoader);
        Class<?> expectedType = Class.forName(ExpectedPayload.class.getName(), true, expectedLoader);
        Class<?> textType = Class.forName(LoaderText.class.getName(), true, textLoader);
        Object text = textType.getConstructor(String.class).newInstance("expected");
        Object original = expectedType.getConstructor(boolean.class, CharSequence.class).newInstance(true, text);

        assertReadObjectFails(original, new NbObjectInputStream.IncrementalLoaders(baseLoader, () -> expectedLoader));
        try {
            Object copy = readWithStrategy(original, expectedType,baseLoader, textLoader);
            fail("Unexpected result: " + copy);
        } catch (ClassNotFoundException ex) {
            assertEquals(
                "Cannot load LoaderText class just by regular readObject()",
                "org.openide.util.io.LoaderText", ex.getMessage()
            );
        }
    }

    private static ClassLoader blockingLoader(ClassLoader parent, Class<?>... types) {
        Set<String> blocked = new HashSet<>();
        for (Class<?> type : types) {
            blocked.add(type.getName());
        }
        return new ClassLoader(parent) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (blocked.contains(name)) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
    }

    private static void assertReadObjectFails(Object original, NbObjectInputStream.Strategy strategy)
            throws Exception {
        try {
            readRawWithStrategy(original, strategy);
            fail("Untyped readObject must not load classes from a fallback classloader");
        } catch (ClassNotFoundException expected) {
            // expected
        }
    }

    private static Object readWithStrategy(Object original, Class<?> requestedType, ClassLoader base, ClassLoader all) throws Exception {
        var strategy = new NbObjectInputStream.IncrementalLoaders(base, () -> all);
        try (NbObjectInputStream input = inputFor(original, strategy)) {
            return NbObjectInputStream.readObject(input, requestedType);
        }
    }

    private static Object readRawWithStrategy(Object original, NbObjectInputStream.Strategy strategy)
            throws Exception {
        try (NbObjectInputStream input = inputFor(original, strategy)) {
            return input.readObject();
        }
    }

    private static NbObjectInputStream inputFor(Object original, NbObjectInputStream.Strategy strategy)
            throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new NbObjectOutputStream(bytes)) {
            output.writeObject(original);
        }
        return new NbObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()), strategy);
    }

    public static final class LoaderPayload implements Serializable {
        private static final long serialVersionUID = 1L;
        private final String value;

        public LoaderPayload(String value) {
            this.value = value;
        }

        @Override
        public String toString() {
            return value;
        }
    }

    public static final class AnotherPayload implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    private static ClassLoader singleClassLoader(Class<?> type) {
        return singleClassLoader(type, null);
    }

    private static ClassLoader singleClassLoader(Class<?> type, ClassLoader parent) {
        return classLoaderFor(parent, type);
    }

    private static ClassLoader classLoaderFor(ClassLoader parent, Class<?>... types) {
        Set<String> names = new HashSet<>();
        for (Class<?> type : types) {
            names.add(type.getName());
        }
        return new ClassLoader(parent) {
            private final Map<String, Class<?>> defined = new HashMap<>();

            @Override
            protected Class<?> loadClass(String className, boolean resolve) throws ClassNotFoundException {
                if (!names.contains(className)) {
                    return super.loadClass(className, resolve);
                }
                Class<?> alreadyDefined = defined.get(className);
                if (alreadyDefined != null) {
                    return alreadyDefined;
                }
                String resource = "/" + className.replace('.', '/') + ".class";
                try (InputStream in = NbObjectInputStreamTest.class.getResourceAsStream(resource)) {
                    if (in == null) {
                        throw new ClassNotFoundException(className);
                    }
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[1024];
                    for (;;) {
                        int read = in.read(buffer);
                        if (read == -1) {
                            break;
                        }
                        bytes.write(buffer, 0, read);
                    }
                    Class<?> result = defineClass(className, bytes.toByteArray(), 0, bytes.size());
                    defined.put(className, result);
                    if (resolve) {
                        resolveClass(result);
                    }
                    return result;
                } catch (IOException ex) {
                    throw new ClassNotFoundException(className, ex);
                }
            }
        };
    }

    public static <T> T readExpected(ObjectInputStream ois, Class<T> expected) throws IOException, ClassNotFoundException {
        return NbObjectInputStream.readObject(ois, expected);
    }
}
