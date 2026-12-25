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
package org.netbeans.modules.j2ee.jpa.verification.rules.entity;

import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.j2ee.jpa.verification.JPAHintTestUtils;
import org.netbeans.modules.java.hints.test.api.HintTest;

public class IdDefinedInHierarchyTest extends NbTestCase {

    public IdDefinedInHierarchyTest(String name) {
        super(name);
    }

    public void testMissingId() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("""
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            private String name;
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings("3:13-3:17:error:MSG_NoIdDefinedInHierarchy");
    }

    public void testIdPresent() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("""
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings();
    }

    public void testIdInMappedSuperclass() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test extends Base {
                        }
                        """)
                .input("test/Base.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @MappedSuperclass
                        public class Base {
                            @Id
                            private Long id;
                        }
                        """)
                .run(IdDefinedInHierarchy.class) // runs on the first input file
                .assertWarnings();
    }

    public void testFullyQualifiedAnnotation() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("""
                        package test;
                        @javax.persistence.Entity
                        public class Test {
                            private String name;
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings("2:13-2:17:error:MSG_NoIdDefinedInHierarchy");
    }
}
