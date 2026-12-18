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

import java.io.File;
import javax.swing.text.Document;
import javax.lang.model.element.ElementKind;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.j2ee.jpa.model.AccessType;
import org.netbeans.modules.j2ee.jpa.verification.JPAHintTestUtils;
import org.netbeans.modules.j2ee.jpa.verification.rules.entity.IdDefinedInHierarchy;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileObject;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;

/**
 * Tests the code change of the "Create Id" fix. {@link CreateId#implement()} asks for
 * the field in a dialog first, so the tests call {@link CreateId#createIDField} directly.
 * HintTest is created directly in each test, so it writes the sources to this test's work dir.
 */
public class CreateIdTest extends NbTestCase {

    public CreateIdTest(String name) {
        super(name);
    }

    public void testCreateNewIdField() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            private String name;
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings("3:13-3:17:error:MSG_NoIdDefinedInHierarchy");

        assertEquals("""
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

                         public void setId(Long id) {
                             this.id = id;
                         }
                     }
                     """, applyCreateId("id", "Long"));
    }

    public void testPickExistingField() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            private String code;
                            public String getCode() {
                                return code;
                            }
                            public void setCode(String code) {
                                this.code = code;
                            }
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings("3:13-3:17:error:MSG_NoIdDefinedInHierarchy");

        assertEquals("""
                     package test;
                     import javax.persistence.*;
                     @Entity
                     public class Test {
                         @Id
                         private String code;
                         public String getCode() {
                             return code;
                         }
                         public void setCode(String code) {
                             this.code = code;
                         }
                     }
                     """, applyCreateId("code", null));
    }

    public void testWarningGoneAfterFix() throws Exception {
        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java",
                        """
                        package test;
                        import javax.persistence.*;
                        @Entity
                        public class Test {
                            private String name;
                        }
                        """)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings("3:13-3:17:error:MSG_NoIdDefinedInHierarchy");

        String fixed = applyCreateId("id", "Long");

        HintTest.create()
                .classpath(JPAHintTestUtils.javaxPersistenceRoot())
                .input("test/Test.java", fixed)
                .run(IdDefinedInHierarchy.class)
                .assertWarnings();
    }

    /**
     * Runs the code change of CreateId on test/Test.java (field access) and returns the new source.
     */
    private String applyCreateId(String fieldName, String typeName) throws Exception {
        FileObject file = FileUtil.toFileObject(new File(getWorkDir(), "src/test/Test.java"));
        assertNotNull(file);
        new CreateId(file, ElementHandle.createTypeElementHandle(ElementKind.CLASS, "test.Test"), AccessType.FIELD)
                .createIDField(fieldName, typeName);
        // HintTest opened the file in an editor, so the change is in the document, not on disk
        EditorCookie ec = DataObject.find(file).getLookup().lookup(EditorCookie.class);
        Document doc = ec != null ? ec.getDocument() : null;
        return doc != null ? doc.getText(0, doc.getLength()) : file.asText();
    }
}
