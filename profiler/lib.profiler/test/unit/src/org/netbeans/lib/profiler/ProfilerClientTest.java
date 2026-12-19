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

package org.netbeans.lib.profiler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import junit.framework.TestCase;
import org.netbeans.lib.profiler.client.AppStatusHandler;
import org.netbeans.lib.profiler.global.ProfilingSessionStatus;
import org.netbeans.lib.profiler.wireprotocol.Command;

public class ProfilerClientTest extends TestCase {

    public void testGetSocketInputStreamReturnsActiveStream() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ObjectOutputStream output = new ObjectOutputStream(bytes);
        output.writeObject("payload");
        output.flush();
        ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        ProfilerClient client = new ProfilerClient(
                new ProfilerEngineSettings(),
                new ProfilingSessionStatus(),
                new NoOpAppStatusHandler(),
                new NoOpServerCommandHandler(),
                input);

        assertNotNull(client.getSocketInputStream());
        assertEquals("payload", client.getSocketInputStream().readObject());
    }

    private static final class NoOpServerCommandHandler implements AppStatusHandler.ServerCommandHandler {
        @Override
        public void handleServerCommand(Command cmd) {
        }
    }

    private static final class NoOpAppStatusHandler implements AppStatusHandler {
        @Override
        public AsyncDialog getAsyncDialogInstance(String message, boolean showProgress, Runnable cancelHandler) {
            return new AsyncDialog() {
                @Override
                public void close() {
                }

                @Override
                public void display() {
                }
            };
        }

        @Override public void displayError(String msg) {}
        @Override public void displayErrorAndWaitForConfirm(String msg) {}
        @Override public void displayErrorWithDetailsAndWaitForConfirm(String shortMsg, String detailsMsg) {}
        @Override public void displayNotification(String msg) {}
        @Override public void displayNotificationAndWaitForConfirm(String msg) {}
        @Override public void displayNotificationWithDetailsAndWaitForConfirm(String shortMsg, String detailsMsg) {}
        @Override public void displayWarning(String msg) {}
        @Override public void displayWarningAndWaitForConfirm(String msg) {}
        @Override public void resultsAvailable() {}
        @Override public void takeSnapshot() {}
        @Override public boolean confirmWaitForConnectionReply() { return false; }
        @Override public void handleShutdown() {}
        @Override public void pauseLiveUpdates() {}
        @Override public void resumeLiveUpdates() {}
    }
}
