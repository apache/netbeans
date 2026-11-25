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
package org.netbeans.modules.acp.ui;

import java.awt.Window;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/**
 * Asks the user on behalf of an agent: a modal dialog on the event thread,
 * for a request that arrives on the agent's thread and waits for the answer.
 */
public final class AcpDialogs {

    private static final Logger LOG = Logger.getLogger(AcpDialogs.class.getName());
    /** How often a waiting agent thread checks that its request still needs an answer. */
    static long pollMillis = 500;

    private AcpDialogs() {
    }

    /**
     * Shows a dialog on the event thread and waits for its answer. Called off
     * the event thread, the caller is released with {@code unanswered}, and
     * the dialog closed, once {@code ended} says that the request no longer
     * needs an answer, as when the agent went away, or when the caller is
     * interrupted.
     *
     * @param dialog     shows the dialog and returns the answer; it passes the
     *                   dialog's content to its argument before showing it, so
     *                   that the dialog can be closed
     * @param ended      whether the request no longer needs an answer
     * @param unanswered the answer when the dialog fails, is closed, or the
     *                   request ends
     */
    public static <T> T ask(Function<Consumer<JComponent>, T> dialog, BooleanSupplier ended, T unanswered) {
        if (SwingUtilities.isEventDispatchThread()) {
            return dialog.apply(content -> { });
        }
        AtomicReference<JComponent> shown = new AtomicReference<>();
        CompletableFuture<T> answer = new CompletableFuture<>();
        SwingUtilities.invokeLater(() -> {
            try {
                answer.complete(ended.getAsBoolean() ? unanswered : dialog.apply(shown::set));
            } catch (RuntimeException ex) {
                LOG.log(Level.WARNING, "Agent dialog failed", ex);
                answer.complete(unanswered);
            }
        });
        while (true) {
            try {
                return answer.get(pollMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                if (ended.getAsBoolean()) {
                    close(shown);
                    return unanswered;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                close(shown);
                return unanswered;
            } catch (ExecutionException ex) {
                return unanswered;
            }
        }
    }

    /** Closes the dialog showing the content, if it is still open: the user's answer is no longer wanted. */
    private static void close(AtomicReference<JComponent> shown) {
        SwingUtilities.invokeLater(() -> {
            JComponent content = shown.get();
            Window window = content != null ? SwingUtilities.getWindowAncestor(content) : null;
            if (window != null) {
                window.dispose();
            }
        });
    }
}
