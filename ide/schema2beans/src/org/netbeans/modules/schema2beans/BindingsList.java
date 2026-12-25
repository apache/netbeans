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
package org.netbeans.modules.schema2beans;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * List of {@link DOMBinding}s with a fast id to index lookup.
 * <p>
 * The map is a cache: it always holds the lowest index of a binding, and
 * every lookup checks the cached index against the list. When the check
 * fails (for example the same binding was stored at more than one index and
 * one of them was overwritten), the lookup falls back to a linear scan and
 * repairs the cache. This keeps the semantics of the original linear scan
 * in {@code BeanProp}: the first matching index wins.
 */
final class BindingsList {

    private final ArrayList<DOMBinding> bindings;
    private final Map<Integer, Integer> idToIndexMap;

    BindingsList(int initialCapacity) {
        bindings = new ArrayList<>(initialCapacity);
        idToIndexMap = new HashMap<>(initialCapacity);
    }

    DOMBinding get(int index) {
        return bindings.get(index);
    }

    DOMBinding getById(int id) {
        int idx = idToIndex(id);
        return idx == -1 ? null : bindings.get(idx);
    }

    int size() {
        return bindings.size();
    }

    /**
     * Convert a unique DOMBinding Id into a relative index value
     * This method may return -1 if we cannot figure out the index.
     */
    int idToIndex(int id) {
        Integer idx = idToIndexMap.get(id);
        if (idx != null && isAt(id, idx)) {
            return idx;
        }
        // Cache miss or stale entry: scan for the first match and repair.
        for (int i = 0; i < bindings.size(); i++) {
            if (isAt(id, i)) {
                idToIndexMap.put(id, i);
                return i;
            }
        }
        if (idx != null) {
            idToIndexMap.remove(id);
        }
        return -1;
    }

    void add(DOMBinding b) {
        bindings.add(b);
        if (b != null) {
            map(b.id, bindings.size() - 1);
        }
    }

    void set(int index, DOMBinding b) {
        DOMBinding old = this.bindings.set(index, b);
        // Drop the old binding's entry only if it pointed here; if the old
        // binding is still stored elsewhere, the next lookup finds it.
        if (old != null && old != b) {
            Integer idx = idToIndexMap.get(old.id);
            if (idx != null && idx == index) {
                idToIndexMap.remove(old.id);
            }
        }
        if (b != null) {
            map(b.id, index);
        }
    }

    void remove(int index) {
        DOMBinding old = bindings.remove(index);
        if (old != null) {
            Integer idx = idToIndexMap.get(old.id);
            if (idx != null && idx == index) {
                idToIndexMap.remove(old.id);
            }
        }
        // Shift the rest. Entries at or past the removed slot are stale by
        // one; entries below it are still valid and lower, so keep them.
        for (int i = index; i < bindings.size(); i++) {
            DOMBinding b = bindings.get(i);
            if (b != null) {
                Integer idx = idToIndexMap.get(b.id);
                if (idx == null || idx >= i) {
                    idToIndexMap.put(b.id, i);
                }
            }
        }
    }

    void ensureCapacity(int capacity) {
        bindings.ensureCapacity(capacity);
    }

    /** Map id to index unless a valid lower index is already mapped. */
    private void map(int id, int index) {
        Integer idx = idToIndexMap.get(id);
        if (idx == null || idx > index || !isAt(id, idx)) {
            idToIndexMap.put(id, index);
        }
    }

    private boolean isAt(int id, int index) {
        if (index < 0 || index >= bindings.size()) {
            return false;
        }
        DOMBinding b = bindings.get(index);
        return b != null && b.id == id;
    }
}
