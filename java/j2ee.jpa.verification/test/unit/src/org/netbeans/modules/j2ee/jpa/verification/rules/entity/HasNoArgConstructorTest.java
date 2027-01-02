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

public class HasNoArgConstructorTest extends NbTestCase {

    public HasNoArgConstructorTest(String name) {
        super(name);
    }

    public void testNoNoArgConstructor() throws Exception {
        JPAHintTestUtils.create()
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
                .assertWarnings("3:13-3:17:warning:MSG_HasNoNoArgConstructor");
    }

    public void testProtectedNoArgConstructor() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            protected Test() {
                            }
                            public Test(Long id) {
                                this.id = id;
                            }
                        }
                        """)
                .run(HasNoArgConstructor.class)
                .assertWarnings();
    }

    public void testImplicitConstructor() throws Exception {
        JPAHintTestUtils.create()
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
                .run(HasNoArgConstructor.class)
                .assertWarnings();
    }

    public void testNonPublicClassIgnored() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        class Test {
                            @Id
                            private Long id;
                            Test(Long id) {
                                this.id = id;
                            }
                        }
                        """)
                .run(HasNoArgConstructor.class)
                .assertWarnings();
    }
}
