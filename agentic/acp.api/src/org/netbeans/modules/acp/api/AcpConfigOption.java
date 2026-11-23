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
package org.netbeans.modules.acp.api;

import java.util.List;
import java.util.Objects;

/**
 * A setting an agent offers for one session, such as the model, the mode or
 * the reasoning level, with its current value (ACP v1 session config
 * options). The agent lists the options when a session is created, loaded or
 * resumed, and sends the full list again whenever one of them changes.
 * Change one with {@link AcpConnection#setConfigOption(String, String, String)}
 * or {@link AcpConnection#setConfigOption(String, String, boolean)}.
 * <p>
 * Config options supersede session modes: when a session has config options,
 * ignore its {@linkplain AcpConnection#getAvailableModes(String) modes}.
 *
 * @since 1.0
 */
public sealed interface AcpConfigOption permits AcpConfigOption.Select, AcpConfigOption.Toggle {

    /** Category of the option that selects the session mode. */
    String CATEGORY_MODE = "mode"; // NOI18N
    /** Category of the option that selects the model. */
    String CATEGORY_MODEL = "model"; // NOI18N
    /** Category of an option that tunes the model, such as its context size. */
    String CATEGORY_MODEL_CONFIG = "model_config"; // NOI18N
    /** Category of the option that sets how much the model reasons. */
    String CATEGORY_THOUGHT_LEVEL = "thought_level"; // NOI18N

    /** @return the option's identifier, unique within the session */
    String id();

    /** @return the label to show */
    String name();

    /** @return a longer explanation, or {@code null} */
    String description();

    /**
     * Tells what the option is for, so that it can be placed or decorated;
     * it never changes how the option works.
     *
     * @return one of the {@code CATEGORY_} constants, another name, or {@code null}
     */
    String category();

    /**
     * An option whose value is chosen from a list.
     *
     * @param id           the option's identifier
     * @param name         the label to show
     * @param description  a longer explanation, or {@code null}
     * @param category     what the option is for, or {@code null}
     * @param currentValue the {@link Choice#value()} in use
     * @param choices      the values to choose from, in display order
     */
    record Select(String id, String name, String description, String category,
            String currentValue, List<Choice> choices) implements AcpConfigOption {

        public Select {
            Objects.requireNonNull(id, "id must not be null"); // NOI18N
            choices = List.copyOf(choices);
        }

        /**
         * @return the choice in use, or {@code null} if the agent named a
         *         value it does not list
         */
        public Choice currentChoice() {
            for (Choice choice : choices) {
                if (choice.value().equals(currentValue)) {
                    return choice;
                }
            }
            return null;
        }
    }

    /**
     * An option that is either on or off.
     *
     * @param id           the option's identifier
     * @param name         the label to show
     * @param description  a longer explanation, or {@code null}
     * @param category     what the option is for, or {@code null}
     * @param currentValue whether the option is on
     */
    record Toggle(String id, String name, String description, String category,
            boolean currentValue) implements AcpConfigOption {

        public Toggle {
            Objects.requireNonNull(id, "id must not be null"); // NOI18N
        }
    }

    /**
     * One value of a {@link Select}.
     *
     * @param value       the value to send when choosing it
     * @param name        the label to show
     * @param description a longer explanation, or {@code null}
     * @param group       the heading of the group the value is listed under,
     *                    or {@code null} if the values are not grouped
     */
    record Choice(String value, String name, String description, String group) {

        public Choice {
            Objects.requireNonNull(value, "value must not be null"); // NOI18N
        }
    }
}
