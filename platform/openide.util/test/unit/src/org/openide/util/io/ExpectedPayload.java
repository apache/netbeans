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
package org.openide.util.io;

import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;

public final class ExpectedPayload implements Serializable {
    private static final long serialVersionUID = 1L;
    private transient CharSequence value;
    private transient boolean useDefault;

    public ExpectedPayload(boolean useDefault, CharSequence value) {
        this.useDefault = useDefault;
        this.value = value;
    }

    public CharSequence value() {
        return value;
    }

    private void writeObject(ObjectOutputStream oos) throws IOException {
        oos.defaultWriteObject();
        oos.writeBoolean(useDefault);
        oos.writeObject(value);
    }

    private void readObject(ObjectInputStream ois) throws IOException, ClassNotFoundException {
        ois.defaultReadObject();
        useDefault = ois.readBoolean();
        value = useDefault ? 
            (CharSequence) ois.readObject() :
            NbObjectInputStreamTest.readExpected(ois, CharSequence.class);
    }
}
