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

package de.iip_ecosphere.platform.examples;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import de.iip_ecosphere.platform.services.environment.Starter;
import de.iip_ecosphere.platform.services.spring.DescriptorUtils;
import de.iip_ecosphere.platform.services.spring.ServerManager;
import de.iip_ecosphere.platform.services.spring.SpringCloudArtifactDescriptor;
import de.iip_ecosphere.platform.services.spring.SpringCloudServiceSetup;
import de.iip_ecosphere.platform.services.spring.SpringInstances;
import de.iip_ecosphere.platform.services.spring.yaml.YamlArtifact;
import de.iip_ecosphere.platform.support.CollectionUtils;
import de.iip_ecosphere.platform.support.FileUtils;
import de.iip_ecosphere.platform.support.iip_aas.ActiveAasBase.NotificationMode;
import de.iip_ecosphere.platform.support.setup.CmdLine;
import de.iip_ecosphere.platform.support.net.NetworkManagerFactory;
import de.iip_ecosphere.platform.support.plugins.CurrentClassloaderPluginSetupDescriptor;
import de.iip_ecosphere.platform.support.plugins.PluginManager;

/**
 * Spring Cloud Stream emulating startup code. Considers system properties ({@value Starter#PROPERTY_JAVA8} 
 * and {@value #PROPERTY_ARGS}) as well as command line arguments {@value #ARG_BROKER_PORT} (broker port to use) 
 * and {@link #ARG_STOP} (auto-stop time in ms). In contrast to a startup of an application with the platform
 * and the service manager, services are started here in default startup sequence (sinks, transformers/monitors, 
 * sources) without considering their dependencies. Testing input shall consider a certain startup time before 
 * causing actions.
 * 
 * @author Holger Eichelberger, SSE
 * @author ChatGPT codex
 */
public class SpringStartup {
    
    // no logger in here, may collide/be superseded by broker logging (Apache qpid-j)
    
    public static final String PROPERTY_ARGS = "iip.springStart.args";
    public static final String ARG_BROKER_PORT = "iip.test.brokerPort";
    public static final int DFLT_BROKER_PORT = 8883;
    public static final String ARG_STOP = "iip.test.stop";
    
    private static final long SHUTDOWN_GRACE_SECONDS = 10;

    private static boolean enableUpdates = true;

    /**
     * Checks a running child process from the test thread. [testing]
     *
     * @author ChatGPT codex
     */
    @FunctionalInterface
    public interface ProcessCheck {

        /**
         * Checks the child process. [testing]
         *
         * @param process the child process
         * @throws InterruptedException if waiting for output is interrupted
         */
        void run(Process process) throws InterruptedException;
    }

    /**
     * Main program to start the application. Takes into account additional args via system
     * property {@value #PROPERTY_ARGS} to allow for maven basic execution with fixed parameters in POM 
     * and additional arguments passed in via {@value #PROPERTY_ARGS}.
     * 
     * @param args the command line arguments; the first is the artifact file to start, the remaining is passed on 
     *     to Spring
     */
    public static void main(String[] args) {
        String sysArgs = System.getProperty(PROPERTY_ARGS, null);
        if (null != sysArgs) {
            List<String> tmp = CollectionUtils.toList(args);
            if (sysArgs.startsWith("\"") && sysArgs.endsWith("\"") && sysArgs.length() > 1) {
                sysArgs = sysArgs.substring(1, sysArgs.length() - 1);
            }
            CollectionUtils.addAll(tmp, CmdLine.toArgs(sysArgs));
            args = tmp.toArray(new String[0]);
        }
        start(args);
    }
    
    /**
     * Starts the application. Used from generated templates. Do not change signature.
     * 
     * @param args the command line arguments; the first is the artifact file to start, the remaining is passed on 
     *     to Spring
     */
    public static final void start(String... args) {
        if (args.length > 0) {
            System.out.println("Artifact args: " + Arrays.toString(args));
            File f = new File(args[0]);
            String[] restArgs = new String[args.length - 1];
            for (int i = 1; i < args.length; i++) {
                restArgs[i - 1] = args[i];
            } 
            SpringStartup.start(f, restArgs);
        }
    }
    
    /**
     * Starts the application. Used from examples. Do not change signature.
     * 
     * @param artifact the artifact file (JAR/ZIP) containing the application
     * @param args the command line arguments
     */
    public static void start(File artifact, String... args) {
        start(artifact, true, null, args);
    }
    
    /**
     * Retrieves the AAS notification mode from cmd line argument {@link Starter#ARG_AAS_NOTIFICATION} and adds
     * it to {@code cmdArgs}.
     *  
     * @param args the command line arguments
     * @param cmdArgs the command line arguments to be modified as a side effect
     * @see Starter#setAasNotificationMode(String[], NotificationMode)
     */
    private static void addAasNotificationMode(String[] args, List<String> cmdArgs) {
        NotificationMode mode = Starter.setAasNotificationMode(args, NotificationMode.NONE);
        if (null != mode) {
            cmdArgs.add(CmdLine.composeArgument(Starter.ARG_AAS_NOTIFICATION, mode.name()));
        }
    }
    
    /**
     * If given in {@code args}, adds {@link Starter#PARAM_IIP_APP_ID} to {@code cmdArgs}.
     * 
     * @param args the command line arguments
     * @param cmdArgs the command line arguments to be modified as a side effect
     */
    private static void addAppId(String[] args, List<String> cmdArgs) {
        String appId = CmdLine.getArg(args, Starter.PARAM_IIP_APP_ID, "");
        if (appId.length() > 0) {
            cmdArgs.add(CmdLine.composeArgument(Starter.PARAM_IIP_APP_ID, appId));
        }
    }

    /**
     * If given in {@code args}, adds {@link Starter#IIP_APP_NOAAS} to {@code cmdArgs}.
     * 
     * @param args the command line arguments
     * @param cmdArgs the command line arguments to be modified as a side effect
     */
    private static void addNoAas(String[] args, List<String> cmdArgs) {
        String noAas = CmdLine.getArg(args, Starter.IIP_APP_NOAAS, "");
        if (noAas.length() > 0) {
            cmdArgs.add(CmdLine.composeArgument(Starter.IIP_APP_NOAAS, noAas));
        }
    }

    /**
     * Starts the application. Considers system property {@value Starter#PROPERTY_JAVA8} as java binary for Java 8 if 
     * not running under Java 8.
     * 
     * @param artifact the artifact file (JAR/ZIP) containing the application
     * @param doExit whether at the end of the timing if a timeout is given by {@code args} the JVM shall be shut down
     * @param procCfg a configurer for the process being generated, may be <b>null</b> for none
     * @param args the command line arguments
     */
    public static void start(File artifact, boolean doExit, Consumer<ProcessBuilder> procCfg, String... args) {
        try {
            start(artifact, doExit, procCfg, null, args);
        } catch (ExecutionException | InterruptedException | IOException e) {
            System.err.println("Running the app: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }

    /**
     * Runs the application while a test checks the child process. [testing]
     *
     * @param artifact the application artifact
     * @param procCfg the process builder configuration
     * @param check the checks to run while the child is alive
     * @param args the command line arguments
     * @throws InterruptedException if waiting for the child is interrupted
     * @throws IOException if the child or its associated servers cannot be started
     */
    public static void startForTest(File artifact, Consumer<ProcessBuilder> procCfg, ProcessCheck check, String... args)
        throws IOException, InterruptedException {
        try {
            start(artifact, false, procCfg, Objects.requireNonNull(check), args);
        } catch (ExecutionException e) {
            throw new IOException("Cannot start servers for " + artifact, e);
        }
    }

    /**
     * Starts the associated servers and launches the application with the configured wait behavior.
     *
     * @param artifact the application artifact
     * @param doExit whether a timed stop also exits the JVM for a regular launch
     * @param procCfg the process builder configuration, may be {@code null} to inherit I/O
     * @param check the live test checks, may be {@code null} for a regular launch
     * @param args the command line arguments
     * @throws ExecutionException if server startup fails
     * @throws InterruptedException if waiting for the child is interrupted
     * @throws IOException if the child cannot be started
     */
    private static void start(File artifact, boolean doExit, Consumer<ProcessBuilder> procCfg,
        ProcessCheck check, String... args) throws ExecutionException, InterruptedException, IOException {
        String brokerHost = "localHost";
        int adminPort = -1; // ephemeral
        String serviceProtocol = "";

        enableUpdates = CmdLine.getBooleanArg(args, Starter.PARAM_IIP_TEST_WATCH, enableUpdates);
        File origArtifact = artifact;
        artifact = relocateForUpdates(artifact);
        loadPlugins(origArtifact, args);
        System.setProperty(NetworkManagerFactory.PROPERTY, PersistentLocalNetworkManagerDescriptor.class.getName());
        System.out.println("Spring artifact: " + artifact);
        System.out.println("Spring Startup with args: " + Arrays.toString(args));
        System.out.println("Runtime service updates: " + enableUpdates);
        System.out.println("System environment: " + System.getenv());
        System.out.println("JVM properties: " + System.getProperties());

        SpringInstances.setConfig(new SpringCloudServiceSetup());
        Starter.considerInstalledDependencies(); // if there, transported by createStandalineCommandArgs
        int brokerPort = CmdLine.getIntArg(args, ARG_BROKER_PORT, DFLT_BROKER_PORT);
        int stop = CmdLine.getIntArg(args, ARG_STOP, 0);
        ServerManager serverMgr = new ServerManager(() -> NetworkManagerFactory.getInstance()); // local, no AAS
        final Collection<SpringCloudArtifactDescriptor> artDesc = getArtifacts(artifact);
        try {
            serverMgr.startServers(null, artDesc);
            System.out.println("Command line for artifact: " + artifact);
            List<String> cmdLine = DescriptorUtils.createStandaloneCommandArgs(artifact, brokerPort, 
                brokerHost, adminPort, serviceProtocol);
            addAasNotificationMode(args, cmdLine);
            addAppId(args, cmdLine);
            addNoAas(args, cmdLine);
            addFileTracker(origArtifact, cmdLine);
            System.out.println("Starting with arguments: " + cmdLine);
            ProcessBuilder builder = new ProcessBuilder(cmdLine);
            if (null != procCfg) {
                procCfg.accept(builder);
            } else {
                builder.inheritIO();
            }
            if (null != check) {
                Process proc = builder.start();
                try {
                    check.run(proc);
                } finally {
                    proc.destroyForcibly();
                    proc.onExit().join();
                }
            } else {
                Runnable stopServers = () -> serverMgr.stopServers(artDesc);
                Runtime.getRuntime().addShutdownHook(new Thread(stopServers));
                waitForProcess(builder.start(), stop, doExit, stopServers);
            }
        } finally {
            if (null != check) {
                serverMgr.stopServers(artDesc);
            }
        }
    }

    /**
     * Waits for the child and allows JVM shutdown hooks to run when the automatic stop is reached.
     *
     * @param proc the child process
     * @param stop the automatic stop delay in milliseconds, or zero to wait for the child to exit
     * @param doExit whether a timed stop also exits the JVM
     * @param stopServers the cleanup for the associated servers
     * @throws InterruptedException if waiting for the child is interrupted
     */
    private static void waitForProcess(Process proc, int stop, boolean doExit, Runnable stopServers)
        throws InterruptedException {
        if (stop > 0) {
            System.out.println("Scheduling for auto-stop after " + stop + " ms");
            if (!proc.waitFor(stop, TimeUnit.MILLISECONDS)) {
                System.out.println("Auto-stop after: " + stop + " ms");
                proc.toHandle().destroy();
                try {
                    if (!proc.waitFor(SHUTDOWN_GRACE_SECONDS, TimeUnit.SECONDS)) {
                        proc.destroyForcibly().waitFor();
                    }
                } catch (InterruptedException e) {
                    proc.destroyForcibly();
                    throw e;
                } finally {
                    stopServers.run();
                }
                if (doExit) {
                    System.exit(0);
                }
            }
        } else {
            proc.waitFor();
        }
    }
    
    /**
     * Relocates the artifacts to enable updates, i.e., copies the app artifact so that updates through build processes
     * are not blocked by the running app. No executed if {@link #enableUpdates} is {@code false}. May disable 
     * {@link #enableUpdates} if copying the artifact fails.
     * 
     * @param artifact the artifact to be relocated
     * @return {@code artifact} if no relocation is needed or relocation fails, a temporary copy of the artifact else
     */
    private static File relocateForUpdates(File artifact) {
        File result = artifact;
        if (enableUpdates) {
            try {
                File tmpFile = new File(FileUtils.getTempUserDirectory(), artifact.getName());
                System.out.println("Relocating app artifact to " + tmpFile);
                Files.copy(artifact.toPath(), tmpFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                tmpFile.deleteOnExit();
                result = tmpFile;
            } catch (IOException e) {
                System.out.println("Disabling service updates. While relocating the artifact: " + e.getMessage());
                enableUpdates = false;
            }
        }
        return result;
    }

    /**
     * Adds file tracking folder {@link Starter#PARAM_IIP_TEST_WATCH} to {@code cmdArgs}.
     * 
     * @param artifact the app artifact used for starting
     * @param cmdArgs the command line arguments to be modified as a side effect
     */
    private static void addFileTracker(File artifact, List<String> cmdArgs) {
        if (enableUpdates) {
            cmdArgs.add(CmdLine.composeArgument(Starter.PARAM_IIP_TEST_WATCH, artifact.getParentFile()));
        }
    }

    /**
     * Loads the oktoflow plugins.
     * 
     * @param artifact the artifact to execute
     * @param args the command line arguments
     */
    private static void loadPlugins(File artifact, String[] args) {
        Starter.transferArgsToEnvironment(args);
        String pluginsDirDflt = "target";
        boolean pluginsDirDone = false;

        File cfgRoot = artifact.getParentFile();
        if (null != cfgRoot && cfgRoot.getName().equals("target")) {
            cfgRoot = cfgRoot.getParentFile();
        }
        if (null != cfgRoot) {
            // all-in-one examples, switch transparently to plugin without java:exec param
            File pluginCfg = new File(cfgRoot, "pluginCfg.properties");
            if (pluginCfg.exists()) {
                Properties prop = new Properties();
                try (FileInputStream fis = new FileInputStream(pluginCfg)) {
                    prop.load(fis);
                    String pluginsDir = prop.getProperty("pluginFolder");
                    if (null != pluginsDir) {
                        File plugins = new File(cfgRoot, pluginsDir);
                        if (plugins.exists()) {
                            System.setProperty(Starter.PARAM_IIP_APP_PLUGINS, plugins.getAbsolutePath());
                            pluginsDirDone = true;
                            System.out.println("Taking over default plugin location from pluginCfg.properties: " 
                                + plugins);
                        }
                    }
                } catch (IOException e) {
                    System.out.println("Cannot read pluginCfg.properties: " + e.getMessage() + " Ignorning.");
                }
            }
        }

        if (!pluginsDirDone) {
            // similar to Starter.loadOktoPlugins() but disable plugin loading if there are none in default 
            // dirs -> legacy
            String pluginsDir = System.getProperty(Starter.PARAM_IIP_APP_PLUGINS, pluginsDirDflt);
            System.out.println("Plugins directory '" + pluginsDir + "' default '" + pluginsDirDflt + "'");
            boolean tryArtifact = false;
            if (pluginsDir.equals(pluginsDirDflt)) { // if set differently, we assume that this is intentional and "ok"
                File pluginParent = new File(pluginsDir);
                File plugins = new File(pluginParent, "plugins");
                if (!plugins.isDirectory()) { // testing fallback
                    plugins = new File(pluginParent, "oktoPlugins");
                    if (!plugins.isDirectory()) {
                        System.setProperty(Starter.PARAM_IIP_APP_PLUGINS, Starter.PARAM_IIP_APP_PLUGINS_NO_PLUGINS);
                        tryArtifact = true; // default for non-plugi apps, anyway fallback
                    } else {
                        System.setProperty(Starter.PARAM_IIP_APP_PLUGINS, plugins.getAbsolutePath());
                    }
                } 
            } else { // try it from the artifact
                tryArtifact = true;
            }
            if (tryArtifact) {
                File base = artifact.getParentFile();
                File plugins = new File(base, "plugins");
                if (plugins.exists()) {
                    System.setProperty(Starter.PARAM_IIP_APP_PLUGINS, plugins.getAbsolutePath());
                }
            }
        }
        Starter.loadOktoPlugins();
        PluginManager.registerPlugin(CurrentClassloaderPluginSetupDescriptor.INSTANCE); // local plugins
    }
    
    /**
     * Returns the artifact descriptor(s) from the deployment descriptor in {@code file}.
     * 
     * @param file the file to read the artifact from
     * @return the artifact descriptor(s), may be empty
     */
    private static Collection<SpringCloudArtifactDescriptor> getArtifacts(File file) {
        Collection<SpringCloudArtifactDescriptor> result = new ArrayList<>();
        YamlArtifact yamlArtifact = null;
        if (null != file) {
            try {
                yamlArtifact = DescriptorUtils.readFromFile(file);
                SpringCloudArtifactDescriptor desc = SpringCloudArtifactDescriptor.createInstance(
                    yamlArtifact, file.toURI(), file);
                result.add(desc);
            } catch (ExecutionException e) {
                System.out.println("Loading deployment descriptor from : " + e.getMessage() 
                    + ". Cannot start servers.");
            }
        } else {
            System.out.println("Loading deployment descriptor from " + file 
                + ": Cannot load file, cannot start servers.");
        }
        return result;
    }

}
