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
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.PublicClass;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;

/**
 * Tests the "Make class public" fix for a non-public IdClass.
 */
public class MakeClassPublicTest extends NbTestCase {

    public MakeClassPublicTest(String name) {
        super(name);
    }

    public void testMakeIdClassPublic() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        @IdClass(TestPK.class)
                        public class Test {
                            @Id
                            private Long id;
                        }
                        """)
                .input("test/TestPK.java",
                        """
                        package test;
                        class TestPK implements java.io.Serializable {
                            private Long id;
                        }
                        """)
                .run(PublicClass.class)
                .findWarning("3:0-3:22:error:MSG_NonPublicClassAsEntity")
                .assertFixes("LBL_MakeClassPublic");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new MakeClassPublic(FixTestSupport.sourceFile(this, "test/TestPK.java"), FixTestSupport.type("test.TestPK")).implement();

        assertEquals("""
                     package test;
                     public class TestPK implements java.io.Serializable {
                         private Long id;
                     }
                     """, FixTestSupport.text(FixTestSupport.sourceFile(this, "test/TestPK.java")));
    }
}
