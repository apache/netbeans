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
package org.netbeans.modules.versioning.ui.diff.action;

import javax.swing.JButton;

/**
 * Provides additional action buttons for the diff-section tooltip that is
 * shown when a gutter mark is clicked.
 *
 * <p>Implementations are looked up dynamically via the global lookup. The
 * returned button is appended to the standard set of section actions; when
 * clicked, the tooltip is closed before the button's action listeners are
 * invoked.
 *
 * @since 1.58.0
 */
public interface DiffSectionButtonProvider {

    /**
     * Creates a button for the given diff section.
     *
     * @param context the section context, never null
     * @return a button to be shown in the section tooltip, or null to show
     *         nothing for the given section
     */
    JButton createButton(DiffSectionContext context);

}
