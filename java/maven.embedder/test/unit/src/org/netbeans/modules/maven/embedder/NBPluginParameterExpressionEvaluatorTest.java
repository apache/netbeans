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

package org.netbeans.modules.maven.embedder;

import java.io.File;
import java.util.Collections;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.path.DefaultPathTranslator;
import org.apache.maven.settings.Settings;
import org.netbeans.junit.NbTestCase;

public class NBPluginParameterExpressionEvaluatorTest extends NbTestCase {

    private File basedir;
    private NBPluginParameterExpressionEvaluator evaluator;

    public NBPluginParameterExpressionEvaluatorTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        basedir = new File(getWorkDir(), "my proj");
        MavenProject project = new MavenProject();
        project.setFile(new File(basedir, "pom.xml"));
        evaluator = new NBPluginParameterExpressionEvaluator(
                project, new Settings(), Collections.emptyMap(), Collections.emptyMap());
    }

    /**
     * Compares with the deprecated maven-compat DefaultPathTranslator that
     * alignToBaseDirectory used before; drop the reference once the embedded
     * Maven no longer ships maven-compat.
     */
    @SuppressWarnings("deprecation")
    public void testAlignToBaseDirectoryMatchesDefaultPathTranslator() throws Exception {
        String[] paths = {
            "src/main/java",
            "target/../pom.xml",
            "./a/./b",
            ".",
            "..",
            "../sibling/x",
            "dir with space/x",
            "zażółć/ü",
            "a//b",
            "a/b/",
            new File(getWorkDir(), "abs/x").getAbsolutePath(),
            File.separator + "rooted",
        };
        DefaultPathTranslator translator = new DefaultPathTranslator();
        for (String path : paths) {
            File expected = new File(translator.alignToBaseDirectory(path, basedir));
            assertEquals(path, expected, evaluator.alignToBaseDirectory(new File(path)));
        }
    }

    public void testAlignToBaseDirectoryResolvesRelativePaths() throws Exception {
        assertEquals(new File(basedir, "src/main/java").getAbsoluteFile(),
                evaluator.alignToBaseDirectory(new File("src/main/java")));
        assertEquals(new File(basedir, "pom.xml").getAbsoluteFile(),
                evaluator.alignToBaseDirectory(new File("target/../pom.xml")));
        assertEquals(basedir.getParentFile().getAbsoluteFile(),
                evaluator.alignToBaseDirectory(new File("..")));
        File absolute = new File(getWorkDir(), "abs/x").getAbsoluteFile();
        assertEquals(absolute, evaluator.alignToBaseDirectory(absolute));
        assertNull(evaluator.alignToBaseDirectory(null));
    }

    /**
     * DefaultPathTranslator stripped a leading ${basedir} token itself; the
     * evaluator resolves those expressions before a path is aligned, so the
     * result of evaluate-then-align is unchanged.
     */
    public void testBasedirExpressionsAreResolvedBeforeAligning() throws Exception {
        for (String expression : new String[] {"${basedir}", "${basedir}/x", "${project.basedir}/x"}) {
            Object value = evaluator.evaluate(expression);
            File aligned = evaluator.alignToBaseDirectory(new File(String.valueOf(value)));
            String suffix = expression.endsWith("/x") ? "x" : ".";
            assertEquals(expression,
                    new File(new File(basedir, suffix).toURI().normalize()).getAbsoluteFile(), aligned);
        }
    }
}
