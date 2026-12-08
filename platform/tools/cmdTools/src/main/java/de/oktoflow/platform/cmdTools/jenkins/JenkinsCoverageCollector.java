/**
 * ******************************************************************************
 * Copyright (c) {2023} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package de.oktoflow.platform.cmdTools.jenkins;

import java.io.*;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.*;

import org.jacoco.core.analysis.*;
import org.jacoco.core.tools.ExecFileLoader;
import org.jacoco.report.*;
import org.jacoco.report.xml.XMLFormatter;

/** 
 * Collects and stores coverage results. Must run on Jenkins master.
 * 
 * @author ChatGPT
 * @author Holger Eichelberger, SSE
 * @author ChatGPT codex
 */
public class JenkinsCoverageCollector {

    private static final String[] METRICS = {"instruction", "branch", "line", "complexity", "method", "class"};

    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    private static final String USER = System.getenv("JENKINS_API_USER");

    private static final String TOKEN = System.getenv("JENKINS_API_TOKEN");

    /**
     * Retrieves the response body for a Jenkins HTTP request [testing].
     */
    @FunctionalInterface
    public interface HttpGet {

        /**
         * Sends a request and returns its response body.
         *
         * @param request the request to send
         * @return the response body
         * @throws IOException if the request fails
         * @throws InterruptedException if the request is interrupted
         */
        byte[] get(HttpRequest request) throws IOException, InterruptedException;
    }

    private record Job(String name, String url) {
    }

    private record Build(Job job, long number, long timestamp, Path jacoco) {
    }

    private record Analysis(IBundleCoverage bundle, Collection<IClassCoverage> classes,
            Collection<IClassCoverage> mismatches) {
    }

    private record Result(Build build, String status, Analysis local, Analysis global) {
    }

    private record ClassOwner(String project, long id) {
    }

    /**
     * Represents a counter of covered and missed elements.
     * 
     * @author ChatGPT
     */
    private record Counter(long covered, long missed) {

        /**
         * Returns the sum of covered and missed.
         * 
         * @return the sum
         */
        long total() {
            return covered + missed;
        }

        /**
         * Returns the percentage of covered vs. {@link #total()}.
         * 
         * @return the percentage
         */
        double percentage() {
            return total() == 0 ? Double.NaN : 100.0 * covered / total();
        }

        /**
         * Adds a counter to this counter and returns the summing object.
         * 
         * @param other the counter to add
         * @return the conter representing the sum
         */
        Counter add(Counter other) {
            return new Counter(covered + other.covered, missed + other.missed);
        }
        
    }

    /**
     * Represents an HTTP error.
     * 
     * @author ChatGPT
     */
    @SuppressWarnings("serial")
    private static class HttpError extends IOException { // genAI: naming exception vs. error

        private final int status;

        /**
         * Creates an error with status and failing URL.
         * 
         * @param status the status
         * @param url the URL
         */
        HttpError(int status, String url) {
            super("HTTP " + status + " for " + url);
            this.status = status;
        }
    }

    // checkstyle: stop exception type check
    // checkstyle: stop method length check

    /**
     * Main program.
     * 
     * @param args command line arguments
     * @throws Exception if execution fails
     */
    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 5) {
            System.err.println("Usage: JenkinsCoverageCollector "
                    + "<jenkinsUrl> <jenkinsHome> <jobPrefix> <outputDir> [excludeJobRegex]");
            System.exit(1);
        }
        collect(args, JenkinsCoverageCollector::download);
    }

    /**
     * Runs the collector with a supplied HTTP transport [testing].
     *
     * @param args the validated command line arguments
     * @param httpGet the HTTP transport
     * @throws Exception if collection fails
     */
    public static void collect(String[] args, HttpGet httpGet) throws Exception {
        String url = args[0];
        Path home = Path.of(args[1]);
        String prefix = args[2];
        Path output = Path.of(args[3]);
        Predicate<String> excluded = args.length == 5 && !args[4].isEmpty()
                ? Pattern.compile(args[4]).asPredicate() : name -> false;

        if (!url.endsWith("/")) {
            url += "/";
        }
        if (!Files.isDirectory(home.resolve("jobs"))) {
            throw new IOException("Cannot access Jenkins jobs directory: " + home);
        }

        Files.createDirectories(output);
        List<Job> jobs = getJobs(url, prefix, excluded, httpGet);
        if (jobs.isEmpty()) {
            throw new IOException("No matching Jenkins jobs: " + prefix);
        }

        List<Result> results = new ArrayList<>();
        List<Build> builds = new ArrayList<>();
        List<String> diagnostics = new ArrayList<>();
        Map<Build, ExecFileLoader> localLoaders = new LinkedHashMap<>();
        ExecFileLoader globalLoader = new ExecFileLoader();

        // -------------------------------------------------
        // Pass 1: discover builds and load execution data
        // -------------------------------------------------

        for (Job job : jobs) {

            System.out.println("Discovering " + job.name());

            Build build = getBuild(job, home, httpGet);

            if (build == null) {
                results.add(new Result(new Build(job, -1, 0, null), "NO_SUCCESSFUL_BUILD", null, null));
                continue;
            }

            int archivedExecCount = loadArchivedExecData(build.jacoco().getParent(), globalLoader);
            Path classes = build.jacoco().resolve("classes");
            List<Path> execFiles = findExecFiles(build.jacoco());
            if (execFiles.isEmpty() || !hasClasses(classes)) {
                String status;
                if (!Files.isDirectory(build.jacoco())) {
                    status = archivedExecCount > 0 ? "EXEC_ONLY" : "NO_REPORT";
                } else if (execFiles.isEmpty()) {
                    status = "NO_EXEC_DATA";
                } else {
                    status = "NO_CLASSES";
                }
                results.add(new Result(build, status, null, null));
                diagnostics.add(job.name() + ": " + status);
                continue;
            }

            ExecFileLoader localLoader = new ExecFileLoader();
            for (Path file : execFiles) {
                localLoader.load(file.toFile());
            }
            // Load separately: the global merge must not mutate the local execution data.
            for (Path file : execFiles) {
                globalLoader.load(file.toFile());
            }

            builds.add(build);
            localLoaders.put(build, localLoader);
            System.out.println("  Build #" + build.number() + ", execution files: " + execFiles.size()
                + ", recorded classes: " + localLoader.getExecutionDataStore().getContents().size());
        }

        // -------------------------------------------------
        // Pass 2: analyze local and global coverage
        // -------------------------------------------------

        Map<String, ClassOwner> owners = new HashMap<>();
        boolean duplicateClasses = false;
        for (Build build : builds) {
            String name = build.job().name();
            System.out.println("Analyzing " + name);
            Analysis local = analyze(build, localLoaders.get(build));
            Analysis global = analyze(build, globalLoader);
            for (IClassCoverage cls : global.classes()) {
                ClassOwner previous = owners.putIfAbsent(cls.getName(), new ClassOwner(name, cls.getId()));
                if (previous != null && !previous.project().equals(name)) {
                    duplicateClasses = true;
                    diagnostics.add("DUPLICATE CLASS: " + cls.getName() + " in " + previous.project() + " and " + name
                        + ", identical bytecode: " + (previous.id() == cls.getId()));
                }
            }

            addMismatches(diagnostics, name, "LOCAL", local);
            addMismatches(diagnostics, name, "GLOBAL", global);
            validateAnalysis(diagnostics, name, local, global);

            String status = "OK";
            if (local.bundle().getInstructionCounter().getTotalCount() == 0) {
                status = "EMPTY_REPORT";
            } else if (!local.mismatches().isEmpty() || !global.mismatches().isEmpty()) {
                status = "CLASS_MISMATCH";
            } else if (local.bundle().getInstructionCounter().getCoveredCount() == 0) {
                status = "ZERO_LOCAL_COVERAGE";
            }

            results.add(new Result(build, status, local, global));
            System.out.printf(Locale.ROOT, "  Lines: local %s%%, global %s%%%n",
                format(counter(local.bundle(), 2).percentage()), format(counter(global.bundle(), 2).percentage()));
        }

        results.sort(Comparator.comparing(r -> r.build().job().name()));

        // -------------------------------------------------
        // Pass 3: generate reports
        // -------------------------------------------------

        writeCsv(output.resolve("coverage.csv"), results, duplicateClasses);
        if (!builds.isEmpty()) {
            writeXml(output.resolve("jacoco-local.xml"), results, localLoaders, globalLoader, false);
            writeXml(output.resolve("jacoco-global.xml"), results, localLoaders, globalLoader, true);
            globalLoader.save(output.resolve("jacoco-global.exec").toFile(), false);
        }
        Files.write(output.resolve("coverage-diagnostics.txt"), diagnostics, StandardCharsets.UTF_8);
        printSummary(results, duplicateClasses);
        System.out.println("\nReports written to " + output.toAbsolutePath());
    }
    
    // checkstyle: resume method length check

    // =====================================================
    // Jenkins access
    // =====================================================

    /**
     * Obtains the jobs from Jenkins.
     * 
     * @param url the Jenkins base URL
     * @param prefix the prefix to filter the jobs
     * @param excluded the predicate matching job names to exclude
     * @param httpGet the HTTP transport
     * @return the list of jobs found
     * @throws Exception if accessing Jenkins fails
     */
    private static List<Job> getJobs(String url, String prefix, Predicate<String> excluded, HttpGet httpGet)
            throws Exception {
        Document doc = getXml(url + "api/xml?tree=" + encode("jobs[name,url]"), httpGet);
        NodeList nodes = doc.getElementsByTagName("job");
        List<Job> result = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element job = (Element) nodes.item(i);
            String name = value(job, "name");
            String jobUrl = value(job, "url");
            if (name.startsWith(prefix) && !excluded.test(name)) {
                if (!jobUrl.endsWith("/")) {
                    jobUrl += "/";
                }
                result.add(new Job(name, jobUrl));
            }
        }
        result.sort(Comparator.comparing(Job::name));
        return result;
    }

    /**
     * Returns build information from {@code job} and reads build-related information from jenkins "jobs" directory.
     * 
     * @param job the job
     * @param home the Jenkins home directory
     * @param httpGet the HTTP transport
     * @return the collected build information
     * @throws Exception if network access/file access fail
     */
    private static Build getBuild(Job job, Path home, HttpGet httpGet) throws Exception {
        Document doc;
        try {
            doc = getXml(job.url() + "lastSuccessfulBuild/api/xml?tree=" + encode("number,timestamp"), httpGet);
        } catch (HttpError e) {
            if (e.status == 404) {
                return null;
            }
            throw e;
        }

        Element root = doc.getDocumentElement();
        long number = Long.parseLong(value(root, "number"));
        long timestamp = Long.parseLong(value(root, "timestamp"));
        Path jacoco = home.resolve("jobs").resolve(job.name()).resolve("builds").resolve(Long.toString(number))
                .resolve("jacoco");
        return new Build(job, number, timestamp, jacoco);
    }
    
    /**
     * Obtains XML from {@code url} using {@link #USER} and {@code #TOKEN} for authentication.
     * 
     * @param url the URL to query
     * @param httpGet the HTTP transport
     * @return the obtained XML document
     * @throws Exception if reading/parsing fails
     */
    private static Document getXml(String url, HttpGet httpGet) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("Accept", "application/xml").GET();

        if (USER != null && TOKEN != null) {
            String credentials = Base64.getEncoder()
                    .encodeToString((USER + ":" + TOKEN).getBytes(StandardCharsets.UTF_8));
            request.header("Authorization", "Basic " + credentials);
        }

        byte[] response = httpGet.get(request.build());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");

        try (InputStream in = new ByteArrayInputStream(response)) {
            return factory.newDocumentBuilder().parse(in);
        }
    }

    /**
     * Downloads a Jenkins response and converts unsuccessful status codes to HTTP errors.
     *
     * @param request the request to send
     * @return the response body
     * @throws IOException if the request fails
     * @throws InterruptedException if the request is interrupted
     */
    private static byte[] download(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<byte[]> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new HttpError(response.statusCode(), request.uri().toString());
        }
        return response.body();
    }

    // checkstyle: resume exception type check

    /**
     * Returns the text value of the first element named {@code name} in {@code element}.
     * 
     * @param element the element
     * @param name the name of the child element in {@code element}
     * @return the value
     * @throws IOException if there is no such element
     */
    private static String value(Element element, String name) throws IOException {
        NodeList nodes = element.getElementsByTagName(name);
        if (nodes.getLength() == 0) {
            throw new IOException("Missing XML element: " + name);
        }
        return nodes.item(0).getTextContent();
    }

    /**
     * Encodes {@code string} to UTF-8.
     * 
     * @param value the value to encode
     * @return the encoded value
     */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    // =====================================================
    // JaCoCo execution data and analysis
    // =====================================================

    /**
     * Finds exec files (in {@code execFiles}.
     * 
     * @param jacoco the JaCoCo path to search
     * @return the list of exec file paths
     * @throws IOException in case of I/O, file access issues
     */
    private static List<Path> findExecFiles(Path jacoco) throws IOException {
        Path dir = jacoco.resolve("execFiles");
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".exec")).sorted()
                .toList();
        }
    }

    /**
     * Returns whether {@code dir} has classes.
     * 
     * @param dir the directory to look into
     * @return {@code true} for classes, {@code false} else
     * @throws IOException in case of I/O, file access issues
     */
    private static boolean hasClasses(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return false;
        }
        try (var files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).anyMatch(p -> p.getFileName().toString().endsWith(".class"));
        }
    }

    /**
     * Analyzes the build from loader.
     * 
     * @param build the build
     * @param loader the loader to analyze
     * @return the analysis result
     * @throws IOException in case of I/O issues
     */
    private static Analysis analyze(Build build, ExecFileLoader loader) throws IOException {
        CoverageBuilder builder = new CoverageBuilder();
        Analyzer analyzer = new Analyzer(loader.getExecutionDataStore(), builder);
        analyzer.analyzeAll(build.jacoco().resolve("classes").toFile());
        return new Analysis(builder.getBundle(build.job().name()), builder.getClasses(), builder.getNoMatchClasses());
    }

    /**
     * Returns the counter based on the given {@code metric}.
     * 
     * @param node the coverage node
     * @param metric the metric (0=instructions, 1=branches, 2=lines, 3=complexity, 4=methods, 5=classes)
     * @return the counter (covered and missed)
     * @throws IllegalAccessError if {@code metric} is unknown
     */
    private static Counter counter(ICoverageNode node, int metric) {
        ICounter c = switch (metric) { // genAI: why no enum??
        case 0 -> node.getInstructionCounter();
        case 1 -> node.getBranchCounter();
        case 2 -> node.getLineCounter();
        case 3 -> node.getComplexityCounter();
        case 4 -> node.getMethodCounter();
        case 5 -> node.getClassCounter();
        default -> throw new IllegalArgumentException("Unknown metric: " + metric);
        };
        return new Counter(c.getCoveredCount(), c.getMissedCount());
    }

    /**
     * Adds a class mismatch diagnosis.
     * 
     * @param diagnostics the diagnostics collected as side effect of this method
     * @param project the project the analysis is running for
     * @param scope the scope to emit
     * @param analysis the analysis result to query
     */
    private static void addMismatches(List<String> diagnostics, String project, String scope, Analysis analysis) {
        for (IClassCoverage cls : analysis.mismatches()) {
            diagnostics.add("CLASS MISMATCH [" + scope + "]: " + project + ": " + cls.getName() + ", ID: "
                    + Long.toHexString(cls.getId()));
        }
    }

    /**
     * Validates the analysis results.
     * 
     * @param diagnostics the diagnostics collected as side effect of this method
     * @param project the project the analysis is running for
     * @param local the local analysis results
     * @param global the global analysis results
     */
    private static void validateAnalysis(List<String> diagnostics, String project, Analysis local, Analysis global) {
        for (int i = 0; i < METRICS.length; i++) {
            Counter l = counter(local.bundle(), i);
            Counter g = counter(global.bundle(), i);
            if (l.total() != g.total()) {
                diagnostics.add("DENOMINATOR MISMATCH: " + project + ": " + METRICS[i]);
            }
            if (g.covered() < l.covered()) {
                diagnostics.add("GLOBAL COVERAGE BELOW LOCAL: " + project + ": " + METRICS[i]);
            }
        }
    }

    /**
     * Loads archived Jacoco exec data, i.e., data that is not directly reported by a Jenkins task rather than archived.
     * 
     * @param buildDir the build directory
     * @param globalLoader the global loader to modify as a side effect
     * @return the number of archived exec data files loaded
     * @throws IOException in case of I/O issues
     */
    private static int loadArchivedExecData(Path buildDir, ExecFileLoader globalLoader) throws IOException {
        Path archiveDir = buildDir.resolve("archive");
        if (!Files.isDirectory(archiveDir)) {
            return 0;
        }

        List<Path> execFiles;
        try (var stream = Files.walk(archiveDir)) {
            execFiles = stream.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".exec"))
                    .sorted().toList();
        }
        for (Path execFile : execFiles) {
            globalLoader.load(execFile.toFile());
            System.out.println("Additional global execution data: " + execFile);
        }

        return execFiles.size();
    }

    // =====================================================
    // CSV output
    // =====================================================

    /**
     * Writes a CSV output file.
     * 
     * @param file the file to write
     * @param results the collected result
     * @param duplicateClasses whether duplicate classes shall be reported
     * @throws IOException in case of I/O issues
     */
    private static void writeCsv(Path file, List<Result> results, boolean duplicateClasses) throws IOException {
        String collectedAt = Instant.now().toString();
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {

            writer.write("collectedAt,project,build," + "buildTimestamp,status");

            for (String metric : METRICS) {
                writer.write("," + metric + "LocalCovered");
                writer.write("," + metric + "LocalMissed");
                writer.write("," + metric + "LocalPercentage");
                writer.write("," + metric + "GlobalCovered");
                writer.write("," + metric + "GlobalMissed");
                writer.write("," + metric + "GlobalPercentage");
                writer.write("," + metric + "Gain");
            }
            writer.newLine();

            for (Result result : results) {
                Build build = result.build();
                writer.write(csv(collectedAt));
                writer.write("," + csv(build.job().name()));
                writer.write("," + (build.number() < 0 ? "" : Long.toString(build.number())));
                writer.write("," + csv(build.timestamp() == 0 ? "" 
                    : Instant.ofEpochMilli(build.timestamp()).toString()));
                writer.write("," + csv(result.status()));

                for (int i = 0; i < METRICS.length; i++) {
                    if (result.local() == null) {
                        writer.write(",,,,,,,");
                    } else {
                        writeCounters(writer, counter(result.local().bundle(), i),
                                counter(result.global().bundle(), i));
                    }
                }
                writer.newLine();
            }

            writer.write(csv(collectedAt) + ",\"TOTAL\",,,");

            boolean hasReports = results.stream().anyMatch(r -> r.local() != null);
            if (duplicateClasses || !hasReports) {
                writer.write(duplicateClasses ? "DUPLICATE_CLASSES" : "NO_REPORTS");
                for (int i = 0; i < METRICS.length; i++) {
                    writer.write(",,,,,,,");
                }
            } else {
                writer.write("AGGREGATE");
                for (int i = 0; i < METRICS.length; i++) {
                    writeCounters(writer, aggregate(results, i, false), aggregate(results, i, true));
                }
            }

            writer.newLine();
        }
    }

    /**
     * Writes the counters as CSV.
     * 
     * @param writer the target writer
     * @param local the local counter
     * @param global the global counter
     * @throws IOException in case of I/O issues
     */
    private static void writeCounters(BufferedWriter writer, Counter local, Counter global) throws IOException {
        writer.write("," + local.covered());
        writer.write("," + local.missed());
        writer.write("," + format(local.percentage()));
        writer.write("," + global.covered());
        writer.write("," + global.missed());
        writer.write("," + format(global.percentage()));
        writer.write("," + format(global.percentage() - local.percentage()));
    }

    /**
     * Aggregates for a given {@code metric}.
     * 
     * @param results the results to aggregate
     * @param metric the metric, see {@link #counter(ICoverageNode, int)} for values.
     * @param global whether global or local values shall be aggregated
     * @return the aggregated result
     */
    private static Counter aggregate(List<Result> results, int metric, boolean global) {
        Counter total = new Counter(0, 0);
        for (Result result : results) {
            Analysis analysis = global ? result.global() : result.local();
            if (analysis != null) {
                total = total.add(counter(analysis.bundle(), metric));
            }
        }
        return total;
    }

    /**
     * Formats a value for CSV.
     * 
     * @param value the value
     * @return the formatted value
     */
    private static String csv(String value) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    /**
     * Formats a double value.
     * 
     * @param value the value to format
     * @return the formatted value
     */
    private static String format(double value) {
        return Double.isNaN(value) ? "" : String.format(Locale.ROOT, "%.2f", value);
    }

    // =====================================================
    // Standard JaCoCo XML reports
    // =====================================================

    /**
     * Writes a standard JaCoCo XML report.
     * 
     * @param file the file to write to
     * @param results the results
     * @param localLoaders the local loaders
     * @param globalLoader the global loader
     * @param global whether global or local results shall be written
     * @throws IOException if I/O fails
     */
    private static void writeXml(Path file, List<Result> results, Map<Build, ExecFileLoader> localLoaders,
            ExecFileLoader globalLoader, boolean global) throws IOException {

        try (OutputStream out = Files.newOutputStream(file)) {
            XMLFormatter formatter = new XMLFormatter();
            IReportVisitor visitor = formatter.createVisitor(out);

            // Session and execution metadata for all
            // contributing test runs.
            visitor.visitInfo(globalLoader.getSessionInfoStore().getInfos(),
                    globalLoader.getExecutionDataStore().getContents());

            IReportGroupVisitor root = visitor.visitGroup(global ? "Global coverage" : "Local coverage");
            for (Result result : results) {
                Analysis analysis = global ? result.global() : result.local();
                if (analysis == null) {
                    continue;
                }
                Build build = result.build();
                Path sources = build.jacoco().resolve("sources");
                ISourceFileLocator locator = new DirectorySourceFileLocator(sources.toFile(), "UTF-8", 4);
                IReportGroupVisitor project = root.visitGroup(build.job().name());
                project.visitBundle(analysis.bundle(), locator);
            }
            visitor.visitEnd();
        }
    }

    // =====================================================
    // Console summary
    // =====================================================

    /**
     * Prints a console summary.
     * 
     * @param results the results
     * @param duplicateClasses whether duplicate classes shall be reported
     */
    private static void printSummary(List<Result> results, boolean duplicateClasses) {
        long analyzed = results.stream().filter(r -> r.local() != null).count();

        System.out.println("\nCoverage summary");
        System.out.println("----------------");
        System.out.println("Selected projects: " + results.size());
        System.out.println("Analyzed projects: " + analyzed);
        System.out.println("Excluded projects: " + (results.size() - analyzed));

        if (duplicateClasses) {
            System.out.println("WARNING: Duplicate production classes.");
            System.out.println("Aggregate suppressed; see diagnostics.");
            return;
        }

        if (analyzed == 0) {
            System.out.println("No coverage reports available.");
            return;
        }

        System.out.printf("%-14s %12s %12s %12s%n", "Metric", "Local (%)", "Global (%)", "Gain (pp)");

        for (int i = 0; i < METRICS.length; i++) {
            Counter local = aggregate(results, i, false);
            Counter global = aggregate(results, i, true);
            System.out.printf("%-14s %12s %12s %12s%n", METRICS[i], format(local.percentage()),
                format(global.percentage()), format(global.percentage() - local.percentage()));
        }
    }
    
}
