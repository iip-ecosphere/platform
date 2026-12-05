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

package de.iip_ecosphere.platform.tools.maven.invoker;

import java.io.File;
import java.io.PrintStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.apache.commons.io.FileUtils;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.shared.invoker.CommandLineConfigurationException;
import org.apache.maven.shared.invoker.DefaultInvocationRequest;
import org.apache.maven.shared.invoker.InvocationOutputHandler;
import org.apache.maven.shared.invoker.InvocationRequest;
import org.apache.maven.shared.invoker.InvocationResult;
import org.apache.maven.shared.invoker.Invoker;
import org.apache.maven.shared.invoker.MavenCommandLineBuilder;
import org.apache.maven.shared.invoker.MavenInvocationException;
import org.apache.maven.shared.model.fileset.FileSet;

import de.iip_ecosphere.platform.tools.maven.python.FileChangeDetector;
import de.iip_ecosphere.platform.tools.maven.python.FilesetUtils;
import de.iip_ecosphere.platform.tools.maven.python.Logger;

/**
 * Maven POM invoker plugin. This plugin is largely inspired by the maven-invoker plugin.
 * 
 * @author Holger Eichelberger, SSE
 */
public class AbstractInvokerMojo extends AbstractMojo implements Logger { // AbstractLoggingMojo is incompatible

    @Parameter(defaultValue = "${project}", readonly = true)
    private MavenProject project;

    @Parameter(required = true)
    private List<String> invokeGoals;

    @Parameter
    private List<String> invokeProfiles;

    @Parameter
    private List<SystemProperty> systemProperties;

    /**
     * The local repository for caching artifacts.
     */
    @Parameter(defaultValue = "${settings.localRepository}" )
    private File localRepositoryPath;

    /**
     * Flag to enable show mvn version used for running its (cli option : -V,--show-version ).
     */
    @Parameter(defaultValue = "false" )
    private boolean showVersion;

    /**
     * Whether to show errors in the build output.
     */
    @Parameter(defaultValue = "true" )
    private boolean showErrors;

    /**
     * The <code>JAVA_HOME</code> environment variable to use for forked Maven invocations. Defaults to the current Java
     * home directory.
     */
    @Parameter
    private File javaHome;

    /**
     * The home directory of the Maven installation to use for the forked builds. Defaults to the current Maven
     * installation.
     */
    @Parameter
    private File mavenHome;

    /**
     * mavenExecutable can either be a file relative to <code>${maven.home}/bin/</code>, test project workspace
     * or an absolute file.
     */
    @Parameter
    private File mavenExecutable;

    @Parameter(defaultValue = "0")
    private int timeoutInSeconds;
    
    @Parameter
    private File pom;
    
    @Parameter(defaultValue = "${session.offline}")
    private boolean offline;

    @Parameter(defaultValue = "${session.request}")
    private MavenExecutionRequest execRequest;

    @Parameter(property = "okto.mvn.home", required = false) 
    private String oktoMvnHome;

    @Parameter(property = "maven.invoker.skip", required = false) 
    private boolean skip;

    @Parameter(property = "skipInvocation", required = false, defaultValue = "false") 
    private boolean skipInvocation;
    
    @Parameter(property = "skipTests", required = false, defaultValue = "false") 
    private String skipTests;

    @Parameter(property = "jacoco.skip", required = false, defaultValue = "false") 
    private String skipJacoco;    
    
    @Parameter(property = "maven.test.skip", required = false, defaultValue = "false") 
    private boolean mavenTestSkip;

    @Parameter(property = "unpack.force", required = false, defaultValue = "false") 
    private boolean unpackForce;

    @Parameter(property = "configuration.force", required = false, defaultValue = "false") 
    private boolean configForce;

    @Parameter(property = "disableJava", defaultValue = "false") 
    private boolean disableJava;

    @Parameter(property = "disableJavaTests", defaultValue = "false") 
    private boolean disableJavaTests;

    @Parameter(property = "disableTests", defaultValue = "false") 
    private boolean disableTests;

    @Parameter(property = "disableAppTests", defaultValue = "false") 
    private boolean disableAppTests;

    @Parameter(property = "disablePython", defaultValue = "false") 
    private boolean disablePython;

    @Parameter(property = "disablePythonTests", defaultValue = "false") 
    private boolean disablePythonTests;

    @Parameter(property = "disableBuild", defaultValue = "false") 
    private boolean disableBuild;

    @Parameter(property = "python-compile.hashDir", defaultValue = "") 
    private String pythonCompileHashDir;

    @Parameter(property = "maven.javadoc.skip", defaultValue = "false") 
    private boolean mavenJavadocSkip;

    @Parameter(property = "omitProperties", defaultValue = "false") 
    private boolean omitProperties;

    @Parameter(property = "maven.assembly.skip", defaultValue = "false") 
    private boolean mavenAssemblySkip;

    @Parameter(property = "maven.source.skip", defaultValue = "false") 
    private boolean mavenSourceSkip;

    @Parameter(property = "maven.build.cache.enabled")
    private String mavenBuildCacheEnabled;

    @Parameter(property = "enableJavadoc", defaultValue = "false") 
    private boolean enableJavadoc;

    @Parameter(property = "invoker.debug", defaultValue = "false") 
    private boolean debug;

    @Parameter(property = "invoker.skipIfExists", defaultValue = "") 
    private File skipIfExists;

    @Parameter(property = "invoker.executeIfExists", defaultValue = "") 
    private File executeIfExists;

    @Parameter(property = "iip.ciBuildId", defaultValue = "") 
    private String buildId;

    @Parameter(property = "aether.remoteRepositoryFilter.prefixes.basedir", defaultValue = "") 
    private String pfxBasedir;

    @Parameter(property = "aether.remoteRepositoryFilter.prefixes.resolvePrefixFiles", defaultValue = "") 
    private String resolvePfxFs;

    @Parameter(property = "aether.remoteRepositoryFilter.prefixes.verifyDenied", defaultValue = "") 
    private String verifyDenied;
    
    @Parameter(property = "aether.artifactResolver.existenceCheckRelabel", defaultValue = "") 
    private String existenceCheckRelabel;

    @Parameter(property = "touch.passJava", defaultValue = "") 
    private String touchPassJava;
    
    @Parameter(property = "mdep.incrementalIndex", defaultValue = "") 
    private String incrementalIndex;

    @Parameter(property = "inCI", defaultValue = "") 
    private String inCI;

    @Parameter(property = "test.exec.args", defaultValue = "") 
    private String testExecArgs;

    @Parameter(property = "test.exec.regEx", defaultValue = "") 
    private String testExecRegex;
    
    @Parameter(property = "maven.resolver.validation", defaultValue = "") 
    private String resolverValidation;
    
    @Parameter(property = "iip.tests", defaultValue = "") 
    private String iipTests;

    @Parameter(property = "okto.test.easy.model.parent", defaultValue = "") 
    private String oktoModelParent;
    
    @Parameter(property = "easy.docker.failOnError")
    private String easyDockerFailOnError;
    
    @Parameter(property = "easy.docker.skip")
    private String easyDockerSkip;

    @Parameter(property = "configuration.tracingLevel")
    private String configTracingLevel;
    
    @Parameter(property = "configuration.skipMapDashboard")
    private String configSkipMapDashboard;

    @Parameter(property = "iip.unpackResources") 
    private String unpackResources;
    
    @Parameter(property = "skipGenerateSources")
    private String skipGenerateSources;

    @Parameter(property = "profile")
    private boolean profile; // is maven-profiler active?

    /**
     * A specific <code>fileSet</code> rule to select files and directories.
     */
    @Parameter(required = false)
    private FileSet changeTracking;

    @Parameter(required = false)
    private String changeTrackingHashFile;

    @Parameter(property = "invoker.touchIfExecuted", required = false, defaultValue = "") 
    private File touchIfExecuted;
    
    @Parameter
    private Map<String, String> environmentVariables = new HashMap<>();

    @Component
    private Invoker invoker;
    
    private boolean enabled = true;
    
    /**
     * Disables the execution.
     */
    public void disable() {
        enabled = false;
    }

    /**
     * Creates a basic invocation request by taking over data.
     * 
     * @return the request
     */
    private InvocationRequest createBasicInvocationRequest() {
        final InvocationRequest request = new DefaultInvocationRequest();
        request.setBatchMode(true);
        request.setLocalRepositoryDirectory(localRepositoryPath);
        request.setShowErrors(showErrors);
        request.setShowVersion(showVersion);
        request.setJavaHome(javaHome);
        request.setMavenHome(mavenHome);
        request.setGoals(invokeGoals);
        request.setProfiles(invokeProfiles);
        request.setOffline(offline);
        request.setDebug(debug);        
        request.setMavenExecutable(mavenExecutable);
        request.setTimeoutInSeconds(timeoutInSeconds);

        String opts = request.getMavenOpts();
        String opens = "--add-opens=java.xml/com.sun.org.apache.xerces.internal.dom=ALL-UNNAMED";
        request.setMavenOpts((opts == null || opts.isBlank()) ? opens : opts + " " + opens);
        
        return request;
    }
    
    /**
     * Creates the actual invocation request.
     * 
     * @return the request
     * @see #createBasicInvocationRequest()
     * @see #passThroughSysProperties(InvocationRequest)
     * @see #passThroughEnvSettings(InvocationRequest)
     */
    private InvocationRequest createInvocationRequest() {
        final InvocationRequest request = createBasicInvocationRequest();
        passThroughSysProperties(request);
        passThroughEnvSettings(request);
        File pomFile = pom;
        if (null == pomFile) {
            pomFile = project.getFile();
        }
        getLog().info("Actual POM: " + pomFile);
        request.setBaseDirectory(pomFile.getParentFile());
        request.setPomFile(pomFile);
        return request;
    }
    
    /**
     * Passes through selected system properties.
     * 
     * @param request the request to modify as a side effect
     */
    private void passThroughSysProperties(final InvocationRequest request) {
        Properties sysProperties = new Properties();
        if (null != systemProperties) {
            for (SystemProperty prop : systemProperties) {
                if (null != prop.getKey() && null != prop.getValue()) {
                    sysProperties.put(prop.getKey(), prop.getValue());
                } else {
                    getLog().error("Skipping property " + prop.getKey() + "=" + prop.getValue() 
                        + " as either key or value are not given");
                }
            }
        }
        if (!omitProperties) {
            boolean value = (!enableJavadoc || mavenJavadocSkip);
            request.addShellEnvironment("MAVEN_ARGS", "-Dmaven.javadoc.skip=" + value); // pass on 2 mvn levels
            for (Map.Entry<String, String> ent : environmentVariables.entrySet()) {
                sysProperties.put(ent.getKey(), ent.getValue());
            }
            sysProperties.put("maven.javadoc.skip", String.valueOf(value));
            sysProperties.put("assembly.skipAssembly", String.valueOf(mavenAssemblySkip));
            sysProperties.put("maven.source.skip", String.valueOf(mavenSourceSkip));
            if (unpackForce && !sysProperties.containsKey("unpack.force")) {
                sysProperties.put("unpack.force", "true");
            }
            if (configForce && !sysProperties.containsKey("configuration.force")) {
                sysProperties.put("configuration.force", "true");
            }
            value = (disableJava || disableBuild);
            sysProperties.put("maven.main.skip", String.valueOf(value));
            sysProperties.put("maven.javadoc.skip", String.valueOf(value));
            if (null == skipTests) {
                value = mavenTestSkip;
            } else {
                value = Boolean.valueOf(skipTests);
            }
            value |= disableJava || disableJavaTests;
            value |= disableBuild || disableTests;
            sysProperties.put("maven.test.skip", String.valueOf(value));
            sysProperties.put("skipTests", String.valueOf(value)); // maven.test.skip might be sufficient
            sysProperties.put("jacoco.skip", String.valueOf(skipJacoco));
            setAsProperty(sysProperties, "maven.build.cache.enabled", mavenBuildCacheEnabled);
            setAsProperty(sysProperties, "easy.docker.failOnError", easyDockerFailOnError);
            setAsProperty(sysProperties, "easy.docker.skip", easyDockerSkip);
            setAsProperty(sysProperties, "configuration.tracingLevel", configTracingLevel);
            setAsProperty(sysProperties, "configuration.skipMapDashboard", configSkipMapDashboard);
            setAsProperty(sysProperties, "configuration.skipGenerateSources", skipGenerateSources);
            setAsProperty(sysProperties, "iip.unpackResources", unpackResources);
            value = disablePython || disableBuild;
            sysProperties.put("python-compile.skip", String.valueOf(value));
            value = disablePython || disableBuild || disableTests;
            sysProperties.put("python-test.skip", String.valueOf(value));
            value = disablePythonTests;
            sysProperties.put("python-test.skip", String.valueOf(value));
            value = disableAppTests || disableTests;
            sysProperties.put("configuration.testApp.skip", String.valueOf(value));
        }
        setPropertyIfDefined(sysProperties, "iip.ciBuildId", buildId); // CI defined build id for time collector
        setPropertyIfDefined(sysProperties, "iip.tests", iipTests); // CI defined build id for model tests
        setPropertyIfDefined(sysProperties, "okto.test.easy.model.parent", oktoModelParent);
        setPropertyIfDefined(sysProperties, "okto.mvn.home", oktoMvnHome);
        setPropertyIfDefined(sysProperties, "aether.remoteRepositoryFilter.prefixes.basedir", pfxBasedir);
        setPropertyIfDefined(sysProperties, "aether.remoteRepositoryFilter.prefixes.resolvePrefixFiles", resolvePfxFs);
        setPropertyIfDefined(sysProperties, "aether.remoteRepositoryFilter.prefixes.verifyDenied", verifyDenied);
        setPropertyIfDefined(sysProperties, "aether.artifactResolver.existenceCheckRelabel", existenceCheckRelabel);
        setPropertyIfDefined(sysProperties, "touch.passJava", touchPassJava);
        setPropertyIfDefined(sysProperties, "mdep.incrementalIndex", incrementalIndex);
        setPropertyIfDefined(sysProperties, "inCI", inCI);
        setPropertyIfDefined(sysProperties, "test.exec.args", testExecArgs);
        setPropertyIfDefined(sysProperties, "test.exec.regEx", testExecRegex);
        setPropertyIfDefined(sysProperties, "maven.resolver.validation", resolverValidation);
        String hashDir = pythonCompileHashDir;
        if (null == hashDir || hashDir.length() == 0) {
            hashDir = project.getBuild().getDirectory();
        }
        sysProperties.put("python-compile.hashDir", hashDir);
        request.addShellEnvironment("PYTHON_COMPILE_HASHDIR", hashDir); // invoker -D not correct?, pass on 2 mvn levels
        request.setProperties(sysProperties);
        getLog().info("Setting sys properties " + request.getProperties());
    }
    
    /**
     * Sets {@code value} as value of the property {@code key} in {@code properties} if {@code value} is defined, 
     * i.e., not <b>null</b> and not empty.
     * 
     * @param properties the properties to modify
     * @param key the property key
     * @param value the property value, may be empty or <b>null</b> to be ignored
     */
    private void setPropertyIfDefined(Properties properties, String key, String value) {
        if (value != null && value.length() > 0) { // CI defined build id for time collector
            properties.put(key, value);
        }
    }
    
    /**
     * An implementation of InvocationOutputHandler that captures the output 
     * and echoes it to a {@link PrintStream}.
     */
    private static class CapturingOutputHandler implements InvocationOutputHandler {
        
        private final PrintStream echoStream;
        private boolean indicatesBuildFailure;

        /**
         * Creates an instance.
         * 
         * @param echoStream the stream to echo the captured output to
         */
        public CapturingOutputHandler(PrintStream echoStream) {
            this.echoStream = echoStream;
        }

        @Override
        public void consumeLine(String line) {
            echoStream.println(line);
            line.contains("BUILD FAILURE");
        }
        
        /**
         * Whether the log indicates a build failure.
         * 
         * @return {@code true} for build failure, {@code false} else
         */
        public boolean indicatesBuildFailure() {
            return indicatesBuildFailure;
        }
        
    }    

    /**
     * If {@code value} is not <b>null</b>, set {@code value} for {@code key} in {@code sysProperties}.
     * 
     * @param sysProperties the system properties to modify
     * @param key the properties key
     * @param value the value, may be <b>null</b> to ignore the call
     */
    private void setAsProperty(Properties sysProperties, String key, String value) {
        if (value != null) {
            sysProperties.put(key, value);
        }
    }
    
    /**
     * Passes through selected system environment settings.
     * 
     * @param request the request to modify as a side effect
     */
    private void passThroughEnvSettings(final InvocationRequest request) {
        String settings = System.getenv("MAVEN_SETTINGS_PATH");
        if (settings != null && !new File(settings).exists()) { // given but does not exist -> not set
            settings = null;
        }
        if (null == settings) {
            if (null != execRequest.getGlobalSettingsFile() && execRequest.getGlobalSettingsFile().exists()) {
                getLog().info("Taking over global settings file " + execRequest.getGlobalSettingsFile());
                request.setGlobalSettingsFile(execRequest.getGlobalSettingsFile());
            }
            if (null != execRequest.getUserSettingsFile() && execRequest.getUserSettingsFile().exists()) {
                getLog().info("Taking over user settings file " + execRequest.getUserSettingsFile());
                request.setUserSettingsFile(execRequest.getUserSettingsFile());
            }
            File tmp = execRequest.getUserSettingsFile();
            /*if (null == settings) { // overrides with that from maven installation, often empty :/
                tmp = execRequest.getGlobalSettingsFile();
            }*/
            if (null != tmp && tmp.exists()) {
                settings = tmp.getAbsolutePath();
            }
        } else {
            request.setUserSettingsFile(new File(settings));
            getLog().info("User settings file  " + request.getUserSettingsFile());
        }
        if (null != settings) {
            request.addShellEnvironment("MAVEN_SETTINGS_PATH", settings);
            getLog().info("Passing on env settings " + request.getShellEnvironments());
        }
    }
    
    /**
     * Returns the change tracking file set.
     * 
     * @return the change tracking file set, if not specified a default one
     */
    private FileSet getChangeTrackingFileSet() {
        FileSet result = changeTracking;
        if (null == result) {
            result = new FileSet();
            result.setDirectory(".");
            result.addInclude("src/**/*.java");
            result.addInclude("src/**/*.py");
            result.addInclude("pom.xml");
            result.addInclude("**/*.yml");
            result.addInclude("**/*.yaml");
            result.addInclude("**/*.json");
        }
        return result;
    }
    
    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip || skipInvocation) {
            return;
        }
        CapturingOutputHandler outputHandler = new CapturingOutputHandler(System.out);
        final InvocationRequest request = createInvocationRequest();
        request.setOutputHandler(outputHandler);
        boolean enableOnSkip = null == skipIfExists ? true : !skipIfExists.exists(); 
        boolean enableOnExecute = null == executeIfExists ? false : executeIfExists.exists(); 
        boolean enableOnFile = enableOnSkip || enableOnExecute; 
        
        List<File> trackedFiles = null;
        if (null != changeTrackingHashFile && changeTrackingHashFile.length() > 0) {
            File hashFile = FileChangeDetector.getHashFileInTarget(project, changeTrackingHashFile);
            trackedFiles = FilesetUtils.listFiles(getChangeTrackingFileSet(), false);
            FileChangeDetector fcd = new FileChangeDetector(hashFile, this, "invoker");
            fcd.readHashFile();
            trackedFiles = fcd.checkHashes(trackedFiles);
            fcd.writeHashFile();
        }
        boolean enableOnChangeTracking = trackedFiles != null && trackedFiles.size() > 0; 
        
        if (enabled && (enableOnFile || enableOnChangeTracking)) {
            try {
                getLog().info(">>> Maven invoker: Using MAVEN_OPTS: " + request.getMavenOpts());
                getLog().info(">>> Executing: " + new MavenCommandLineBuilder().build(request));
            } catch (CommandLineConfigurationException ex) {
                getLog().debug("Failed to display command line: " + ex.getMessage());
            }

            try {
                InvocationResult result = invoker.execute(request);
                if (result.getExecutionException() != null) {
                    throw new MojoExecutionException( "The Maven invocation failed. "
                        + result.getExecutionException().getMessage());
                } else if (result.getExitCode() != 0) {
                    throw new MojoExecutionException( "The Maven invocation failed. Exit code: " 
                        + result.getExitCode());
                } else if (outputHandler.indicatesBuildFailure()) {
                    throw new MojoExecutionException( "The Maven invocation failed (indicated by log). "
                        + result.getExecutionException().getMessage());
                }
            } catch (MavenInvocationException ex) {
                getLog().debug("Error invoking Maven: " + ex.getMessage(), ex);
                throw new MojoExecutionException( "Maven invocation failed. " + ex.getMessage());
            }
            FilesetUtils.touch(skipIfExists, getLog());
            FilesetUtils.touch(touchIfExecuted, getLog());
            FileUtils.deleteQuietly(executeIfExists);
            getLog().info("<<< Maven invoker completed");
        } else {
            FileUtils.deleteQuietly(touchIfExecuted);
            if (enabled) {
                if (!enableOnSkip) {
                    getLog().info("Maven invoker skipped as " + skipIfExists + " exists.");
                } else if (!enableOnChangeTracking && !enableOnExecute) {
                    getLog().info("Maven invoker skipped as tracked files did not change.");
                }
            } else {
                getLog().info("Maven invoker disabled, not executing.");
            }
        }
        if (profile) { // quick solution so that last inner report is not overridden by outer report
            try {
                final long wait = 1100;
                getLog().info("For maven-profiler: Delaying execution by " + wait + "ms");
                Thread.sleep(wait);
            } catch (InterruptedException e) {
            }
        }
    }
    
    @Override
    public void warn(String warning) {
        getLog().warn(warning);
    }

    @Override
    public void error(String error) {
        getLog().error(error);
    }
    
    @Override
    public void error(Throwable throwable) {
        getLog().error(throwable);
    }

    @Override
    public void info(String info) {
        getLog().info(info);
    }
    
}
