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
package org.netbeans.modules.ide.ergonomics;

import java.io.File;

/**
 * The clusters that ergonomics leaves on from the start: the IDE's base, and
 * the agentic cluster, whose modules need no more than it.
 */
final class BaseClusters {

    /** The names of their folders, for {@code enableModules}. */
    static final String PATTERN = "(ide|agentic)[0-9]*"; // NOI18N
    private static final String AGENTIC = "agentic[0-9]*"; // NOI18N

    private BaseClusters() {
    }

    /** Whether the folder is the agentic cluster. */
    static boolean isAgenticCluster(File cluster) {
        return cluster != null && cluster.getName().matches(AGENTIC);
    }

    /** Whether the module jar, {@code <cluster>/modules/<jar>}, is one of the agentic cluster. */
    static boolean isAgenticModule(File jar) {
        File modules = jar.getParentFile();
        return modules != null && isAgenticCluster(modules.getParentFile());
    }
}
