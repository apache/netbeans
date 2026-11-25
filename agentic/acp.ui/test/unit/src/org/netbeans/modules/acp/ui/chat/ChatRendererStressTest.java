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
package org.netbeans.modules.acp.ui.chat;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Random;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JEditorPane;
import javax.swing.SwingUtilities;
import javax.swing.text.View;
import junit.framework.TestCase;
import org.netbeans.modules.acp.api.AcpPlanEntry;
import org.netbeans.modules.acp.api.AcpToolCall;

/**
 * Replays random chat sessions into a laid-out chat pane and checks that every
 * update keeps the document and its views consistent, so the pane, and with it
 * the whole window, can still be painted.
 */
public class ChatRendererStressTest extends TestCase {

    public void testRandomSessionKeepsViewTreeIntact() throws Exception {
        Logger log = Logger.getLogger(ChatRenderer.class.getName());
        StringBuilder failures = new StringBuilder();
        Handler h = new Handler() {
            @Override public void publish(LogRecord r) {
                if (r.getThrown() != null && failures.length() == 0) {
                    java.io.StringWriter sw = new java.io.StringWriter();
                    r.getThrown().printStackTrace(new java.io.PrintWriter(sw));
                    failures.append(sw);
                }
            }
            @Override public void flush() {}
            @Override public void close() {}
        };
        log.addHandler(h);
        log.setLevel(Level.FINE);
        try {
            for (long seed = 0; seed < 40 && failures.length() == 0; seed++) {
                long s = seed;
                SwingUtilities.invokeAndWait(() -> run(new Random(s), failures, s));
            }
        } finally {
            log.removeHandler(h);
        }
        assertEquals("", failures.toString());
    }

    private static void run(Random r, StringBuilder failures, long seed) {
        ChatRenderer renderer = new ChatRenderer();
        renderer.setSize(500, 400);
        JEditorPane pane = (JEditorPane) renderer.getViewport().getView();
        BufferedImage img = new BufferedImage(500, 400, BufferedImage.TYPE_INT_ARGB);
        int tools = 0;
        for (int step = 0; step < 300 && failures.length() == 0; step++) {
            switch (r.nextInt(8)) {
                case 0 -> renderer.appendUserMessage("question " + step);
                case 1, 2 -> renderer.appendAgentChunk(r.nextBoolean()
                        ? "text " + step + " " : "\n\n- item `code` **bold**\n\n```java\nint a;\n```\n");
                case 3 -> renderer.appendThoughtChunk("thinking " + step);
                case 4 -> {
                    String id = "t" + (tools++);
                    renderer.appendToolCall(new AcpToolCall.Builder(id).title("Read F" + step + ".java")
                            .kind("read").status("pending").build());
                }
                case 5 -> {
                    if (tools > 0) {
                        String id = "t" + r.nextInt(tools);
                        AcpToolCall.Builder b = new AcpToolCall.Builder(id).title("Edit G" + step + ".java")
                                .kind("edit").status(r.nextBoolean() ? "in_progress" : "completed");
                        if (r.nextBoolean()) {
                            b.diffs(List.of(new AcpToolCall.DiffContent("/p/G.java", "a\nb", "a\nc")));
                        }
                        if (r.nextBoolean()) {
                            b.locations(List.of(new AcpToolCall.Location("/p/G.java", 3)));
                        }
                        renderer.appendToolCall(b.build());
                    }
                }
                case 6 -> renderer.appendPlan(List.of(new AcpPlanEntry("step " + step, "pending")));
                default -> renderer.finishAgentMessage();
            }
            if (r.nextInt(3) == 0) {
                renderer.flushMessageBuffers();
                renderer.renderChatDisplay();
                pane.setSize(480, Math.max(400, pane.getPreferredSize().height));
                Graphics2D g = img.createGraphics();
                try {
                    pane.paint(g);
                } catch (RuntimeException ex) {
                    failures.append("seed ").append(seed).append(" step ").append(step).append(": ").append(ex);
                } finally {
                    g.dispose();
                }
                String hole = findNullChild(pane.getUI().getRootView(pane), "root");
                if (hole != null && failures.length() == 0) {
                    failures.append("seed ").append(seed).append(" step ").append(step).append(": null view at ").append(hole);
                }
            }
        }
        renderer.disconnect();
    }

    private static String findNullChild(View v, String path) {
        for (int i = 0; i < v.getViewCount(); i++) {
            View c = v.getView(i);
            if (c == null) {
                return path + "[" + i + "]";
            }
            String p = findNullChild(c, path + "/" + c.getClass().getSimpleName());
            if (p != null) {
                return p;
            }
        }
        return null;
    }
}
