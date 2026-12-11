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
package org.netbeans.modules.j2ee.jpa.verification.rules.attribute;

import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.j2ee.jpa.verification.JPAHintTestUtils;
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.ValidAttributes;

public class ValidVersionTypeTest extends NbTestCase {

    public ValidVersionTypeTest(String name) {
        super(name);
    }

    public void testStringVersion() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            @Version
                            private String version;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings("7:19-7:26:verifier:MSG_InvalidVersionType");
    }

    public void testLongVersion() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            @Version
                            private long version;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings();
    }

    public void testTimestampVersion() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            @Version
                            private java.sql.Timestamp version;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings();
    }

    public void testLocalDateTimeVersionBefore32() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            @Version
                            private java.time.LocalDateTime version;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings("7:36-7:43:verifier:MSG_InvalidVersionType");
    }
}
