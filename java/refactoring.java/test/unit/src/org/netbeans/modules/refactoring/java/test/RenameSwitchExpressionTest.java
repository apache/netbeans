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

package org.netbeans.modules.refactoring.java.test;

import com.sun.source.tree.CompilationUnitTree;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import org.netbeans.api.java.source.CompilationController;
import org.netbeans.api.java.source.JavaSource;
import org.netbeans.api.java.source.TreePathHandle;
import org.netbeans.modules.refactoring.api.Problem;
import org.netbeans.modules.refactoring.api.RefactoringSession;
import org.netbeans.modules.refactoring.api.RenameRefactoring;
import org.netbeans.modules.refactoring.java.ui.JavaRenameProperties;
import org.openide.filesystems.FileObject;
import org.openide.util.lookup.Lookups;

/**
 * Renames in files containing switch expressions (and other modern
 * switch/pattern constructs). Regression test for
 * https://github.com/apache/netbeans/issues/9376 - the tree matcher of
 * CasualDiff did not know SWITCH_EXPRESSION & co., so the diff aborted
 * with {@code AssertionError: SWITCH_EXPRESSION ...JCSwitchExpression}.
 *
 * @author mbien
 */
public class RenameSwitchExpressionTest extends RefactoringTestBase {

    public RenameSwitchExpressionTest(String name) {
        super(name, "21");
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

    public void testRenameLoopVariableWithSwitchExpressionInBody() throws Exception { // #9376 repro
        writeFilesAndWaitForScan(src, new File("t/Y.java", Y_SOURCE));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/Y.java"), 167, "entry", props, true);
        verifyContent(src, new File("t/Y.java", Y_SOURCE.replace("comp", "entry")));
    }

    public void testRenameInSwitchExpression() throws Exception { // #9376
        writeFilesAndWaitForScan(src, new File("t/X.java", X_SOURCE));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/X.java"), 62, "dimension", props, true);
        verifyContent(src, new File("t/X.java",
                """
                package t;

                public class X {
                    enum Dim { H1, H2 }

                    Dim dimension = Dim.H1;

                    public int size() {
                        return switch (dimension) {
                            case H1 -> 1;
                            default -> 0;
                        };
                    }

                    public void render() {
                        Dim d = labelFor(switch (dimension) {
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
                """));
    }

    public void testRenamePatternVariableInSwitchExpression() throws Exception {
        writeFilesAndWaitForScan(src, new File("t/X.java", X_SOURCE));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/X.java"), 492, "j", props, true);
        String content = X_SOURCE
                .replace("case Integer i -> i;", "case Integer j -> j;");
        verifyContent(src, new File("t/X.java", content));
    }

    public void testRenameInSwitchExpressionWithYield() throws Exception {
        writeFilesAndWaitForScan(src, new File("t/X.java", X_SOURCE));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/X.java"), 583, "off", props, true);
        String content = X_SOURCE
                .replace("public int classify(Object o, int base) {", "public int classify(Object o, int off) {")
                .replace("case String _ -> base;", "case String _ -> off;")
                .replace("yield base + 1;", "yield off + 1;");
        verifyContent(src, new File("t/X.java", content));
    }

    /**
     * Renaming a variable referenced from a {@code when} guard of a pattern
     * case: matchCase must not consider the case unchanged just because
     * labels and statements match - otherwise the rename inside the guard
     * is silently dropped.
     */
    public void testRenameInCaseGuard() throws Exception {
        String gSource =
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
        writeFilesAndWaitForScan(src, new File("t/G.java", gSource));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/G.java"), 37, "count", props, true);
        String content = gSource
                .replace("int n = 1", "int count = 1")
                .replace("when n >", "when count >");
        verifyContent(src, new File("t/G.java", content));
    }

    /**
     * Renaming a class that is a bound of an intersection-type cast must keep
     * the cast's opening parenthesis: the intersection node starts at the '('
     * (the parser builds it via F.at(lpPos).TypeIntersection(...)), so the diff
     * must copy it up to the first bound instead of starting at the first bound
     * and silently dropping the '('.
     */
    public void testRenameInIntersectionTypeCast() throws Exception {
        String iSource =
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
        writeFilesAndWaitForScan(src, new File("t/I.java", iSource));
        JavaRenameProperties props = new JavaRenameProperties();
        performRename(src.getFileObject("t/I.java"), 18, "Bound2", props, true);
        verifyContent(src, new File("t/I.java", iSource.replace("Bound1", "Bound2")));
    }

    private void performRename(FileObject source, final int absPos, final String newname, final JavaRenameProperties props, final boolean searchInComments, Problem... expectedProblems) throws Exception {
        final RenameRefactoring[] r = new RenameRefactoring[1];
        JavaSource.forFileObject(source).runUserActionTask((CompilationController javac) -> {
            javac.toPhase(JavaSource.Phase.RESOLVED);
            CompilationUnitTree cut = javac.getCompilationUnit();
            
            com.sun.source.util.TreePath tp = javac.getTreeUtilities().pathFor(absPos);
            
            r[0] = new RenameRefactoring(Lookups.singleton(TreePathHandle.create(tp, javac)));
            r[0].setNewName(newname);
            r[0].setSearchInComments(searchInComments);
            if (props != null) {
                r[0].getContext().add(props);
            }
        }, true);

        RefactoringSession rs = RefactoringSession.create("Rename");
        List<Problem> problems = new LinkedList<>();

        addAllProblems(problems, r[0].preCheck());
        if (!problemIsFatal(problems)) {
            addAllProblems(problems, r[0].prepare(rs));
        }
        if (!problemIsFatal(problems)) {
            addAllProblems(problems, rs.doRefactoring(true));
        }

        assertProblems(Arrays.asList(expectedProblems), problems);
    }
}
