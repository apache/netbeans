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
package org.netbeans.modules.j2ee.jpa.verification.fixes;

import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.j2ee.jpa.verification.JPAHintTestUtils;
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.SerializableClass;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;

/**
 * Tests the "Implement java.io.Serializable" fix for an entity and for an IdClass.
 */
public class ImplementSerializableTest extends NbTestCase {

    public ImplementSerializableTest(String name) {
        super(name);
    }

    public void testEntity() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                        }
                        """)
                .run(SerializableClass.class)
                .findWarning("3:13-3:17:verifier:MSG_NonSerializableClass")
                .assertFixes("LBL_ImplementSerializable");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new ImplementSerializable(file, FixTestSupport.type("test.Test")).implement();

        assertEquals("""
                     package test;
                     import java.io.Serializable;
                     import javax.persistence.*;
                     @Entity
                     public class Test implements Serializable {
                         @Id
                         private Long id;
                     }
                     """, FixTestSupport.text(file));
    }

    public void testIdClass() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        @IdClass(TestPK.class)
                        public class Test implements java.io.Serializable {
                            @Id
                            private Long id;
                        }
                        """)
                .input("test/TestPK.java",
                        """
                        package test;
                        public class TestPK {
                            private Long id;
                        }
                        """)
                .run(SerializableClass.class)
                .findWarning("3:0-3:22:verifier:MSG_NonSerializableClass")
                .assertFixes("LBL_ImplementSerializable");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new ImplementSerializable(FixTestSupport.sourceFile(this, "test/TestPK.java"), FixTestSupport.type("test.TestPK")).implement();

        assertEquals("""
                     package test;

                     import java.io.Serializable;

                     public class TestPK implements Serializable {
                         private Long id;
                     }
                     """, FixTestSupport.text(FixTestSupport.sourceFile(this, "test/TestPK.java")));
    }
}
