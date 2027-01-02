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
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.HasNoArgConstructor;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;

/**
 * Tests the "Create default constructor" fix.
 */
public class CreateDefaultConstructorTest extends NbTestCase {

    public CreateDefaultConstructorTest(String name) {
        super(name);
    }

    public void testCreateDefaultConstructor() throws Exception {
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
                            public Test(Long id) {
                                this.id = id;
                            }
                        }
                        """)
                .run(HasNoArgConstructor.class)
                .findWarning("3:13-3:17:warning:MSG_HasNoNoArgConstructor")
                .assertFixes("LBL_CreateDefaultConstructor");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new CreateDefaultConstructor(file, FixTestSupport.type("test.Test")).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;

                         public Test() {
                         }
                         public Test(Long id) {
                             this.id = id;
                         }
                     }
                     """, FixTestSupport.text(file));
    }
}
