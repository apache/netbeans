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

import java.io.Externalizable;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.ObjectOutput;
import java.io.ObjectOutputStream;
import java.io.Serializable;
    import org.junit.Test;
import static org.junit.Assert.*;

public class NbMarshalledObjectTest {

    @Test
    public void readUnexpectedClass() throws Exception {
        NbMarshalledObject mo = new NbMarshalledObject(43L);
        try {
            Integer res = mo.get(Integer.class);
            fail("Unexpected result: " + res);
        } catch (IOException ex) {
            String msg = ex.getMessage();
            assertTrue(msg, msg.contains("Expecting java.lang.Integer but got java.lang.Long"));
        }

        Long correctResult = mo.get(Long.class);
        assertEquals(Long.valueOf(43), correctResult);
    }

    @Test
    public void readViaReplacer() throws Exception {
        MockClassWithReplacer data = new MockClassWithReplacer();
        NbMarshalledObject mo = new NbMarshalledObject(data);

        MockClassWithReplacer copy = mo.get(MockClassWithReplacer.class);
        assertNotNull(copy);
    }

    @Test
    public void readSuperClassViaReplacer() throws Exception {
        MockClassWithReplacer data = new MockClassWithReplacer();
        NbMarshalledObject mo = new NbMarshalledObject(data);

        MockSuperClass copy = mo.get(MockSuperClass.class);
        assertNotNull(copy);
    }

    @Test
    public void readViaExternalizableReplacer() throws Exception {
        MockClassWithExternalizableReplacer data = new MockClassWithExternalizableReplacer();
        data.meaning = 6 * 7;
        NbMarshalledObject mo = new NbMarshalledObject(data);

        MockClassWithExternalizableReplacer copy = mo.get(MockClassWithExternalizableReplacer.class);
        assertNotNull(copy);
        assertEquals(42, copy.meaning);
    }

    @Test
    public void readViaExternalizableReplacerWithSubclass() throws Exception {
        MockClassWithExternalizableSubclass data = new MockClassWithExternalizableSubclass();
        data.meaning = 6 * 6;
        NbMarshalledObject mo = new NbMarshalledObject(data);

        MockClassWithExternalizableSubclass copy = mo.get(MockClassWithExternalizableSubclass.class);
        assertNotNull(copy);
        assertEquals(36, copy.meaning);
    }

    @Test
    public void unrelatedReplaceIsDetected() throws Exception {
        MockWrongReplace data = new MockWrongReplace();
        NbMarshalledObject mo = new NbMarshalledObject(data);

        try {
            Object copy = mo.get(MockWrongReplace.class);
            fail("Nothing shall be returned, but was: " + copy);
        } catch (InvalidObjectException ex) {
            assertTrue(ex.getMessage(), ex.getMessage().contains("Waiting for org.openide.util.io.NbMarshalledObjectTest$MockWrongReplace instance, but"));
        }
    }

    public static abstract class MockSuperClass implements Serializable {
    }

    public static class MockClassWithReplacer extends MockSuperClass {
        static final long serialVersionUID = 1L;

        private Object writeReplace() {
            return new Replacer();
        }

        private static final class Replacer implements java.io.Serializable {
            static final long serialVersionUID = 1L;

            private Object readResolve() {
                return new MockClassWithReplacer();
            }
        }
    }

    public static class MockClassWithExternalizableReplacer implements java.io.Externalizable {
        static final long serialVersionUID = 1L;

        Object meaning;

        /** the method is package private so it is "visible" for subclasses
         * like {@link MockClassWithExternalizableSubclass}.
         */
        final Object writeReplace() {
            return new ExternalizableReplacer(this);
        }

        @Override
        public void writeExternal(ObjectOutput out) throws IOException {
            out.writeObject(meaning);
        }

        @Override
        public void readExternal(ObjectInput in) throws IOException, ClassNotFoundException {
            meaning = in.readObject();
        }

        private static final class ExternalizableReplacer implements java.io.Serializable {
            static final long serialVersionUID = 1L;
            private java.io.Externalizable ex;

            private ExternalizableReplacer(java.io.Externalizable ex) {
                this.ex = ex;
            }

            private void writeObject(ObjectOutputStream oos)
            throws IOException, ClassNotFoundException {
                oos.writeUTF(ex.getClass().getName());
                ex.writeExternal(oos);
            }

            private void readObject(ObjectInputStream ois) throws IOException, ReflectiveOperationException {
                String className = ois.readUTF();
                assertNull(ex);
                ex = (Externalizable) Class.forName(className).getConstructor().newInstance();
                ex.readExternal(ois);
            }

            private Object readResolve() {
                return ex;
            }
        }
    }

    public static final class MockClassWithExternalizableSubclass extends MockClassWithExternalizableReplacer {
    }

    public static final class MockWrongReplace implements Serializable {
        static final long serialVersionUID = 1L;

        private Object writeReplace() {
            return new WrongReplace();
        }

        private static final class WrongReplace implements Serializable {
            static final long serialVersionUID = 1L;

            private Object readResolve() {
                // completely unrelated object
                return new MockClassWithReplacer();
            }
        }
    }
}
