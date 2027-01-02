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

public class SerializableClassTest extends NbTestCase {

    public SerializableClassTest(String name) {
        super(name);
    }

    public void testNonSerializableEntity() throws Exception {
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
                .run(SerializableClass.class)
                .assertWarnings("3:13-3:17:verifier:MSG_NonSerializableClass");
    }

    public void testSerializableEntity() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test implements java.io.Serializable {
                            @Id
                            private Long id;
                        }
                        """)
                .run(SerializableClass.class)
                .assertWarnings();
    }

    public void testSerializableSuperclass() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test extends Base {
                            @Id
                            private Long id;
                        }
                        """)
                .input("test/Base.java",
                        """
                        package test;
                        public class Base implements java.io.Serializable {
                        }
                        """)
                .run(SerializableClass.class)
                .assertWarnings();
    }

    public void testNonSerializableIdClass() throws Exception {
        JPAHintTestUtils.create()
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
                .assertWarnings("3:0-3:22:verifier:MSG_NonSerializableClass");
    }

    public void testFullyQualifiedIdClass() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        @javax.persistence.IdClass(TestPK.class)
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
                .assertWarnings("3:0-3:40:verifier:MSG_NonSerializableClass");
    }

    public void testSerializableIdClass() throws Exception {
        JPAHintTestUtils.create()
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
                        public class TestPK implements java.io.Serializable {
                            private Long id;
                        }
                        """)
                .run(SerializableClass.class)
                .assertWarnings();
    }
}
