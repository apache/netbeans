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
package org.netbeans.modules.j2ee.jpa.verification;

import java.net.URL;
import org.netbeans.modules.java.hints.test.api.HintTest;
import org.openide.filesystems.FileUtil;

/**
 * Helpers for JPA hint tests.
 */
public final class JPAHintTestUtils {

    private JPAHintTestUtils() {
    }

    /**
     * @return root of the javax.persistence 2.2 API jar on the test classpath
     */
    public static URL javaxPersistenceRoot() {
        return FileUtil.getArchiveRoot(
                javax.persistence.Entity.class.getProtectionDomain().getCodeSource().getLocation());
    }

    /**
     * @return a {@link HintTest} with the javax.persistence 2.2 API on its compile classpath
     */
    public static HintTest create() throws Exception {
        return HintTest.create().classpath(javaxPersistenceRoot());
    }
}
