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

package org.netbeans.modules.parsing.lucene;

import java.io.IOException;
import java.util.BitSet;
import java.util.Collection;
import org.apache.lucene.index.LeafReaderContext;
import org.apache.lucene.search.CollectorManager;
import org.apache.lucene.search.ScoreMode;
import org.apache.lucene.search.SimpleCollector;

/**
 *
 * @author Tomas Zezula
 */
class BitSetCollector extends SimpleCollector {

    private int docBase;
    public final BitSet bits;

    BitSetCollector(final BitSet bitSet) {
        assert bitSet != null;
        bits = bitSet;
    }

    // ignore scorer
    @Override
    public ScoreMode scoreMode() {
        return ScoreMode.COMPLETE_NO_SCORES;
    }


    @Override
    public void collect(int doc) {
      bits.set(doc + docBase);
    }

    @Override
    protected void doSetNextReader(LeafReaderContext context) throws IOException {
        super.doSetNextReader(context);
        this.docBase = context.docBase;
    }

    /**
     * A {@link CollectorManager} for {@link BitSetCollector} that gathers the documents matched by a
     * search into a {@link BitSet}.
     * This class is stateless, reusable and is safe for parallel search.
     */
    record Manager(int maxDoc) implements CollectorManager<BitSetCollector, BitSet> {

        @Override
        public BitSetCollector newCollector() {
            return new BitSetCollector(new BitSet(maxDoc));
        }

        @Override
        public BitSet reduce(Collection<BitSetCollector> collectors) {
            if (collectors.size() == 1) {
                return collectors.iterator().next().bits;
            }
            BitSet result = new BitSet(maxDoc);
            for (BitSetCollector bsc : collectors) {
                result.or(bsc.bits);
            }
            return result;
        }
    }

}
