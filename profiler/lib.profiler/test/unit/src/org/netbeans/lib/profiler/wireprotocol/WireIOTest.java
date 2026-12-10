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

package org.netbeans.lib.profiler.wireprotocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Date;
import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Instant;
import javax.management.MBeanServer;
import javax.management.ObjectName;
import javax.management.openmbean.CompositeData;
import junit.framework.TestCase;
import org.netbeans.lib.profiler.global.CommonConstants;

public class WireIOTest extends TestCase {

    public void testAllSimpleCommandsRoundTrip() throws IOException {
        for (int type = Command.CHECK_CONNECTION; type <= Command.GET_CLASS_FILE_BYTES; type++) {
            Object received = roundTripSimpleCommand(type);
            assertEquals("Simple command " + type, Command.class, received.getClass());
            assertEquals(type, ((Command) received).getType());
        }
    }

    public void testAllComplexCommandsRoundTrip() throws IOException {
        Command[] commands = {
            new ClassLoadedCommand("java.lang.String", new int[] { 1, 2, 3 }, new byte[] { 4, 5 }, true),
            new SetChangeableInstrParamsCommand(true, 10, 20, 30, 40, 50, true, false, true, false, 60),
            new SetUnchangeableInstrParamsCommand(true, false, true, 70, 80),
            new InitiateProfilingCommand(CommonConstants.CPU_INSTR_FULL, new String[] { "java.lang.String" },
                                         new int[] { 1 }, new String[] { "handler" }, new String[] { "info" },
                                         true, false),
            new AsyncMessageCommand(true, "message"),
            new RootClassLoadedCommand(new String[] { "java.lang.String" }, new int[] { 1 },
                                       new byte[][] { { 2, 3 } }, new int[] { 4 },
                                       new int[][] { { 5 } }, 1, new int[] { 6 }),
            new MethodLoadedCommand("java.lang.String", 7, "toString", "()Ljava/lang/String;"),
            new MethodInvokedFirstTimeCommand((char) 8),
            new EventBufferDumpedCommand(9, new byte[9], 0),
            new InstrumentMethodGroupCommand(CommonConstants.CPU_INSTR_FULL,
                                              new String[] { "java.lang.String" }, new int[] { 13 },
                                              new byte[][] { { 14 } }, new boolean[] { true }, 15),
            new GetMethodNamesForJMethodIdsCommand(new int[] { 16, 17 }),
            new GetDefiningClassLoaderCommand("java.lang.String", 18),
            new TakeHeapDumpCommand("dump"),
            new GetClassIdCommand("java.lang.String", 19),
            new GetClassFileBytesCommand(new String[] { "java.lang.String" }, new int[] { 20 })
        };

        for (Command command : commands) {
            Object received = roundTripComplexCommand(command);
            assertEquals(command.getClass().getName(), command.getClass(), received.getClass());
            assertEquals(command.getType(), ((Command) received).getType());
        }
    }

    public void testAllComplexResponsesRoundTrip() throws IOException {
        Response monitored = new MonitoredNumbersResponse(new long[MonitoredNumbersResponse.GENERAL_NUMBERS_SIZE], 4, 5);
        ((MonitoredNumbersResponse) monitored).setGCstartFinishData(new long[] { 6 }, new long[] { 7 });

        Response[] responses = {
            new CodeRegionCPUResultsResponse(new long[] { 1, 2 }),
            new InstrumentMethodGroupResponse(new String[] { "java.lang.String" }, new int[] { 3 },
                                               new byte[][] { { 4 } }, new boolean[] { true }, 5),
            new InternalStatsResponse(),
            new VMPropertiesResponse("jdk", "classpath", "ext", "boot", "work", "args", "command", "os",
                                     true, 6, 7, 8, 9),
            new DumpResultsResponse(true, 10),
            new ObjectAllocationResultsResponse(new int[] { 11, 12 }, 2),
            new MethodNamesResponse(new byte[] { 13 }, new int[] { 14 }),
            new ThreadLivenessStatusResponse(new byte[] { 15 }),
            monitored,
            new DefiningLoaderResponse(16),
            new CalibrationDataResponse(new double[] { 17 }, new double[] { 18 },
                                        new double[] { 19 }, new long[] { 20, 21 }),
            new GetClassIdResponse(true, 21),
            new HeapHistogramResponse(new Date(22), new String[] { "name" }, new int[] { 23 },
                                      new int[] { 24 }, new long[] { 25 }, new long[] { 26 }),
            createThreadDumpResponse(),
            new GetClassFileBytesResponse(new byte[][] { { 28 } })
        };

        for (Response response : responses) {
            Object received = roundTripComplexResponse(response);
            assertEquals(response.getClass().getName(), response.getClass(), received.getClass());
            assertEquals(response.getType(), ((Response) received).getType());
        }
    }

    public void testSimpleResponseRoundTrip() throws IOException {
        Object received = roundTripSimpleResponse(false, "error");
        assertTrue(received instanceof Response);
        assertFalse(((Response) received).yes());
        assertEquals("error", ((Response) received).getErrorMessage());
    }

    public void testUnsupportedClassRejected1() throws Exception {
        Object[] fakeThreads = new Object[] { Timestamp.from(Instant.now()) };
        Response orig = new ThreadDumpResponse(false, new Date(27), fakeThreads);
        try {
            Object back = roundTripComplexResponse(orig);
            fail("Unexpected returned value: " + back);
        } catch (IOException ex) {
            final String msg = ex.getMessage();
            assertTrue(msg,
                msg.contains("Unsupported") && msg.contains("java.sql.Timestamp")
            );
        }
    }

    private Object roundTripSimpleCommand(int type) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        createWireForResponse(bytes).sendSimpleCommand(type);
        return createWireForSend(bytes).receiveCommandOrResponse();
    }

    private Object roundTripComplexCommand(Command command) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        createWireForResponse(bytes).sendComplexCommand(command);
        return createWireForSend(bytes).receiveCommandOrResponse();
    }

    private Object roundTripComplexResponse(Response response) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        createWireForResponse(bytes).sendComplexResponse(response);
        return createWireForSend(bytes).receiveCommandOrResponse();
    }

    private static WireIO createWireForSend(ByteArrayOutputStream bytes) throws IOException {
        return WireIO.create(null, new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static WireIO createWireForResponse(ByteArrayOutputStream bytes) throws IOException {
        return WireIO.create(bytes, null);
    }

    private Object roundTripSimpleResponse(boolean yes, String errorMessage) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        createWireForResponse(bytes).sendSimpleResponse(yes, errorMessage);
        return createWireForSend(bytes).receiveCommandOrResponse();
    }

    private static ThreadDumpResponse createThreadDumpResponse() {
        try {
            MBeanServer server = ManagementFactory.getPlatformMBeanServer();
            ObjectName threading = new ObjectName(ManagementFactory.THREAD_MXBEAN_NAME);
            CompositeData[] threads = (CompositeData[]) server.invoke(
                    threading,
                    "getThreadInfo",
                    new Object[] { new long[] { Thread.currentThread().getId() }, Integer.MAX_VALUE },
                    new String[] { "[J", "int" });
            return new ThreadDumpResponse(false, new Date(27), threads);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }
}
