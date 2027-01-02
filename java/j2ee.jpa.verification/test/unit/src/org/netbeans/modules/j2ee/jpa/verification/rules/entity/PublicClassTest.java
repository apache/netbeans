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

public class PublicClassTest extends NbTestCase {

    public PublicClassTest(String name) {
        super(name);
    }

    public void testNonPublicIdClass() throws Exception {
        JPAHintTestUtils.create()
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
                .assertWarnings("3:0-3:22:error:MSG_NonPublicClassAsEntity");
    }

    public void testPublicIdClass() throws Exception {
        JPAHintTestUtils.create()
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
                        public class TestPK implements java.io.Serializable {
                            private Long id;
                        }
                        """)
                .run(PublicClass.class)
                .assertWarnings();
    }
}
