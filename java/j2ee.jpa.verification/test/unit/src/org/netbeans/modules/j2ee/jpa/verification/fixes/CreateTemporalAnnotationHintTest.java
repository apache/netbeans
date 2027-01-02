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
 * Tests the "Create @Temporal annotation" fix.
 */
public class CreateTemporalAnnotationHintTest extends NbTestCase {

    public CreateTemporalAnnotationHintTest(String name) {
        super(name);
    }

    public void testCreateTemporal() throws Exception {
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
                            private java.util.Date created;
                        }
                        """)
                .run(ValidAttributes.class)
                .findWarning("6:27-6:34:verifier:MSG_TemporalAttrNotAnnotatedProperly")
                .assertFixes("LBL_CreateTemporalAnnotationHint");

        FileObject file = FixTestSupport.sourceFile(this, "test/Test.java");
        new CreateTemporalAnnotationHint(file, FixTestSupport.field(file, "test.Test", "created")).implement();

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private Long id;
                         @Temporal(javax.persistence.TemporalType.DATE)
                         private java.util.Date created;
                     }
                     """, FixTestSupport.text(file));
    }
}
