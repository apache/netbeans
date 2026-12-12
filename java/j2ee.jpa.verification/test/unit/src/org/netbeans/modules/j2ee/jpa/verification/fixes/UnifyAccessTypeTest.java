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
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.ConsistentAccessType;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;

/**
 * Tests the fixes that unify field and property access.
 */
public class UnifyAccessTypeTest extends NbTestCase {

    public UnifyAccessTypeTest(String name) {
        super(name);
    }

    public void testUnifyFieldAccess() throws Exception {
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
                            private String name;
                            public Long getId() {
                                return id;
                            }
                            @Column(name = "full_name")
                            public String getName() {
                                return name;
                            }
                        }
                        """)
                .run(ConsistentAccessType.class)
                .findWarning("3:13-3:17:error:MSG_InconsistentAccessType")
                .assertFixes("LBL_UnifyFieldAccess", "LBL_UnifyPropertyAccess");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new UnifyAccessType.UnifyFieldAccess(file, FixTestSupport.type("test.Test")).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;
                         @Column(name = "full_name")
                         private String name;
                         public Long getId() {
                             return id;
                         }
                         public String getName() {
                             return name;
                         }
                     }
                     """, FixTestSupport.text(file));
    }

    public void testUnifyPropertyAccess() throws Exception {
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
                            private String name;
                            public Long getId() {
                                return id;
                            }
                            @Column(name = "full_name")
                            public String getName() {
                                return name;
                            }
                        }
                        """)
                .run(ConsistentAccessType.class)
                .findWarning("3:13-3:17:error:MSG_InconsistentAccessType")
                .assertFixes("LBL_UnifyFieldAccess", "LBL_UnifyPropertyAccess");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new UnifyAccessType.UnifyPropertyAccess(file, FixTestSupport.type("test.Test")).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         private Long id;
                         private String name;
                         @Id
                         public Long getId() {
                             return id;
                         }
                         @Column(name = "full_name")
                         public String getName() {
                             return name;
                         }
                     }
                     """, FixTestSupport.text(file));
    }
}
