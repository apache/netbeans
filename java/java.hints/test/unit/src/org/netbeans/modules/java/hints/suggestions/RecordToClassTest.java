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
package org.netbeans.modules.java.hints.suggestions;

import java.lang.reflect.Field;
import org.junit.Test;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.java.hints.test.api.HintTest;

/**
 * @author mbien
 */
public class RecordToClassTest extends NbTestCase {

    public RecordToClassTest(String name) {
        super(name);
    }

    // the generated hashCode() uses random prime numbers,
    // pin them to get a deterministic output
    private static void pinHashCodePrimes() throws Exception {
        Field f = Class.forName("org.netbeans.modules.java.editor.codegen.EqualsHashCodeGenerator", //NOI18N
                true, RecordToClassTest.class.getClassLoader()).getDeclaredField("randomNumber"); //NOI18N
        f.setAccessible(true);
        f.set(null, 1);
    }

    @Test
    public void testConvertRecordToClass() throws Exception {
        HintTest.create()
                .input( """
                        package test;
                        public record Test(int a, String b) {
                            public static final int K = 1;
                            public int getA() {
                                return a;
                            }
                        }
                        """)
                .sourceLevel("16")
                .preference(RecordToClass.OPTION_GENERATE_OBJECT_METHODS, false)
                .run(RecordToClass.class)
                .findWarning("1:14-1:18:hint:Record Test can be converted to a class")
                .applyFix("Convert record Test to a class")
                .assertCompilable()
                .assertOutput(
                        """
                        package test;
                        public final class Test {

                            private final int a;
                            private final String b;

                            public Test(int a, String b) {
                                this.a = a;
                                this.b = b;
                            }
                            public static final int K = 1;
                            public int getA() {
                                return a;
                            }
                        }
                        """);
    }

    @Test
    public void testConvertRecordToClassWithConstructor() throws Exception {
        HintTest.create()
                .input( """
                        package test;
                        public record Test(int a, String b) {
                            public Test(int a, String b) {
                                this.a = a;
                                this.b = b;
                            }
                        }
                        """)
                .sourceLevel("16")
                .preference(RecordToClass.OPTION_GENERATE_OBJECT_METHODS, false)
                .run(RecordToClass.class)
                .findWarning("1:14-1:18:hint:Record Test can be converted to a class")
                .applyFix("Convert record Test to a class")
                .assertCompilable()
                .assertOutput(
                        """
                        package test;
                        public final class Test {

                            private final int a;
                            private final String b;
                            public Test(int a, String b) {
                                this.a = a;
                                this.b = b;
                            }
                        }
                        """);
    }

    @Test
    public void testConvertRecordToClassNoBody() throws Exception {
        HintTest.create()
                .input( """
                        package test;
                        public record Test(int a) {}
                        """)
                .sourceLevel("16")
                .preference(RecordToClass.OPTION_GENERATE_OBJECT_METHODS, false)
                .run(RecordToClass.class)
                .findWarning("1:14-1:18:hint:Record Test can be converted to a class")
                .applyFix("Convert record Test to a class")
                .assertCompilable()
                .assertOutput(
                        """
                        package test;
                        public final class Test {

                            private final int a;
                            public Test(int a) {
                                this.a = a;
                            }
                        }
                        """);
    }

    @Test
    public void testObjectMethodsGenerated() throws Exception {
        pinHashCodePrimes();
        HintTest.create()
                .input( """
                        package test;
                        public record Test(int a, String b) {}
                        """)
                .sourceLevel("16")
                .run(RecordToClass.class)
                .findWarning("1:14-1:18:hint:Record Test can be converted to a class")
                .applyFix("Convert record Test to a class")
                .assertCompilable()
                .assertOutput(
                        """
                        package test;

                        import java.util.Objects;

                        public final class Test {

                            private final int a;
                            private final String b;
                            public Test(int a, String b) {
                                this.a = a;
                                this.b = b;
                            }
                            @Override
                            public int hashCode() {
                                int hash = 1;
                                hash = 1 * hash + this.a;
                                hash = 1 * hash + Objects.hashCode(this.b);
                                return hash;
                            }
                            @Override
                            public boolean equals(Object obj) {
                                if (this == obj) {
                                    return true;
                                }
                                if (obj == null) {
                                    return false;
                                }
                                if (getClass() != obj.getClass()) {
                                    return false;
                                }
                                final Test other = (Test) obj;
                                if (this.a != other.a) {
                                    return false;
                                }
                                return Objects.equals(this.b, other.b);
                            }
                            @Override
                            public String toString() {
                                return "Test{" + "a=" + a + ", b=" + b + '}';
                            }
                        }
                        """);
    }

    @Test
    public void testObjectMethodsGeneratedKeepsDeclared() throws Exception {
        pinHashCodePrimes();
        HintTest.create()
                .input( """
                        package test;
                        public record Test(int a, String b) {
                            public String toString() {
                                return "custom";
                            }
                        }
                        """)
                .sourceLevel("16")
                .run(RecordToClass.class)
                .findWarning("1:14-1:18:hint:Record Test can be converted to a class")
                .applyFix("Convert record Test to a class")
                .assertCompilable()
                .assertOutput(
                        """
                        package test;

                        import java.util.Objects;

                        public final class Test {

                            private final int a;
                            private final String b;
                            public Test(int a, String b) {
                                this.a = a;
                                this.b = b;
                            }
                            public String toString() {
                                return "custom";
                            }
                            @Override
                            public int hashCode() {
                                int hash = 1;
                                hash = 1 * hash + this.a;
                                hash = 1 * hash + Objects.hashCode(this.b);
                                return hash;
                            }
                            @Override
                            public boolean equals(Object obj) {
                                if (this == obj) {
                                    return true;
                                }
                                if (obj == null) {
                                    return false;
                                }
                                if (getClass() != obj.getClass()) {
                                    return false;
                                }
                                final Test other = (Test) obj;
                                if (this.a != other.a) {
                                    return false;
                                }
                                return Objects.equals(this.b, other.b);
                            }
                        }
                        """);
    }

    @Test
    public void testNoHintForClass() throws Exception {
        HintTest.create()
                .input( """
                        package test;
                        public final class Test {
                            private int a;
                        }
                        """)
                .sourceLevel("16")
                .run(RecordToClass.class)
                .assertWarnings();
    }
}

