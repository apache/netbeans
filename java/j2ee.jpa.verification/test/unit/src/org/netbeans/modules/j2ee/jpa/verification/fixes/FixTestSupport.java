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
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.util.ElementFilter;
import javax.swing.text.Document;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.junit.NbTestCase;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;

import static junit.framework.TestCase.assertEquals;
import static junit.framework.TestCase.assertNotNull;

/**
 * Helpers for fix tests. HintTest can only apply JavaFix instances, the JPA fixes are
 * plain Fix implementations, so the tests call {@code implement()} directly.
 * HintTest must be created directly in the test method (not through a helper), so it
 * writes the sources to the work dir of that test.
 */
final class FixTestSupport {

    private FixTestSupport() {
    }

    /**
     * @param path path relative to the HintTest source root, e.g. "test/Test.java"
     */
    static FileObject sourceFile(NbTestCase test, String path) throws IOException {
        FileObject file = FileUtil.toFileObject(new File(test.getWorkDir(), "src/" + path));
        assertNotNull(path, file);
        return file;
    }

    /**
     * @return current content of the file; the fixes change the editor document,
     * not the file on disk, if the file is opened
     */
    static String text(FileObject file) throws Exception {
        EditorCookie ec = DataObject.find(file).getLookup().lookup(EditorCookie.class);
        Document doc = ec.openDocument();
        return doc.getText(0, doc.getLength());
    }

    static ElementHandle<TypeElement> type(String className) {
        return ElementHandle.createTypeElementHandle(ElementKind.CLASS, className);
    }

    static ElementHandle<Element> field(FileObject file, String className, String fieldName) throws IOException {
        List<ElementHandle<Element>> result = new ArrayList<>();
        JavaSource.forFileObject(file).runUserActionTask(cc -> {
            cc.toPhase(JavaSource.Phase.RESOLVED);
            TypeElement clazz = cc.getElements().getTypeElement(className);
            for (VariableElement var : ElementFilter.fieldsIn(clazz.getEnclosedElements())) {
                if (var.getSimpleName().contentEquals(fieldName)) {
                    result.add(ElementHandle.create((Element) var));
                }
            }
        }, true);
        assertEquals(className + "." + fieldName, 1, result.size());
        return result.get(0);
    }
}
