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

import java.io.IOException;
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


    public static class MockClassWithReplacer implements java.io.Serializable {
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
}
