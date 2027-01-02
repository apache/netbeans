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
package org.netbeans.modules.docker.ui.run;

import org.netbeans.api.annotations.common.NonNull;

/**
 * A host path bind-mounted into the container at the container path.
 */
public record VolumeMapping(
        @NonNull String hostPath,
        @NonNull String containerPath
) {

    public VolumeMapping(String hostPath, String containerPath) {
        this.hostPath = hostPath == null ? "" : hostPath;
        this.containerPath = containerPath == null ? "" : containerPath;
    }

    public boolean isBlank() {
        return hostPath.isBlank() && containerPath.isBlank();
    }

    public VolumeMapping trimmed() {
        return new VolumeMapping(hostPath.trim(), containerPath.trim());
    }
}
