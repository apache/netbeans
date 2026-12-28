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
package org.netbeans.modules.autoupdate.services;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.netbeans.Module;
import org.netbeans.ModuleManager;
import org.netbeans.core.startup.Main;
import org.netbeans.junit.NbTestCase;
import org.openide.modules.ModuleInfo;
import org.openide.util.Lookup;

/**
 * A module that requires another OS provides its tokens, yet it has no update
 * unit, so it is not one of the installed providers: like the JavaFX libraries
 * of the other platforms, which made uninstalling fail with an AssertionError.
 */
public class ProviderForAnotherOsTest extends NbTestCase {

    private static final String TOKEN = "org.netbeans.test.provider.token";

    public ProviderForAnotherOsTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        clearWorkDir();
        System.setProperty("netbeans.user", getWorkDirPath());
        Lookup.getDefault().lookup(ModuleInfo.class);
    }

    public void testAModuleForAnotherOsLeavesTheModulesNeedingItsTokenAlone() throws Exception {
        String otherOs = org.openide.util.Utilities.isWindows() ? "Unix" : "Windows";
        ModuleManager mgr = Main.getModuleSystem().getManager();
        Module needing;
        Module here;
        Module alien;
        mgr.mutexPrivileged().enterWriteAccess();
        try {
            needing = mgr.create(jar("needing", "OpenIDE-Module-Needs", TOKEN), null, false, false, false);
            here = mgr.create(jar("here", "OpenIDE-Module-Provides", TOKEN), null, false, true, false);
            alien = mgr.create(jar("alien", "OpenIDE-Module-Provides", TOKEN,
                    "OpenIDE-Module-Requires", "org.openide.modules.os." + otherOs), null, false, true, false);
        } finally {
            mgr.mutexPrivileged().exitWriteAccess();
        }
        UpdateManagerImpl.getInstance().clearCache();
        assertEquals("only the module for this OS is an installed provider",
                Set.of(here), Set.copyOf(UpdateManagerImpl.getInstance().getInstalledProviders(TOKEN)));

        assertEquals("the module for this OS still provides the token",
                Set.of(), Utilities.findDependingModules(alien, mgr, null));
        assertEquals("without the module for this OS, nothing else that can run provides it",
                Set.of(needing), Utilities.findDependingModules(here, mgr, null));
    }

    /** A module jar with these attributes, in pairs of name and value. */
    private File jar(String name, String... attributes) throws IOException {
        Manifest manifest = new Manifest();
        Attributes main = manifest.getMainAttributes();
        main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        main.putValue("OpenIDE-Module", "org.netbeans.test.provider." + name);
        main.putValue("OpenIDE-Module-Specification-Version", "1.0");
        for (int i = 0; i < attributes.length; i += 2) {
            main.putValue(attributes[i], attributes[i + 1]);
        }
        File jar = new File(getWorkDir(), name + ".jar");
        try (OutputStream out = new FileOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
            // the manifest is all a module needs
        }
        return jar;
    }
}
