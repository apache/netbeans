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

public class TemporalFieldsAnnotatedTest extends NbTestCase {

    public TemporalFieldsAnnotatedTest(String name) {
        super(name);
    }

    public void testDateWithoutTemporal() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            private java.util.Date created;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings("6:27-6:34:verifier:MSG_TemporalAttrNotAnnotatedProperly");
    }

    public void testCalendarWithoutTemporal() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            private java.util.Calendar created;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings("6:31-6:38:verifier:MSG_TemporalAttrNotAnnotatedProperly");
    }

    public void testDateWithTemporal() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            @Temporal(TemporalType.DATE)
                            private java.util.Date created;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings();
    }

    public void testLocalDateNeedsNoTemporal() throws Exception {
        JPAHintTestUtils.create()
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            @Id
                            private Long id;
                            private java.time.LocalDate created;
                        }
                        """)
                .run(ValidAttributes.class)
                .assertWarnings();
    }
}
