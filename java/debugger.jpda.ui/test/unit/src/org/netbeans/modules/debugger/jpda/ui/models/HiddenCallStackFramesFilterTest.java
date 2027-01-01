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
package org.netbeans.modules.debugger.jpda.ui.models;

import com.sun.jdi.AbsentInformationException;
import java.util.List;
import org.netbeans.api.debugger.jpda.CallStackFrame;
import org.netbeans.api.debugger.jpda.JPDAThread;
import org.netbeans.api.debugger.jpda.LocalVariable;
import org.netbeans.api.debugger.jpda.MonitorInfo;
import org.netbeans.api.debugger.jpda.This;
import org.netbeans.junit.NbTestCase;
import org.netbeans.spi.debugger.jpda.EditorContext;

/**
 * Tests the "clean" stack view frame filter of the Debugging View.
 */
public final class HiddenCallStackFramesFilterTest extends NbTestCase {

    public HiddenCallStackFramesFilterTest(String name) {
        super(name);
    }

    public void testHiddenClassFramesHidden() {
        assertTrue(isHidden("Foo$$Lambda/0x0000000800c00c40", -1));
        assertTrue(isHidden("java.lang.invoke.LambdaForm$MH/0x000000002f041800", -1));
        assertTrue(isHidden("java.lang.invoke.LambdaForm$DMH/0x000000002f040800", -1));
    }

    public void testLambdaTrampolinesHidden() {
        // JDK 15+ trampolines are hidden classes (covered by /0x as well)
        assertTrue(isHidden("com.example.Foo$$Lambda/0x0000000800c00c40", -1));
        // pre-JDK-15 trampolines are plain generated classes without /0x
        assertTrue(isHidden("com.example.Foo$$Lambda$1", -1));
    }

    public void testInvokeDispatchHoldersHidden() {
        assertTrue(isHidden("java.lang.invoke.Invokers$Holder", -1));
        assertTrue(isHidden("java.lang.invoke.DirectMethodHandle$Holder", -1));
    }

    public void testInvokePublicApiKept() {
        // public API with real source lines stays visible
        assertFalse(isHidden("java.lang.invoke.MethodHandle", 484));
        assertFalse(isHidden("java.lang.invoke.LambdaForm", 123));
    }

    public void testUserAndJdkFramesKept() {
        assertFalse(isHidden("com.example.Foo", 10));
        assertFalse(isHidden("java.lang.reflect.Method", 583));
        assertFalse(isHidden("jdk.internal.reflect.DirectMethodHandleAccessor", 154));
        // a no-source-line frame outside the dispatch plumbing (native,
        // FFM, compiled code) is not hidden
        assertFalse(isHidden("com.example.Foo", -1));
    }

    private static boolean isHidden(String className, int lineNumber) {
        return HiddenCallStackFramesFilter.isJvmInternalFrame(
                className, new MockFrame(className, lineNumber));
    }

    private static final class MockFrame implements CallStackFrame {
        private final String className;
        private final int lineNumber;

        MockFrame(String className, int lineNumber) {
            this.className = className;
            this.lineNumber = lineNumber;
        }

        @Override
        public int getLineNumber(String struts) {
            return lineNumber;
        }

        @Override
        public int getFrameDepth() {
            throw new UnsupportedOperationException();
        }

        @Override
        public EditorContext.Operation getCurrentOperation(String struts) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getMethodName() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getClassName() {
            return className;
        }

        @Override
        public String getDefaultStratum() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<String> getAvailableStrata() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getSourceName(String struts) throws AbsentInformationException {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getSourcePath(String stratum) throws AbsentInformationException {
            throw new UnsupportedOperationException();
        }

        @Override
        public LocalVariable[] getLocalVariables() throws AbsentInformationException {
            throw new UnsupportedOperationException();
        }

        @Override
        public This getThisVariable() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void makeCurrent() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isObsolete() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void popFrame() {
            throw new UnsupportedOperationException();
        }

        @Override
        public JPDAThread getThread() {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<MonitorInfo> getOwnedMonitors() {
            throw new UnsupportedOperationException();
        }
    }
}
