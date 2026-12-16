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

import org.netbeans.modules.java.source.parsing.JavacParser;

public class JavaCompletionTask116FeaturesTest extends CompletionTestBase {

    private static final String SOURCE_LEVEL = "16"; //NOI18N

    public JavaCompletionTask116FeaturesTest(String testName) {
        super(testName);
    }

    public void testInstanceofPatternCompletion_1() throws Exception {
        performTest("InstanceofPattern", 907, null, "stringVarName.pass", SOURCE_LEVEL);
    }

    public void testInstanceofPatternCompletion_2() throws Exception {
        performTest("InstanceofPattern", 908, " ", "empty.pass", SOURCE_LEVEL);
    }

    public void testInstanceofPatternCompletion_3() throws Exception {
        performTest("InstanceofPattern", 926, null, "stringContent.pass", SOURCE_LEVEL);
    }

    public void testBeforeLeftRecordBraces() throws Exception {
        performTest("Records", 896, null, "implementsKeyword.pass", SOURCE_LEVEL);
    }

    public void testBeforeRecParamsLeftParen() throws Exception {
        performTest("Records", 892, null, "empty.pass", SOURCE_LEVEL);
    }

    public void testAfterTypeParamInRecParam() throws Exception {
        performTest("Records", 890, null, "extendsKeyword.pass", SOURCE_LEVEL);
    }

    public void testInsideRecAfterStaticKeyWord() throws Exception {
        performTest("Records", 918, "R", "typesRecordStaticMembersAndVars.pass", SOURCE_LEVEL);
    }

    public void testAnnotationInRecordParam() throws Exception {
        performTest("Records", 999, null, "override.pass", SOURCE_LEVEL);
    }

    public void testRecordKeywordInsideMethod() throws Exception {
        performTest("Records", 1014, "rec", "record.pass", SOURCE_LEVEL);
    }

    public void testRecordKeywordInsideClass() throws Exception {
        performTest("Records", 844, "rec", "record.pass", SOURCE_LEVEL);
    }

    public void testRecordKeywordInsideMethodIfPrefixDoesntMatch() throws Exception {
        performTest("Records", 1014, "someprefix", "empty.pass", SOURCE_LEVEL);
    }

    public void testRecordKeywordInsideClassIfPrefixDoesntMatch() throws Exception {
        performTest("Records", 844, "someprefix", "empty.pass", SOURCE_LEVEL);
    }

    public void testVariableNameSuggestion() throws Exception {
        performTest("Records", 1071, null, "recordVariableSuggestion.pass", SOURCE_LEVEL);
    }

    public void testRecordFirstComponentType() throws Exception {
        performTest("Records", 1036, "Str", "typesStartingStr.pass", SOURCE_LEVEL);
    }

    public void testRecordSecondComponentType() throws Exception {
        performTest("Records", 1036, "Exception a, Str", "typesStartingStr.pass", SOURCE_LEVEL);
    }

    public void testRecordThirdComponentType() throws Exception {
        performTest("Records", 1036, "Exception a, Exception b, Str", "typesStartingStr.pass", SOURCE_LEVEL);
    }

    public void testRecordThirdComponentAnnotation() throws Exception {
        performTest("Records", 1036, "Exception a, Exception b, @Dep", "deprecated.pass", SOURCE_LEVEL);
    }

    public void testRecordThirdComponentAnnotationThenType() throws Exception {
        performTest("Records", 1036, "Exception a, Exception b, @Deprecated Str", "typesStartingStr.pass", SOURCE_LEVEL);
    }

    /**
     * Record with no user written constructor: both the compact and the
     * canonical constructor generation items are offered.
     */
    public void testRecordConstructorGeneration() throws Exception {
        performTest("RecordConstructor", 81, "Example", "recordConstructor.pass", SOURCE_LEVEL);
    }

    /**
     * Empty prefix inside a record body: the constructor generation items are offered
     * (empty prefix matches the record name), but no getter/setter items are generated
     * for the record's (implicit, final) component fields.
     */
    public void testRecordConstructorGenerationEmptyPrefix() throws Exception {
        performTest("RecordConstructor", 81, null, "recordConstructorEmptyPrefix.pass", SOURCE_LEVEL);
    }

    /**
     * Record with an existing compact constructor: no constructor generation items.
     */
    public void testRecordCompactConstructorAlreadyExists() throws Exception {
        performTest("RecordConstructorCompactExisting", 116, "Example", "recordConstructorExisting.pass", SOURCE_LEVEL);
    }

    /**
     * Record with an existing canonical constructor: no constructor generation items.
     */
    public void testRecordCanonicalConstructorAlreadyExists() throws Exception {
        performTest("RecordConstructorCanonicalExisting", 181, "Example", "recordConstructorExisting.pass", SOURCE_LEVEL);
    }

    static {
        JavacParser.DISABLE_SOURCE_LEVEL_DOWNGRADE = true;
    }
}
