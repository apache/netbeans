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

public class ResolverPayload implements Serializable {
    private static final long serialVersionUID = 1L;
    private final boolean useDefault;
    private final CharSequence value;

    public ResolverPayload(boolean useDefault, CharSequence value) {
        this.useDefault = useDefault;
        this.value = value;
    }

    public CharSequence value() {
        return value;
    }

    private Object writeReplace() {
        var r = new Resolver();
        r.replace = this;
        return r;
    }

    static final class Resolver implements Serializable {
        private static final long serialVersionUID = 1L;
        transient ResolverPayload replace;

        private void writeObject(ObjectOutputStream oos) throws IOException {
            oos.defaultWriteObject();
            oos.writeBoolean(replace.useDefault);
            oos.writeObject(replace.value);
        }

        private void readObject(ObjectInputStream ois) throws IOException, ClassNotFoundException {
            ois.defaultReadObject();
            boolean useDefault = ois.readBoolean();
            CharSequence value = useDefault ?
                (CharSequence)ois.readObject() :
                NbObjectInputStreamTest.readExpected(ois, CharSequence.class);
            replace = new ResolverPayload(useDefault, value);
        }

        private Object readResolve() {
            return replace;
        }
    }
}
