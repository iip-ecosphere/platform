/**
 * ******************************************************************************
 * Copyright (c) {2022} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package test.de.iip_ecosphere.platform.examples;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import de.iip_ecosphere.platform.examples.SpringStartup;
import de.iip_ecosphere.platform.support.Schema;
import de.iip_ecosphere.platform.support.Server;
import de.iip_ecosphere.platform.support.ServerAddress;
import de.iip_ecosphere.platform.support.collector.Collector;
import de.iip_ecosphere.platform.support.plugins.StreamGobbler;
import test.de.iip_ecosphere.platform.configuration.easyProducer.AbstractIvmlTests;
import test.de.iip_ecosphere.platform.transport.TestWithQpid;

/**
 * Executes tests on runnable configuration.easy examples.
 * 
 * @author Holger Eichelberger, SSE
 * @author ChatGPT codex
 */
public class ConfigurationTests extends TestWithQpid {

    private static ServerAddress broker;
    private static Server server;
    private static final Consumer<String> SIMPLE_RECEIVED_ASSERTER = s -> assertContains(s, "RECEIVED ");
    private static final boolean DEBUG = false;

    /**
     * Captures a process stream from its first line and can mirror it to the test console.
     *
     * @author ChatGPT codex
     */
    private static class ConsoleCapture extends PrintStream {

        /** The captured lines, accessed by both the reader and test threads. */
        private final StringBuffer output = new StringBuffer();
        /** The console stream used when debugging is enabled. */
        private final PrintStream console;
        /** The reader draining the process stream. */
        private StreamGobbler reader;

        /**
         * Creates a sink for the process output.
         *
         * @param console the console stream used for debugging
         */
        ConsoleCapture(PrintStream console) {
            super(OutputStream.nullOutputStream());
            this.console = console;
        }

        /**
         * Starts draining the given process stream.
         *
         * @param stream the process stream to read
         */
        void read(InputStream stream) {
            reader = new StreamGobbler(stream, this);
        }

        /** {@inheritDoc} */
        @Override
        public void println(String line) {
            output.append(line + "\n");
            if (DEBUG) {
                console.println(line);
            }
        }

        /**
         * Returns the output captured so far.
         *
         * @return the captured output
         */
        String snapshot() {
            return output.toString();
        }

        /**
         * Gives the reader up to 500 milliseconds to drain the remaining output.
         *
         * @throws InterruptedException if waiting for the reader is interrupted
         */
        void awaitReader() throws InterruptedException {
            if (reader != null) {
                reader.join(500);
            }
        }
    }

    /**
     * Asserts whether {@code output} contains {@code test}.
     * 
     * @param output the output to test
     * @param test the test string to search within {@code output}
     */
    private static final void assertContains(String output, String test) {
        Assert.assertTrue("Output does not contain '" + test + "'", output.contains(test));
    }

    /**
     * Asserts whether {@code output} matches {@code regEx}.
     * 
     * @param output the output to test
     * @param regEx the regular expression to match within {@code output}
     */
    private static final void assertMatches(String output, String regEx) {
        Pattern p = Pattern.compile(regEx, Pattern.DOTALL | Pattern.MULTILINE);
        Assert.assertTrue("Output does not match '" + regEx + "'", p.matcher(output).matches());
    }

    /**
     * Checks each new snapshot of standard output until all assertions pass or the deadline expires.
     *
     * @param process the child process producing the output
     * @param timeout the maximum wait in milliseconds
     * @param asserter the assertions to apply to standard output
     * @param stdout the capture for standard output
     * @param stderr the capture for diagnostic output
     * @throws InterruptedException if waiting for the process or its output is interrupted
     */
    private static void awaitAssertions(Process process, int timeout, Consumer<String> asserter,
        ConsoleCapture stdout, ConsoleCapture stderr) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        stdout.read(process.getInputStream());
        stderr.read(process.getErrorStream());
        String checked = null;
        AssertionError lastFailure = null;
        while (true) {
            boolean exited = !process.isAlive();
            if (exited) {
                stdout.awaitReader();
                stderr.awaitReader();
            }
            String output = stdout.snapshot();
            if (!output.equals(checked)) {
                try {
                    asserter.accept(output);
                    return;
                } catch (AssertionError e) {
                    checked = output;
                    lastFailure = e;
                }
            }
            long remaining = deadline - System.nanoTime();
            if (exited || remaining <= 0) {
                String reason = exited ? "Application exited with code " + process.exitValue()
                    : "Timed out after " + timeout + " ms";
                throw new AssertionError(reason + " waiting for expected output\n"
                    + "stdout:\n" + output + "\nstderr:\n" + stderr.snapshot(), lastFailure);
            }
            process.waitFor(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(100)), TimeUnit.NANOSECONDS);
        }
    }

    /**
     * Starts the broker.
     */
    @BeforeClass
    public static void startup() {
        TestWithQpid.loadPlugins();
        broker = new ServerAddress(Schema.IGNORE);
        server = TestWithQpid.fromPlugin(broker);
        server.start();
    }

    /**
     * Stops the broker.
     */
    @AfterClass
    public static void shutdown() {
        server.stop(true);
    }
    
    /**
     * Tests an instantiated example.
     * 
     * @param folder the example folder in gen
     * @param appName the app name/artifact name without version
     * @param stopTime the maximum time in milliseconds to wait for the assertions
     * @param asserter asserts on the output log
     * @throws IOException if any I/O reading problem occurs
     */
    private void testInstantiatedExample(String folder, String appName, int stopTime, Consumer<String> asserter) 
        throws IOException {
        String base = AbstractIvmlTests.stripTestingEasyModelParent(AbstractIvmlTests.TEST_BASE_FOLDER);
        long start = System.currentTimeMillis();
        File cfg = new File(System.getProperty("test.genFolder", 
            "../../configuration/configuration.easy/" + base)); // git
        if (!cfg.exists()) {
            cfg = new File( // jenkins path, as preliminary fallback
                "../../../../IIP_configuration.easy/platform/configuration/configuration.easy/" + base);
        }
        System.out.println("Using folder " + cfg.getAbsolutePath());
        Assert.assertTrue("configuration.easy must be built before", cfg.exists());
        File f = new File(cfg, folder + "/" + appName + "/target/" + appName + "-0.1.0-SNAPSHOT-bin.jar");
        try (ConsoleCapture stdout = new ConsoleCapture(System.out);
            ConsoleCapture stderr = new ConsoleCapture(System.err)) {
            try {
                SpringStartup.startForTest(f,
                    p -> p.environment().put("okto.spring.enforceStartupSequence", "false"),
                    process -> awaitAssertions(process, stopTime, asserter, stdout, stderr),
                    "--" + SpringStartup.ARG_BROKER_PORT + "=" + broker.getPort());
            } finally {
                stdout.awaitReader();
                stderr.awaitReader();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while checking " + appName, e);
        }
        Collector.collect("examples." + folder).addExecutionTimeMs(System.currentTimeMillis() - start).close();
    }

    /**
     * Tests the simple mesh example from configuration.easy.
     * 
     * @throws IOException if any I/O problem occurs
     */
    @Test
    public void testSimpleMesh() throws IOException {
        testInstantiatedExample("SimpleMesh", "SimpleMeshTestingApp", 35000, SIMPLE_RECEIVED_ASSERTER);
    }

    /**
     * Tests the simple mesh 3 example from configuration.easy.
     * 
     * @throws IOException if any I/O problem occurs
     */
    @Test
    public void testSimpleMesh3() throws IOException {
        testInstantiatedExample("SimpleMesh3", "SimpleMeshTestingApp3", 45000, SIMPLE_RECEIVED_ASSERTER);
    }
    
    /**
     * Tests the routing test from configuration.easy.
     * 
     * @throws IOException if any I/O problem occurs
     */
    @Test
    public void testRoutingTest() throws IOException {
        testInstantiatedExample("RoutingTest", "RoutingTestApp", 35000, s -> {
            assertContains(s, "RECEIVED: RoutingTestDataImpl["); // in sink regardless if TestData or ConnOut
            assertMatches(s, ".*RECEIVED: RoutingTestDataImpl\\[.* - P1\\].*"); 
            assertMatches(s, ".*RECEIVED: RoutingTestDataImpl\\[.* - P2\\].*"); 
            assertMatches(s, ".*RECEIVED: RoutingTestDataImpl\\[.* - P3\\].*"); 
            assertContains(s, "Processor received: RoutingConnOutImpl["); // ConnOut in processor
            assertContains(s, "Processor sent: RoutingTestDataImpl["); // TestData in processor
            
            // Commands sent backwards
            assertContains(s, "Source received cmd: RoutingCommandImpl[cmd=Batch completed]");
            assertContains(s, "Processor received cmd: RoutingCommandImpl[cmd=Batch completed]");
            assertContains(s, "Connector received cmd: RoutingCommandImpl[cmd=Batch completed]");
            assertContains(s, "Processor P1 received cmd: RoutingCommandImpl[cmd=Batch completed]");
            assertContains(s, "Processor P2 received cmd: RoutingCommandImpl[cmd=Batch completed]");
            assertContains(s, "Processor P3 received cmd: RoutingCommandImpl[cmd=Batch completed]");
        });
    }

}
