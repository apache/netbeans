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
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.ValidAttributes;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;

/**
 * Tests the fixes that add a unidirectional relationship annotation.
 */
public class CreateUnidirRelationshipTest extends NbTestCase {

    public CreateUnidirRelationshipTest(String name) {
        super(name);
    }

    public void testUnidirManyToOne() throws Exception {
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
                            private Other other;
                        }
                        """)
                .input("test/Other.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Other {
                            @Id
                            private Long id;
                        }
                        """)
                .run(ValidAttributes.class)
                .findWarning("6:18-6:23:verifier:MSG_EntityRelationNotDefined")
                .assertFixes("LBL_CreateUnidirOneToOneRelationship", "LBL_CreateRelationHint", "LBL_CreateUnidirManyToOneRelationship", "LBL_CreateRelationHint");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new CreateUnidirManyToOneRelationship(file, FixTestSupport.type("test.Test"), FixTestSupport.field(file, "test.Test", "other"), false).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;
                         @ManyToOne
                         private Other other;
                     }
                     """, FixTestSupport.text(file));
    }

    public void testUnidirOneToOne() throws Exception {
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
                            private Other other;
                        }
                        """)
                .input("test/Other.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Other {
                            @Id
                            private Long id;
                        }
                        """)
                .run(ValidAttributes.class)
                .findWarning("6:18-6:23:verifier:MSG_EntityRelationNotDefined")
                .assertFixes("LBL_CreateUnidirOneToOneRelationship", "LBL_CreateRelationHint", "LBL_CreateUnidirManyToOneRelationship", "LBL_CreateRelationHint");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new CreateUnidirOneToOneRelationship(file, FixTestSupport.type("test.Test"), FixTestSupport.field(file, "test.Test", "other"), false).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;
                         @OneToOne
                         private Other other;
                     }
                     """, FixTestSupport.text(file));
    }

    public void testUnidirOneToMany() throws Exception {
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
                            private java.util.List<Other> others;
                        }
                        """)
                .input("test/Other.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Other {
                            @Id
                            private Long id;
                        }
                        """)
                .run(ValidAttributes.class)
                .findWarning("6:34-6:40:verifier:MSG_MVEntityRelationNotDefined")
                .assertFixes("LBL_CreateUnidirOneToManyRelationship", "LBL_CreateRelationHint", "LBL_CreateRelationHint");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new CreateUnidirOneToManyRelationshipHint(file, FixTestSupport.type("test.Test"), FixTestSupport.field(file, "test.Test", "others"), false).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;
                         @OneToMany
                         private java.util.List<Other> others;
                     }
                     """, FixTestSupport.text(file));
    }
}
