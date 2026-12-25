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

import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import javax.swing.JList;
import junit.framework.TestCase;
import org.netbeans.modules.acp.api.AcpCommand;

public class AcpCommandPopupTest extends TestCase {

    public void testManyCommandsScrollInBoundedHeight() {
        List<AcpCommand> commands = commands(88);
        JList<AcpCommand> list = new AcpCommandPopup(commands, cmd -> { }).list();

        assertEquals(AcpCommandPopup.MAX_VISIBLE_ROWS, list.getVisibleRowCount());
        Dimension viewport = list.getPreferredScrollableViewportSize();
        Dimension rows = new AcpCommandPopup(commands(AcpCommandPopup.MAX_VISIBLE_ROWS), cmd -> { })
                .list().getPreferredSize();
        assertEquals(rows.height, viewport.height);
        assertTrue(list.getPreferredSize().height > viewport.height * 8);
    }

    public void testFewCommandsShowAllRows() {
        JList<AcpCommand> list = new AcpCommandPopup(commands(3), cmd -> { }).list();

        assertEquals(3, list.getVisibleRowCount());
        assertEquals(list.getPreferredSize().height, list.getPreferredScrollableViewportSize().height);
    }

    public void testLongDescriptionsKeepRowsUniform() {
        List<AcpCommand> commands = List.of(
                new AcpCommand("short", null),
                new AcpCommand("long", "first line\nsecond line\n\nthird line ".repeat(20)));
        JList<AcpCommand> list = new AcpCommandPopup(commands, cmd -> { }).list();

        assertEquals(list.getCellBounds(0, 0).height, list.getCellBounds(1, 1).height);
        assertEquals(420, list.getPreferredSize().width);
    }

    public void testSelectionMovesWithinBoundsAndSelects() {
        List<AcpCommand> selected = new ArrayList<>();
        AcpCommandPopup popup = new AcpCommandPopup(commands(15), selected::add);

        popup.moveSelection(-1);
        assertEquals(0, popup.list().getSelectedIndex());
        popup.moveSelection(AcpCommandPopup.MAX_VISIBLE_ROWS);
        popup.moveSelection(AcpCommandPopup.MAX_VISIBLE_ROWS);
        assertEquals(14, popup.list().getSelectedIndex());
        popup.moveSelection(-1);
        popup.selectCurrent();

        assertEquals(List.of(new AcpCommand("cmd13", "Command 13")), selected);
    }

    public void testOneLineCollapsesWhitespace() {
        assertEquals("", AcpCommandPopup.oneLine(null));
        assertEquals("a b c", AcpCommandPopup.oneLine("  a\n b\t\tc \n"));
    }

    private static List<AcpCommand> commands(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> new AcpCommand("cmd" + i, "Command " + i))
                .toList();
    }
}
