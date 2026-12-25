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
package org.netbeans.modules.project.ui;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.netbeans.api.project.Project;
import org.netbeans.api.project.ProjectManager;
import org.netbeans.junit.MockServices;
import org.netbeans.junit.NbTestCase;
import org.netbeans.modules.project.ui.actions.TestSupport;
import org.netbeans.spi.project.ui.ProjectOpenedHook;
import org.openide.filesystems.FileObject;
import org.openide.filesystems.FileUtil;
import org.openide.util.lookup.Lookups;

public class OpenProjectListModifyTest extends NbTestCase {
    private Project first;
    private Project second;
    private Project third;

    public OpenProjectListModifyTest(String name) {
        super(name);
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MockServices.setServices(TestSupport.TestProjectFactory.class);
        clearWorkDir();
        FileObject root = FileUtil.toFileObject(getWorkDir());
        first = createProject(root, "first");
        second = createProject(root, "second");
        third = createProject(root, "third");
        OpenProjectList list = OpenProjectList.getDefault();
        list.modify(OpenProjectList.OpenCloseRequest.create().withClose(list.getOpenProjects()))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            OpenProjectList list = OpenProjectList.getDefault();
            list.modify(OpenProjectList.OpenCloseRequest.create().withClose(list.getOpenProjects()))
                    .toCompletableFuture().get(10, TimeUnit.SECONDS);
            OpenProjectList.waitProjectsFullyOpen();
        } finally {
            super.tearDown();
        }
    }

    private Project createProject(FileObject root, String name) throws Exception {
        FileObject dir = TestSupport.createTestProject(root, name);
        TestSupport.TestProject project = (TestSupport.TestProject) ProjectManager.getDefault().findProject(dir);
        project.setLookup(Lookups.singleton(TestSupport.createAuxiliaryConfiguration()));
        return project;
    }

    public void testAsyncFutureReportsOpenedStayedAndClosed() throws Exception {
        OpenProjectList list = OpenProjectList.getDefault();
        list.modify(OpenProjectList.OpenCloseRequest.create(first, second))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);

        CountDownLatch opening = new CountDownLatch(1);
        CountDownLatch finishOpening = new CountDownLatch(1);
        ProjectOpenedHook hook = new ProjectOpenedHook() {
            @Override
            protected void projectOpened() {
                opening.countDown();
                try {
                    if (!finishOpening.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("Opening was not released");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(ex);
                }
            }

            @Override
            protected void projectClosed() {
            }
        };
        ((TestSupport.TestProject) third).setLookup(
                Lookups.fixed(TestSupport.createAuxiliaryConfiguration(), hook));

        var future = list.modify(OpenProjectList.OpenCloseRequest.create(first, third)
                .withClose(second).withAsync(true)).toCompletableFuture();
        try {
            assertTrue("Opening started", opening.await(10, TimeUnit.SECONDS));
            assertFalse("Future waits for opening", future.isDone());
        } finally {
            finishOpening.countDown();
        }
        var response = future.get(10, TimeUnit.SECONDS);
        assertEquals(Set.of(third), response.getOpened());
        assertEquals(Set.of(first), response.getStayed());
        assertEquals(Set.of(second), response.getClosed());
        assertEquals(Set.of(first, third), Set.of(list.getOpenProjects()));
    }

    public void testCloseOnlyReportsActuallyClosedProjects() throws Exception {
        OpenProjectList list = OpenProjectList.getDefault();
        list.modify(OpenProjectList.OpenCloseRequest.create(first))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
        var response = list.modify(OpenProjectList.OpenCloseRequest.create().withClose(first, second))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(Set.of(), response.getOpened());
        assertEquals(Set.of(), response.getStayed());
        assertEquals(Set.of(first), response.getClosed());
    }

    public void testCancellationReportsOnlyProcessedProjects() throws Exception {
        OpenProjectList list = OpenProjectList.getDefault();
        list.modify(OpenProjectList.OpenCloseRequest.create(first, second))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
        var request = OpenProjectList.OpenCloseRequest.create(first, second);
        AtomicInteger checks = new AtomicInteger();
        Field cancellation = request.getClass().getDeclaredField("cancellation");
        cancellation.setAccessible(true);
        cancellation.set(request, (Supplier<Boolean>) () -> checks.incrementAndGet() >= 4);

        var response = list.modify(request).toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(Set.of(), response.getOpened());
        assertEquals(Set.of(first), response.getStayed());
        assertEquals(Set.of(), response.getClosed());
    }

    public void testAsyncCancellationBeforeOpening() throws Exception {
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var blocker = OpenProjectList.OPENING_RP.post(() -> {
            blocked.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Opening queue was not released");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
        });
        try {
            assertTrue("Opening queue blocked", blocked.await(10, TimeUnit.SECONDS));
            var request = OpenProjectList.OpenCloseRequest.create(first).withAsync(true);
            var future = OpenProjectList.getDefault().modify(request).toCompletableFuture();
            Field handleField = request.getClass().getDeclaredField("handle");
            handleField.setAccessible(true);
            Object handle = handleField.get(request);
            Field internalField = handle.getClass().getDeclaredField("internal");
            internalField.setAccessible(true);
            Object internal = internalField.get(handle);
            internal.getClass().getMethod("requestCancel").invoke(internal);
            release.countDown();

            var response = future.get(10, TimeUnit.SECONDS);
            assertEquals(Set.of(), response.getOpened());
            assertEquals(Set.of(), response.getStayed());
            assertFalse(OpenProjectList.getDefault().isOpen(first));
        } finally {
            release.countDown();
            blocker.waitFinished();
        }
    }

    public void testAsyncCloseAndReopenNotifiesHooksInOrder() throws Exception {
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        ProjectOpenedHook hook = new ProjectOpenedHook() {
            @Override
            protected void projectOpened() {
                events.add("opened");
            }

            @Override
            protected void projectClosed() {
                events.add("closed");
            }
        };
        ((TestSupport.TestProject) first).setLookup(
                Lookups.fixed(TestSupport.createAuxiliaryConfiguration(), hook));
        OpenProjectList list = OpenProjectList.getDefault();
        list.modify(OpenProjectList.OpenCloseRequest.create(first))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
        OpenProjectList.OPENING_RP.post(() -> {}).waitFinished();

        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var blocker = OpenProjectList.OPENING_RP.post(() -> {
            blocked.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Opening queue was not released");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
        });
        try {
            assertTrue("Opening queue blocked", blocked.await(10, TimeUnit.SECONDS));
            var future = list.modify(OpenProjectList.OpenCloseRequest.create(first)
                    .withClose(first).withAsync(true)).toCompletableFuture();
            release.countDown();
            var response = future.get(10, TimeUnit.SECONDS);
            OpenProjectList.OPENING_RP.post(() -> {}).waitFinished();
            assertEquals(List.of("opened", "closed", "opened"), events);
            assertEquals(Set.of(first), response.getClosed());
            assertEquals(Set.of(first), response.getOpened());
        } finally {
            release.countDown();
            blocker.waitFinished();
        }
    }

    public void testAsyncCloseFailureDoesNotOpenProjects() throws Exception {
        OpenProjectList list = OpenProjectList.getDefault();
        var original = ProjectUtilities.OPEN_CLOSE_PROJECT_DOCUMENT_IMPL;
        ProjectUtilities.OPEN_CLOSE_PROJECT_DOCUMENT_IMPL = new ProjectUtilities.OpenCloseProjectDocument() {
            @Override
            public boolean open(FileObject file) {
                return original.open(file);
            }

            @Override
            public Map<Project, Set<String>> close(Project[] projects, boolean notifyUI) {
                throw new IllegalStateException("Close failed");
            }
        };
        try {
            var future = list.modify(OpenProjectList.OpenCloseRequest.create(second)
                    .withClose(first).withAsync(true)).toCompletableFuture();
            try {
                future.get(10, TimeUnit.SECONDS);
                fail("Close failure must fail the request");
            } catch (ExecutionException ex) {
                assertTrue(ex.getCause() instanceof IllegalStateException);
            }
            OpenProjectList.OPENING_RP.post(() -> {}).waitFinished();
            assertFalse("Opening must not run after close failed", list.isOpen(second));
        } finally {
            ProjectUtilities.OPEN_CLOSE_PROJECT_DOCUMENT_IMPL = original;
        }
    }

    public void testFailedOpenHookIsNotReportedAsOpened() throws Exception {
        ProjectOpenedHook hook = new ProjectOpenedHook() {
            @Override
            protected void projectOpened() {
                throw new IllegalStateException("Open failed");
            }

            @Override
            protected void projectClosed() {
            }
        };
        ((TestSupport.TestProject) first).setLookup(
                Lookups.fixed(TestSupport.createAuxiliaryConfiguration(), hook));
        OpenProjectList list = OpenProjectList.getDefault();
        var response = list.modify(OpenProjectList.OpenCloseRequest.create(first, second))
                .toCompletableFuture().get(10, TimeUnit.SECONDS);
        assertEquals(Set.of(second), response.getOpened());
        assertFalse(list.isOpen(first));
        assertTrue(list.isOpen(second));
    }
}
