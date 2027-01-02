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

package org.netbeans.modules.java.completion;

import java.io.File;
import java.io.FileWriter;
import java.util.List;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.swing.text.Document;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.java.source.CompilationInfo;
import org.netbeans.api.java.source.ElementHandle;
import org.netbeans.api.lexer.Language;
import org.netbeans.modules.parsing.api.ParserManager;
import org.netbeans.modules.parsing.api.Source;
import org.netbeans.api.java.source.support.ReferencesCount;
import org.openide.cookies.EditorCookie;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.loaders.DataObject;

/**
 * Reproducer for https://github.com/apache/netbeans/issues/9731
 */
public class JavaCompletionTask9731Test extends CompletionTestBase {

    public JavaCompletionTask9731Test(String testName) {
        super(testName);
    }

    private static final String UNTYPED_LAMBDA =
        """
        import java.util.Comparator;
        import java.nio.file.Path;
        
        class Test {
            private Comparator<Path> COMP = (p1, p2) -> {
                p1.<caret>
                return 0;
            };
        }
        """;

    private static final String TYPED_LAMBDA =
        """
        import java.util.Comparator;
        import java.nio.file.Path;
        
        class Test {
            private Comparator<Path> COMP = (Path p1, Path p2) -> {
                p1.<caret>
                return 0;
            };
        }
        """;

    private static final String UNTYPED_LOCAL_LAMBDA =
        """
        import java.util.Comparator;
        import java.nio.file.Path;
        
        class Test {
            void m() {
                Comparator<Path> c = (p1, p2) -> {
                    p1.<caret>
                    return 0;
                };
            }
        }
        """;

    private static final String NESTED_COMPARING =
        """
        import java.util.Comparator;
        import java.nio.file.Path;
        
        class Test {
            private Comparator<Path> COMP = Comparator.comparing(p -> {
                p.<caret>
                return 0;
            });
        }
        """;

    private static final String ENUM_CONST_CTOR_ARG =
        """
        import java.util.function.BiConsumer;
        
        class Test {
            enum Op {
                O((a, b) -> {
                    a.<caret>
                    return 0;
                });
                Op(BiConsumer<String, String> f) { }
            }
        }
        """;

    public void testUntypedLambdaParamMemberCompletion() throws Exception {
        List<String> items = complete(UNTYPED_LAMBDA);
        assertTrue("expected toAbsolutePath among items, got: " + items, items.stream().anyMatch(s -> s.startsWith("toAbsolutePath")));
    }

    public void testUntypedLocalLambdaParamMemberCompletion() throws Exception {
        List<String> items = complete(UNTYPED_LOCAL_LAMBDA);
        assertTrue("expected toAbsolutePath among items, got: " + items, items.stream().anyMatch(s -> s.startsWith("toAbsolutePath")));
    }

    public void testTypedLambdaParamMemberCompletion() throws Exception {
        List<String> items = complete(TYPED_LAMBDA);
        assertTrue("expected toAbsolutePath among items, got: " + items, items.stream().anyMatch(s -> s.startsWith("toAbsolutePath")));
    }

    /**
     * The actual reproducer shape of #9731: the lambda is nested in a
     * static factory call inside the field initializer. The standalone
     * re-attribution of the initializer keeps the parameter as
     * {@code Object} (the unbound type parameter of
     * {@code Comparator.comparing}), not as an error type.
     */
    public void testNestedComparingLambdaParamMemberCompletion() throws Exception {
        List<String> items = complete(NESTED_COMPARING);
        assertTrue("expected toAbsolutePath among items, got: " + items, items.stream().anyMatch(s -> s.startsWith("toAbsolutePath")));
    }

    /**
     * Regression guard: for an enum constant constructor argument the
     * target type is inferable, so the parameter symbols are already
     * correct and must not be touched.
     */
    public void testEnumConstCtorArgLambdaParamMemberCompletion() throws Exception {
        List<String> items = complete(ENUM_CONST_CTOR_ARG);
        assertTrue("expected length among items, got: " + items, items.stream().anyMatch(s -> s.startsWith("length")));
    }

    private List<String> complete(String source) throws Exception {
        int caret = source.indexOf("<caret>");
        assertTrue(caret > -1);
        source = source.substring(0, caret) + source.substring(caret + 8); //NOI18N
        this.sourceLevel.set("11");
        File testSource = new File(getWorkDir(), "test/Test.java");
        testSource.getParentFile().mkdirs();
        try (FileWriter w = new FileWriter(testSource)) {
            w.write(source);
        }
        afterTestSetup();
        FileObject testSourceFO = FileUtil.toFileObject(testSource);
        assertNotNull(testSourceFO);
        DataObject testSourceDO = DataObject.find(testSourceFO);
        assertNotNull(testSourceDO);
        EditorCookie ec = testSourceDO.getCookie(EditorCookie.class);
        assertNotNull(ec);
        final Document doc = ec.openDocument();
        assertNotNull(doc);
        doc.putProperty(Language.class, JavaTokenId.language());
        doc.putProperty("mimeType", "text/x-java");
        Source s = Source.create(doc);
        JavaCompletionTask<String> task = JavaCompletionTask.create(caret, new SIFactory(), java.util.EnumSet.noneOf(JavaCompletionTask.Options.class), null);
        ParserManager.parse(List.of(s), task);
        return task.getResults();
    }

    private static class SIFactory implements JavaCompletionTask.ItemFactory<String>, JavaCompletionTask.ModuleItemFactory<String>, JavaCompletionTask.LambdaItemFactory<String>, JavaCompletionTask.RecordPatternItemFactory<String> {

        @Override
        public String createKeywordItem(String kwd, String postfix, int substitutionOffset, boolean smartType) {
            return kwd + "::kw" + postfix;
        }

        @Override
        public String createPackageItem(String pkgFQN, int substitutionOffset, boolean inPackageStatement) {
            return pkgFQN + "::pkg";
        }

        @Override
        public String createTypeItem(CompilationInfo info, TypeElement elem, DeclaredType type, int substitutionOffset, ReferencesCount rc, boolean isDeprecated, boolean insideNew, boolean addTypeVars, boolean addSimpleName, boolean smartType, boolean autoImportEnclosingType) {
            return elem.getQualifiedName() + "::type";
        }

        @Override
        public String createTypeItem(ElementHandle<TypeElement> handle, java.util.EnumSet<ElementKind> kinds, int substitutionOffset, ReferencesCount rc, Source source, boolean insideNew, boolean addTypeVars, boolean afterExtends) {
            return handle.getQualifiedName() + "::type";
        }

        @Override
        public String createArrayItem(CompilationInfo info, ArrayType type, int substitutionOffset, ReferencesCount rc, Elements elements) {
            return type + "::array";
        }

        @Override
        public String createTypeParameterItem(TypeParameterElement elem, int substitutionOffset) {
            return elem.getSimpleName() + "::typevar";
        }

        @Override
        public String createVariableItem(CompilationInfo info, VariableElement elem, TypeMirror type, int substitutionOffset, ReferencesCount rc, boolean isInherited, boolean isDeprecated, boolean smartType, int assignToVarOffset) {
            return elem.getSimpleName() + "::var";
        }

        @Override
        public String createVariableItem(CompilationInfo info, String varName, int substitutionOffset, boolean newVarName, boolean smartType) {
            return varName + "::var";
        }

        @Override
        public String createExecutableItem(CompilationInfo info, ExecutableElement elem, ExecutableType type, int substitutionOffset, ReferencesCount rc, boolean isInherited, boolean isDeprecated, boolean inImport, boolean addSemicolon, boolean smartType, int assignToVarOffset, boolean memberRef, boolean insertTextParams) {
            return elem.getSimpleName() + "::method";
        }

        @Override
        public String createThisOrSuperConstructorItem(CompilationInfo info, ExecutableElement elem, ExecutableType type, int substitutionOffset, boolean isDeprecated, String name, boolean insertTextParams) {
            return name + "::ctor";
        }

        @Override
        public String createOverrideMethodItem(CompilationInfo info, ExecutableElement elem, ExecutableType type, int substitutionOffset, boolean implement) {
            return elem.getSimpleName() + "::override";
        }

        @Override
        public String createGetterSetterMethodItem(CompilationInfo info, VariableElement elem, TypeMirror type, int substitutionOffset, String name, boolean setter) {
            return name + "::gen";
        }

        @Override
        public String createDefaultConstructorItem(TypeElement elem, int substitutionOffset, boolean smartType) {
            return elem.getSimpleName() + "()::ctor";
        }

        @Override
        public String createParametersItem(CompilationInfo info, ExecutableElement elem, ExecutableType type, int substitutionOffset, boolean isDeprecated, int activeParamIndex, String name) {
            return name + "::params";
        }

        @Override
        public String createAnnotationItem(CompilationInfo info, TypeElement elem, DeclaredType type, int substitutionOffset, ReferencesCount rc, boolean isDeprecated) {
            return elem.getQualifiedName() + "::ann";
        }

        @Override
        public String createAttributeItem(CompilationInfo info, ExecutableElement elem, ExecutableType type, int substitutionOffset, boolean isDeprecated) {
            return elem.getSimpleName() + "::attr";
        }

        @Override
        public String createAttributeValueItem(CompilationInfo info, String value, String documentation, TypeElement element, int substitutionOffset, ReferencesCount rc) {
            return value + "::val";
        }

        @Override
        public String createStaticMemberItem(CompilationInfo info, DeclaredType type, Element memberElem, TypeMirror memberType, boolean multipleVersions, int substitutionOffset, boolean isDeprecated, boolean addSemicolon, boolean smartType) {
            return memberElem.getSimpleName() + "::static";
        }

        @Override
        public String createStaticMemberItem(ElementHandle<TypeElement> handle, String name, int substitutionOffset, boolean addSemicolon, ReferencesCount rc, Source source, boolean smartType) {
            return name + "::static";
        }

        @Override
        public String createChainedMembersItem(CompilationInfo info, List<? extends Element> chainedElems, List<? extends TypeMirror> chainedTypes, int substitutionOffset, boolean isDeprecated, boolean addSemicolon) {
            return chainedElems.getLast().getSimpleName() + "::chain";
        }

        @Override
        public String createInitializeAllConstructorItem(CompilationInfo info, boolean isDefault, Iterable<? extends VariableElement> fields, ExecutableElement superConstructor, TypeElement parent, int substitutionOffset) {
            return parent.getSimpleName() + "()::gen";
        }

        @Override
        public String createModuleItem(String moduleName, int substitutionOffset) {
            return moduleName + "::module";
        }

        @Override
        public String createLambdaItem(CompilationInfo info, TypeElement elem, DeclaredType type, int substitutionOffset, boolean expression, boolean addSemicolon) {
            return elem.getQualifiedName() + "::lambda";
        }

        @Override
        public String createRecordPatternItem(CompilationInfo info, TypeElement elem, DeclaredType type, int substitutionOffset, ReferencesCount rc, boolean isDeprecated, boolean insideNew, boolean addTypeVars) {
            return elem.getQualifiedName() + "::recordpattern";
        }
    }
}
