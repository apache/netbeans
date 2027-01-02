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

/**
 * Describes a session mode supported by the agent. Modes are superseded by
 * {@link AcpConfigOption config options}, which an agent offers in their place
 * or alongside them; see {@link AcpConnection#getAvailableModes(String)}.
 *
 * @param id          the mode identifier
 * @param name        human-readable mode name
 * @param description description of the mode (may be {@code null})
 */
public record AcpModeInfo(String id, String name, String description) {
}
