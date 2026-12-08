/********************************************************************************
 * Copyright (c) {2026} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0 which is available
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/
package test.de.oktoflow.platform.cmdTools.jenkins;

import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import org.jacoco.core.data.SessionInfo;
import org.jacoco.core.instr.Instrumenter;
import org.jacoco.core.runtime.LoggerRuntime;
import org.jacoco.core.runtime.RuntimeData;
import org.jacoco.core.tools.ExecFileLoader;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import de.oktoflow.platform.cmdTools.jenkins.JenkinsCoverageCollector;

/**
 * Tests coverage collection with canned Jenkins responses and real JaCoCo data.
 *
 * @author ChatGPT codex
 */
public class JenkinsCoverageCollectorTest {

    private static final String JENKINS_URL = "http://jenkins.invalid";
    private static final String STABLE_JOB = "team-stable";
    private static final String EXPERIMENTAL_JOB = "team-experimental-ci";
    private static final String OTHER_JOB = "other-stable";
    private static final String JOB_LIST = "/api/xml?tree=jobs%5Bname%2Curl%5D";
    private static final String BUILD = "<build><number>1</number><timestamp>1</timestamp></build>";

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private Path home;

    /**
     * Creates local and archived execution data covering opposite branches of the same class.
     *
     * @throws IOException if reading the fixture class or writing fixture files fails
     * @throws ExecutionException if the JaCoCo runtime cannot start or the fixture cannot be executed
     */
    @Before
    public void setUp() throws IOException, ExecutionException {
        home = temp.newFolder("jenkins").toPath();
        Path jacoco = home.resolve("jobs").resolve(STABLE_JOB).resolve("builds/1/jacoco");
        Path archive = home.resolve("jobs").resolve(EXPERIMENTAL_JOB).resolve("builds/1/archive");
        byte[] original;
        try (InputStream input = Sample.class.getResourceAsStream("JenkinsCoverageCollectorTest$Sample.class")) {
            original = input.readAllBytes();
        }
        Path classes = Files.createDirectories(jacoco.resolve("classes"));
        Files.write(classes.resolve("JenkinsCoverageCollectorTest$Sample.class"), original);
        writeExecutionData(original, STABLE_JOB, true, jacoco.resolve("execFiles/local.exec"));
        writeExecutionData(original, EXPERIMENTAL_JOB, false, archive.resolve("archived.exec"));
    }

    /**
     * Verifies that a substring match skips build discovery and excludes archived data from global coverage.
     *
     * @throws IOException if accessing coverage data or reports fails
     * @throws ExecutionException if running the collector fails
     */
    @Test
    public void excludesMatchingJobAndItsArchivedCoverage() throws IOException, ExecutionException {
        Path output = collect(List.of(buildRequest(STABLE_JOB)), "experimental");
        String csv = Files.readString(output.resolve("coverage.csv"));
        Assert.assertFalse(csv.contains(EXPERIMENTAL_JOB));
        Assert.assertFalse(csv.contains(OTHER_JOB));
        Assert.assertTrue(Files.readString(output.resolve("jacoco-local.xml")).contains(STABLE_JOB));
        Assert.assertTrue(Files.readString(output.resolve("jacoco-global.xml")).contains(STABLE_JOB));
        assertCoverage(output, 1, List.of(STABLE_JOB));
    }

    /**
     * Verifies that omitted and empty patterns preserve prefix selection and archived coverage.
     *
     * @throws IOException if accessing coverage data or reports fails
     * @throws ExecutionException if running the collector fails
     */
    @Test
    public void collectsByPrefixWithNoExclusion() throws IOException, ExecutionException {
        List<String> builds = List.of(buildRequest(EXPERIMENTAL_JOB), buildRequest(STABLE_JOB));
        for (Path output : List.of(collect(builds), collect(builds, ""))) {
            Assert.assertTrue(Files.readString(output.resolve("coverage.csv")).contains(EXPERIMENTAL_JOB));
            assertCoverage(output, 2, List.of(STABLE_JOB, EXPERIMENTAL_JOB));
        }
    }

    /**
     * Runs the collector against a temporary Jenkins home and verifies the requests sent to Jenkins.
     *
     * @param builds the expected requests for builds, in order
     * @param exclusion the optional exclusion argument
     * @return the report directory
     * @throws IOException if accessing coverage data or reports fails
     * @throws ExecutionException if running the collector fails
     */
    private Path collect(List<String> builds, String... exclusion) throws IOException, ExecutionException {
        Path output = temp.newFolder().toPath();
        List<String> args = new ArrayList<>(List.of(JENKINS_URL, home.toString(), "team-", output.toString()));
        args.addAll(List.of(exclusion));
        String jobs = "<jenkins>" + jobXml(STABLE_JOB) + jobXml(EXPERIMENTAL_JOB) + jobXml(OTHER_JOB) + "</jenkins>";
        Map<String, String> responses = Map.of(JOB_LIST, jobs, buildRequest(STABLE_JOB), BUILD,
                buildRequest(EXPERIMENTAL_JOB), BUILD);
        List<String> requests = new ArrayList<>();
        // The collector API declares Exception.
        // checkstyle: stop exception type check
        try {
            JenkinsCoverageCollector.collect(args.toArray(String[]::new), request -> {
                String path = request.uri().getRawPath() + "?" + request.uri().getRawQuery();
                requests.add(path);
                Assert.assertTrue("Unexpected Jenkins request: " + request.uri(), responses.containsKey(path));
                return responses.get(path).getBytes(StandardCharsets.UTF_8);
            });
        } catch (IOException | RuntimeException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ExecutionException("Jenkins coverage collection was interrupted", e);
        } catch (Exception e) {
            throw new ExecutionException("Jenkins coverage collection failed", e);
        }
        // checkstyle: resume exception type check
        List<String> expected = new ArrayList<>(List.of(JOB_LIST));
        expected.addAll(builds);
        Assert.assertEquals(expected, requests);
        return output;
    }

    /**
     * Verifies the covered branches for the retained job and the sessions present in merged execution data.
     *
     * @param output the report directory
     * @param globalBranches the expected number of covered branches after merging
     * @param sessions the expected JaCoCo sessions
     * @throws IOException if reading reports fails
     */
    private static void assertCoverage(Path output, int globalBranches, List<String> sessions) throws IOException {
        List<String> csv = Files.readAllLines(output.resolve("coverage.csv"));
        List<String> columns = Arrays.asList(csv.get(0).split(","));
        String[] row = csv.stream().filter(line -> line.contains("\"" + STABLE_JOB + "\"")).findFirst()
                .orElseThrow().split(",");
        Assert.assertEquals("1", row[columns.indexOf("branchLocalCovered")]);
        Assert.assertEquals(Integer.toString(globalBranches), row[columns.indexOf("branchGlobalCovered")]);

        ExecFileLoader merged = new ExecFileLoader();
        merged.load(output.resolve("jacoco-global.exec").toFile());
        Assert.assertEquals(sessions.stream().sorted().toList(),
                merged.getSessionInfoStore().getInfos().stream().map(SessionInfo::getId).sorted().toList());
    }

    /**
     * Returns a job entry for the Jenkins job listing.
     *
     * @param job the job name
     * @return the job entry
     */
    private static String jobXml(String job) {
        return "<job><name>" + job + "</name><url>" + JENKINS_URL + "/job/" + job + "</url></job>";
    }

    /**
     * Returns the request path and query for a job's latest successful build.
     *
     * @param job the job name
     * @return the build request path and query
     */
    private static String buildRequest(String job) {
        return "/job/" + job + "/lastSuccessfulBuild/api/xml?tree=number%2Ctimestamp";
    }

    /**
     * Instruments and runs the fixture class to produce a JaCoCo execution file.
     *
     * @param original the original class bytes
     * @param session the JaCoCo session ID
     * @param branch the branch to execute
     * @param execFile the execution file to write
     * @throws IOException if instrumentation or writing fails
     * @throws ExecutionException if the JaCoCo runtime cannot start or the fixture cannot be executed
     */
    private static void writeExecutionData(byte[] original, String session, boolean branch, Path execFile)
            throws IOException, ExecutionException {
        LoggerRuntime runtime = new LoggerRuntime();
        RuntimeData data = new RuntimeData();
        data.setSessionId(session);
        // The JaCoCo startup API declares Exception.
        // checkstyle: stop exception type check
        try {
            runtime.startup(data);
        } catch (Exception e) {
            throw new ExecutionException("Cannot start the JaCoCo runtime for " + session, e);
        }
        // checkstyle: resume exception type check
        try {
            byte[] instrumented = new Instrumenter(runtime).instrument(original, Sample.class.getName());
            Class<?> fixture = MethodHandles.lookup().defineHiddenClass(instrumented, true).lookupClass();
            fixture.getMethod("choose", boolean.class).invoke(null, branch);
            ExecFileLoader loader = new ExecFileLoader();
            data.collect(loader.getExecutionDataStore(), loader.getSessionInfoStore(), false);
            loader.save(execFile.toFile(), false);
        } catch (ReflectiveOperationException e) {
            throw new ExecutionException("Cannot execute the instrumented fixture for " + session, e);
        } finally {
            runtime.shutdown();
        }
    }

    /**
     * Provides two branches for the local and archived execution data.
     */
    public static class Sample {

        /**
         * Executes one of two branches.
         *
         * @param branch the branch to execute
         * @return the value produced by the selected branch
         */
        public static int choose(boolean branch) {
            return branch ? 1 : 2;
        }
    }
}
