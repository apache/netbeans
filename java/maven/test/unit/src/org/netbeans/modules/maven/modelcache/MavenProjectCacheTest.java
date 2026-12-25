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

package org.netbeans.modules.maven.modelcache;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.apache.maven.AbstractMavenLifecycleParticipant;
import org.netbeans.junit.NbTestCase;

/**
 * Tests for {@link MavenProjectCache#collectParticipantNames}.
 * The plexus {@code lookupList} list is a lazy view: components are
 * instantiated during iteration, and the {@link Iterator} contract leaves
 * the iterator state undefined once {@code next()} throws. The collection
 * must neither abort nor loop in that case.
 */
public class MavenProjectCacheTest extends NbTestCase {

    public MavenProjectCacheTest(String name) {
        super(name);
    }

    public void testCollectsInstantiableParticipants() {
        List<AbstractMavenLifecycleParticipant> lookup = List.of(new ParticipantA(), new ParticipantB());
        List<String> names = MavenProjectCache.collectParticipantNames(lookup);
        assertEquals(2, names.size());
        assertEquals(ParticipantA.class.getName(), names.get(0));
        assertEquals(ParticipantB.class.getName(), names.get(1));
    }

    public void testSkipsUninstantiableParticipant() {
        List<AbstractMavenLifecycleParticipant> lookup = new SisuLikeList(
                new AbstractMavenLifecycleParticipant[] { new ParticipantA(), new ParticipantB(), new ParticipantC() }, 1);
        List<String> names = MavenProjectCache.collectParticipantNames(lookup);
        assertEquals(2, names.size());
        assertEquals(ParticipantA.class.getName(), names.get(0));
        assertEquals(ParticipantC.class.getName(), names.get(1));
    }

    public void testFirstElementFails() {
        List<AbstractMavenLifecycleParticipant> lookup = new SisuLikeList(
                new AbstractMavenLifecycleParticipant[] { new ParticipantA(), new ParticipantB() }, 0);
        List<String> names = MavenProjectCache.collectParticipantNames(lookup);
        assertEquals(1, names.size());
        assertEquals(ParticipantB.class.getName(), names.get(0));
    }

    public void testSkipsErrorThrowingParticipant() {
        // a broken plugin realm fails with NoClassDefFoundError, i.e. a LinkageError
        List<AbstractMavenLifecycleParticipant> lookup = new SisuLikeList(
                new AbstractMavenLifecycleParticipant[] { new ParticipantA(), new ParticipantB() },
                0, new NoClassDefFoundError("some/BrokenClass"));
        List<String> names = MavenProjectCache.collectParticipantNames(lookup);
        assertEquals(1, names.size());
        assertEquals(ParticipantB.class.getName(), names.get(0));
    }

    public void testOtherErrorsPropagate() {
        // only failure classes of third-party components are swallowed;
        // OutOfMemoryError and the like must still propagate
        List<AbstractMavenLifecycleParticipant> lookup = new AbstractList<AbstractMavenLifecycleParticipant>() {
            @Override
            public int size() {
                return 2;
            }

            @Override
            public AbstractMavenLifecycleParticipant get(int index) {
                throw new UnsupportedOperationException("use iterator()");
            }

            @Override
            public Iterator<AbstractMavenLifecycleParticipant> iterator() {
                return new Iterator<AbstractMavenLifecycleParticipant>() {
                    @Override
                    public boolean hasNext() {
                        return true;
                    }

                    @Override
                    public AbstractMavenLifecycleParticipant next() {
                        throw new OutOfMemoryError("test");
                    }
                };
            }
        };
        try {
            MavenProjectCache.collectParticipantNames(lookup);
            fail("OutOfMemoryError should propagate");
        } catch (OutOfMemoryError expected) {
            // ok
        }
    }

    public void testTerminatesIfIteratorDoesNotAdvance() {
        // alternative iterator semantics: the failure does not consume the entry,
        // hasNext() keeps returning true; collection must still terminate
        List<AbstractMavenLifecycleParticipant> lookup = new StuckList();
        List<String> names = MavenProjectCache.collectParticipantNames(lookup);
        assertTrue(names.isEmpty());
    }

    public void testEmptyList() {
        List<String> names = MavenProjectCache.collectParticipantNames(List.of());
        assertTrue(names.isEmpty());
    }

    /**
     * Mimics the Sisu lazy value view: the iterator advances its position
     * before materializing the value, so a failing element is consumed by
     * the failure itself, and the following elements are still reachable.
     */
    private static final class SisuLikeList extends AbstractList<AbstractMavenLifecycleParticipant> {
        private final List<AbstractMavenLifecycleParticipant> entries;
        private final int failingIndex;
        private final RuntimeException runtimeFailure;
        private final Error errorFailure;

        private SisuLikeList(AbstractMavenLifecycleParticipant[] entries, int failingIndex) {
            this(entries, failingIndex, new IllegalStateException("component could not be instantiated"), null);
        }

        private SisuLikeList(AbstractMavenLifecycleParticipant[] entries, int failingIndex, Error errorFailure) {
            this(entries, failingIndex, null, errorFailure);
        }

        private SisuLikeList(AbstractMavenLifecycleParticipant[] entries, int failingIndex,
                RuntimeException runtimeFailure, Error errorFailure) {
            this.entries = new ArrayList<>(List.of(entries));
            this.failingIndex = failingIndex;
            this.runtimeFailure = runtimeFailure;
            this.errorFailure = errorFailure;
        }

        @Override
        public AbstractMavenLifecycleParticipant get(int index) {
            if (index == failingIndex) {
                if (runtimeFailure != null) {
                    throw runtimeFailure;
                }
                throw errorFailure;
            }
            return entries.get(index);
        }

        @Override
        public int size() {
            return entries.size();
        }

        @Override
        public Iterator<AbstractMavenLifecycleParticipant> iterator() {
            return new Iterator<AbstractMavenLifecycleParticipant>() {
                private int position = 0;

                @Override
                public boolean hasNext() {
                    return position < size();
                }

                @Override
                public AbstractMavenLifecycleParticipant next() {
                    if (!hasNext()) {
                        throw new java.util.NoSuchElementException();
                    }
                    position++; // advance first, as Sisu's ValueIterator does
                    return get(position - 1); // then materialize, which may throw
                }
            };
        }
    }

    /** An iterator whose failure never consumes the entry. */
    private static final class StuckList extends AbstractList<AbstractMavenLifecycleParticipant> {
        @Override
        public int size() {
            return 2;
        }

        @Override
        public AbstractMavenLifecycleParticipant get(int index) {
            throw new UnsupportedOperationException("use iterator()");
        }

        @Override
        public Iterator<AbstractMavenLifecycleParticipant> iterator() {
            return new Iterator<AbstractMavenLifecycleParticipant>() {
                @Override
                public boolean hasNext() {
                    return true;
                }

                @Override
                public AbstractMavenLifecycleParticipant next() {
                    throw new IllegalStateException("component could not be instantiated");
                }
            };
        }
    }

    private static final class ParticipantA extends AbstractMavenLifecycleParticipant {
    }

    private static final class ParticipantB extends AbstractMavenLifecycleParticipant {
    }

    private static final class ParticipantC extends AbstractMavenLifecycleParticipant {
    }
}
