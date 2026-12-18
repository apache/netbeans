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

package org.netbeans.modules.bld.ui;

import java.util.List;
import org.netbeans.api.java.platform.JavaPlatform;
import org.netbeans.api.java.platform.Specification;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.bld.TestPlatforms;

/**
 * Tests for {@link BldJavaPanel#orderedPlatforms}: the default platform
 * first, then newest JDK version first, the display name as tie-breaker.
 *
 * @author mbien
 */
public class BldJavaPanelTest extends NbTestCase {

    public BldJavaPanelTest(String name) {
        super(name);
    }

    public void testOrdering() {
        List<JavaPlatform> platforms = List.of(
                platform("j21-b", "21"),
                platform("j17", "17"),
                platform("j25", "25"),
                platform("default", "17"),
                platform("j21-a", "21"),
                platform("no-version", null));
        List<String> names = BldJavaPanel.orderedPlatforms(platforms, "default").stream()
                .map(JavaPlatform::getDisplayName)
                .toList();
        assertEquals(
                List.of("default", "j25", "j21-a", "j21-b", "j17", "no-version"),
                names);
    }

    private TestPlatforms.TestPlatform platform(String name, String version) {
        Specification spec = version == null
                ? new Specification("JavaSE") //NOI18N
                : new Specification("JavaSE", Runtime.Version.parse(version)); //NOI18N
        return new TestPlatforms.TestPlatform(name, spec);
    }

}
