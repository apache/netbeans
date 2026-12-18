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
package org.netbeans.modules.j2ee.jpa.model;

import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.j2ee.persistence.dd.common.Persistence;

public class JPAHelperTest extends NbTestCase {

    public JPAHelperTest(String name) {
        super(name);
    }

    public void testIsAtLeast() {
        assertTrue(JPAHelper.isAtLeast(Persistence.VERSION_3_2, Persistence.VERSION_3_2));
        assertTrue(JPAHelper.isAtLeast("3.2", "3.1"));
        assertTrue(JPAHelper.isAtLeast("3.10", "3.2"));
        assertTrue(JPAHelper.isAtLeast(" 3.2 ", "3.2"));
        assertTrue(JPAHelper.isAtLeast("3.2", "3"));
        assertFalse(JPAHelper.isAtLeast("3.1", "3.2"));
        assertFalse(JPAHelper.isAtLeast("2.2", "3.0"));
        assertFalse(JPAHelper.isAtLeast(null, "3.2"));
        assertFalse(JPAHelper.isAtLeast("abc", "3.2"));
    }

    public void testEffectiveVersion() {
        assertEquals("3.1", JPAHelper.getEffectiveJPAVersion("3.2", "3.1"));
        assertEquals("3.1", JPAHelper.getEffectiveJPAVersion("3.1", "3.2"));
        assertEquals("2.2", JPAHelper.getEffectiveJPAVersion("2.2", null));
        assertEquals("3.0", JPAHelper.getEffectiveJPAVersion(null, "3.0"));
        assertNull(JPAHelper.getEffectiveJPAVersion(null, null));
    }
}
