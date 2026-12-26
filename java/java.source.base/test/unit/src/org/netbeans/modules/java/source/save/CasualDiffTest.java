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

package org.netbeans.modules.java.source.save;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JEditorPane;
import org.netbeans.api.editor.mimelookup.MimeLookup;
import org.netbeans.api.java.classpath.ClassPath;
import org.netbeans.api.java.classpath.JavaClassPathConstants;
import org.netbeans.api.java.lexer.JavaTokenId;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.JavaSource.Phase;
import org.netbeans.api.java.source.SourceUtilsTestUtil;
import org.netbeans.api.java.source.Task;
import org.netbeans.api.java.source.TestUtilities;
import org.netbeans.api.java.source.TreeMaker;
import org.netbeans.api.java.source.WorkingCopy;
import org.netbeans.api.java.source.support.ErrorAwareTreeScanner;
import org.netbeans.junit.NbTestCase;
import org.netbeans.junit.NbTestSuite;
import org.netbeans.modules.java.JavaDataLoader;
import org.netbeans.modules.java.source.BootClassPathUtil;
import org.netbeans.modules.java.source.usages.IndexUtil;
import org.netbeans.spi.java.classpath.ClassPathProvider;
import org.netbeans.spi.java.classpath.support.ClassPathSupport;
import org.netbeans.spi.java.queries.SourceLevelQueryImplementation;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.SharedClassObject;

/**
 * Verifies that saving a modified compilation unit keeps the parts the
 * modification did not touch byte-identical.
 *
 * <p>Regression tests for
 * <a href="https://github.com/apache/netbeans/issues/9376">#9376</a>:
 * {@link CasualDiff} did not know the tree tags of switch expressions and
 * patterns, so a modification inside such a node either aborted the diff with
 * {@code AssertionError: SWITCH_EXPRESSION ...JCSwitchExpression} or silently
 * dropped text. Each test replicates what the rename refactoring does to a
 * file - rewrites the renamed declaration and its usages via
 * {@link TreeMaker#setLabel}, then commits - and checks the resulting file
 * content.
 *
 * @author mbien
 */
public class CasualDiffTest extends NbTestCase {

    public CasualDiffTest(String name) {
        super(name);
    }

    public static NbTestSuite suite() {
        NbTestSuite suite = new NbTestSuite();
        suite.addTestSuite(CasualDiffTest.class);
        return suite;
    }

    @Override
    protected void setUp() throws Exception {
        ClassPathProvider cpp = (FileObject file, String type) -> {
            if (type.equals(ClassPath.SOURCE)) {
                return ClassPathSupport.createClassPath(new FileObject[]{FileUtil.toFileObject(getDataDir())});
            }
            if (type.equals(ClassPath.COMPILE)) {
                return ClassPathSupport.createClassPath(new FileObject[0]);
            }
            if (type.equals(ClassPath.BOOT)) {
                return BootClassPathUtil.getBootClassPath();
            }
            if (type.equals(JavaClassPathConstants.MODULE_BOOT_PATH)) {
                return BootClassPathUtil.getModuleBootPath();
            }
            return null;
        };
        SourceLevelQueryImplementation slqi = file -> "21";
        SharedClassObject loader = JavaDataLoader.findObject(JavaDataLoader.class, true);
        SourceUtilsTestUtil.prepareTest(new String[]{"org/netbeans/modules/java/source/resources/layer.xml",
                "org/netbeans/modules/java/source/base/layer.xml"}, new Object[]{loader, cpp, slqi});
        JEditorPane.registerEditorKitForContentType("text/x-java", "org.netbeans.modules.editor.java.JavaKit");
        File cacheFolder = new File(getWorkDir(), "var/cache/index");
        cacheFolder.mkdirs();
        IndexUtil.setCacheFolder(cacheFolder);
        Preferences preferences = MimeLookup.getLookup(JavaTokenId.language().mimeType()).lookup(Preferences.class);
        preferences.clear();
        preferences.flush();
    }

    private static final String X_SOURCE =
            """
            package t;

            public class X {
                enum Dim { H1, H2 }

                Dim dim = Dim.H1;

                public int size() {
                    return switch (dim) {
                        case H1 -> 1;
                        default -> 0;
                    };
                }

                public void render() {
                    Dim d = labelFor(switch (dim) {
                        case H1 -> Dim.H2;
                        default -> Dim.H1;
                    });
                }

                public Dim labelFor(Dim d) {
                    return d;
                }

                public int kind(Object o) {
                    return switch (o) {
                        case Integer i -> i;
                        default -> -1;
                    };
                }

                public int classify(Object o, int base) {
                    return switch (o) {
                        case String _ -> base;
                        default -> {
                            yield base + 1;
                        }
                    };
                }
            }
            """;

    private static final String Y_SOURCE =
            """
            package t;

            public class Y {
                static class Comp {
                    int dim;
                    int weight;
                }

                java.util.List<Comp> some_list;

                void f() {
                    for (Comp comp : some_list) {
                        comp.weight = switch (comp.dim) {
                            default -> 1;
                        };
                    }
                }
            }
            """;

    private static final String G_SOURCE =
            """
            package t;

            public class G {
                int n = 1;

                public int g(Object o) {
                    return switch (o) {
                        case String s when n > 1 -> s.length();
                        default -> -1;
                    };
                }
            }
            """;

    private static final String I_SOURCE =
            """
            package t;

            class Bound1 {
            }
            interface I1 {
                void x();
            }
            class Holder extends Bound1 implements I1 {
                void m(Object o) {
                    Bound1 b = (Bound1 & I1) o;
                }
            }
            """;

    /**
     * #9376 repro: a loop variable referenced from a switch expression in the
     * loop body - the diff used to abort with AssertionError on the
     * SWITCH_EXPRESSION node.
     */
    public void testRenameLoopVariableWithSwitchExpressionInBody() throws Exception {
        File file = writeSource("Y.java", Y_SOURCE);
        renameIn(file, "comp", "entry");
        assertEquals(Y_SOURCE.replace("comp", "entry"), TestUtilities.copyFileToString(file));
    }

    /**
     * #9376: a field referenced from switch expressions in several methods.
     */
    public void testRenameInSwitchExpression() throws Exception {
        File file = writeSource("X.java", X_SOURCE);
        renameIn(file, "dim", "dimension");
        String content = X_SOURCE
                .replace("Dim dim = Dim.H1;", "Dim dimension = Dim.H1;")
                .replace("switch (dim)", "switch (dimension)");
        assertEquals(content, TestUtilities.copyFileToString(file));
    }

    /**
     * A pattern variable of a pattern case label and its usage in the rule body.
     */
    public void testRenamePatternVariableInSwitchExpression() throws Exception {
        File file = writeSource("X.java", X_SOURCE);
        renameIn(file, "i", "j");
        assertEquals(X_SOURCE.replace("case Integer i -> i;", "case Integer j -> j;"),
                TestUtilities.copyFileToString(file));
    }

    /**
     * A parameter used in a case label expression and in a yield statement of
     * a block case label.
     */
    public void testRenameInSwitchExpressionWithYield() throws Exception {
        File file = writeSource("X.java", X_SOURCE);
        renameIn(file, "base", "off");
        assertEquals(X_SOURCE.replace("base", "off"), TestUtilities.copyFileToString(file));
    }

    /**
     * A field referenced from a {@code when} guard of a pattern case:
     * matchCase must not consider the case unchanged just because labels and
     * statements match - otherwise the rename inside the guard is silently
     * dropped.
     */
    public void testRenameInCaseGuard() throws Exception {
        File file = writeSource("G.java", G_SOURCE);
        renameIn(file, "n", "count");
        String content = G_SOURCE
                .replace("int n = 1", "int count = 1")
                .replace("when n >", "when count >");
        assertEquals(content, TestUtilities.copyFileToString(file));
    }

    /**
     * A class that is a bound of an intersection-type cast: the intersection
     * node starts at its '(' (the parser builds it via F.at(lpPos).
     * TypeIntersection(...)), so the diff must copy the opening paren up to
     * the first bound instead of starting at the first bound and silently
     * dropping the '('.
     */
    public void testRenameInIntersectionTypeCast() throws Exception {
        File file = writeSource("I.java", I_SOURCE);
        renameIn(file, "Bound1", "Bound2");
        assertEquals(I_SOURCE.replace("Bound1", "Bound2"), TestUtilities.copyFileToString(file));
    }

    private File writeSource(String fileName, String source) throws Exception {
        File file = new File(getWorkDir(), fileName);
        TestUtilities.copyStringToFile(file, source);
        return file;
    }

    /**
     * Renames all usages of the given declaration name the way the rename
     * refactoring does - collects the matching declaration(s) and identifiers
     * in one scan, then rewrites each of them with
     * {@link TreeMaker#setLabel} - and commits the modification, the same way
     * the refactoring saves the file.
     */
    private void renameIn(File file, String oldName, String newName) throws Exception {
        Task<WorkingCopy> task = wc -> {
            wc.toPhase(Phase.RESOLVED);
            List<Tree> renamed = new ArrayList<>();
            new ErrorAwareTreeScanner<Void, Void>() {

                @Override
                public Void visitClass(ClassTree node, Void p) {
                    if (node.getSimpleName().contentEquals(oldName)) {
                        renamed.add(node);
                    }
                    return super.visitClass(node, p);
                }

                @Override
                public Void visitVariable(VariableTree node, Void p) {
                    if (node.getName().contentEquals(oldName)) {
                        renamed.add(node);
                    }
                    return super.visitVariable(node, p);
                }

                @Override
                public Void visitIdentifier(IdentifierTree node, Void p) {
                    if (node.getName().contentEquals(oldName)) {
                        renamed.add(node);
                    }
                    return super.visitIdentifier(node, p);
                }
            }.scan(wc.getCompilationUnit(), null);
            TreeMaker make = wc.getTreeMaker();
            for (Tree tree : renamed) {
                wc.rewrite(tree, make.setLabel(tree, newName));
            }
        };
        JavaSource.forFileObject(FileUtil.toFileObject(file)).runModificationTask(task).commit();
    }
}
