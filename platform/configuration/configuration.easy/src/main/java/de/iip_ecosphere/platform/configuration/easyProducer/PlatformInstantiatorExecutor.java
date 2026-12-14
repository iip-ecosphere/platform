/**
 * ******************************************************************************
 * Copyright (c) {2024} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package de.iip_ecosphere.platform.configuration.easyProducer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import de.iip_ecosphere.platform.support.IOUtils;
import de.iip_ecosphere.platform.support.FileUtils;
import de.iip_ecosphere.platform.support.JavaUtils;
import de.iip_ecosphere.platform.support.OsUtils;
import de.iip_ecosphere.platform.support.logging.Logger;
import de.iip_ecosphere.platform.support.logging.LoggerFactory;
import de.iip_ecosphere.platform.support.plugins.StreamGobbler;
import de.iip_ecosphere.platform.configuration.cfg.PlatformInstantiation;
import de.iip_ecosphere.platform.configuration.easyProducer.AbstractInstantiator.InstantiationConfigurer;
import de.iip_ecosphere.platform.services.environment.Starter;

/**
 * Helper methods to execute the platform instantiator as an own process. This class must not have
 * dependencies into critical libraries that may conflict, e.g., logging or Google Guava. Please set 
 * JVM system properties on the executor so that they can be passed to the respective execution.
 * 
 * @author Holger Eichelberger, SSE
 */
public class PlatformInstantiatorExecutor implements PlatformInstantiation {
    
    public static final String PROP_ALL_TYPES = "okto.easy.allTypes";
    public static final String PROP_ALL_SERVICES = "okto.easy.allServices";
    public static final String PROP_LOG_PATH = "okto.easy.logPath";
    public static final String PROP_INCREMENTAL = "easy.vil.incremental";
    public static final String PROP_GOAL = "iip.easy.mvnGoal";

    private File localRepo;
    private Consumer<Long> executionTimeConsumer;
    private String mainCls = PlatformInstantiator.class.getName();
    private boolean inTesting = false;
    private Map<String, String> properties = new HashMap<>();
    
    /**
     * Creates an executor instance.
     * 
     * @param localRepo the local Maven repository, may be <b>null</b>
     * @param executionTimeConsumer optional consumer for the (successful) process execution time, may be <b>null</b> 
     *     for none
     */
    public PlatformInstantiatorExecutor(File localRepo, Consumer<Long> executionTimeConsumer) {
        this.localRepo = localRepo;
        this.executionTimeConsumer = executionTimeConsumer;
    }

    /**
     * Instantiates a platform as specified by the {@code configurer} running the instantiation in an 
     * own process. May also be a test execution.
     * 
     * @param configurer the instantiation configurer
     * @throws ExecutionException if the instantiation fails
     */
    public static void instantiate(InstantiationConfigurer configurer) throws ExecutionException {
        PlatformInstantiatorExecutor executor = new PlatformInstantiatorExecutor(null, null);
        executor.inTesting = configurer.inTesting();
        executor.mainCls = configurer.getMainClass();
        executor.properties = configurer.getProperties();
        executor.executeAsProcess(PlatformInstantiatorExecutor.class.getClassLoader(), 
            null, null, null, configurer.toArgs(false));
    }

    /**
     * Creates a JVM argument from {@code key} and {@code value}.
     * 
     * @param key the key
     * @param value the value, may be <b>null</b>
     * @return the JVM argument
     */
    public static String createJvmArg(String key, String value) {
        String result = "-D" + key;
        if (null != value) {
            result += "=" + value;
        }
        return result;
    }
    
    @Override
    public PlatformInstantiation setProperty(String key, String value) {
        properties.put(key, value);
        return this;
    }

    @Override
    public PlatformInstantiation setAllTypes(boolean allTypes) {
        setProperty(PROP_ALL_TYPES, allTypes);
        return this;
    }

    @Override
    public PlatformInstantiation setAllServices(boolean allServices) {
        setProperty(PROP_ALL_SERVICES, allServices);
        return this;
    }

    @Override
    public PlatformInstantiation setIncremental(boolean incremental) {
        setProperty(PROP_INCREMENTAL, incremental);
        return this;
    }

    @Override
    public PlatformInstantiation setGoal(String goal) {
        setProperty(PROP_GOAL, goal);
        return this;
    }

    @Override
    public PlatformInstantiation setInTest(boolean test) {
        setProperty(Starter.IIP_TEST, test);
        return this;
    }
    
    @Override
    public PlatformInstantiation setUnpackResources(boolean unpack) {
        setProperty(PlatformInstantiator.KEY_PROPERTY_UNPACKRESOURCES, unpack);
        return this;
    }

    @Override
    public PlatformInstantiation setLogPath(String path) {
        if (null != path) {
            setProperty(PROP_LOG_PATH, path);
        }
        return this;
    }
    
    @Override
    public PlatformInstantiation setPlugins(List<File> plugins) {
        if (null != plugins) {
            String plList = plugins
                .stream()
                .map(p -> p.getAbsolutePath())
                .collect(Collectors.joining(File.pathSeparator));
            setProperty(PlatformInstantiator.KEY_PROPERTY_PLUGINS, plList);
        }
        return this;
    }

    @Override
    public void takeOverProperties() {
        setAllTypes(OsUtils.getBooleanProperty(PROP_ALL_TYPES, false));
        setAllServices(OsUtils.getBooleanProperty(PROP_ALL_SERVICES, false));
        setIncremental(OsUtils.getBooleanProperty(PROP_INCREMENTAL, false));
        setGoal(System.getProperty(PROP_GOAL, ""));
        setInTest(OsUtils.getBooleanProperty(Starter.IIP_TEST, false));
        setUnpackResources(OsUtils.getBooleanProperty(PlatformInstantiator.KEY_PROPERTY_UNPACKRESOURCES, false));
        setLogPath(System.getProperty(PROP_LOG_PATH, ""));
    }

    /**
     * Takes over a system property if defined as argument.
     * 
     * @param key the property name/key
     * @param args the command line arguments to add the property if defined
     * 
     * @see #createJvmArg(String, String)
     */
    private void takeOverJvmArg(String key, List<String> args) {
        String prop = System.getProperty(key);
        if (prop != null && prop.length() > 0) {
            args.add(createJvmArg(key, prop));
        }
    }
        
    @Override
    public void executeAsProcess(ClassLoader loader, String resourcesDir, String tracingLevel, 
        String mvnArgs, String... args) throws ExecutionException {
        List<String> pArgs = new ArrayList<>();
        pArgs.add(JavaUtils.getJavaBinaryPath("java"));
        for (String key : properties.keySet()) {
            pArgs.add(createJvmArg(key, properties.get(key)));
        }
        File cpFile = null;
        List<String> cp = createEasyClasspath(loader);
        if (null != cp) {
            String cpString = String.join(File.pathSeparator, cp);
            cpFile = new File(FileUtils.getTempDirectory(), "config.cp-" + Thread.currentThread().getId());
            try {
                FileUtils.write(cpFile, "-cp " + cpString, Charset.defaultCharset());
                pArgs.add("@" + cpFile.getAbsolutePath());
            } catch (IOException e) {
                pArgs.add("-cp");
                pArgs.add(cpString);
                getLogger().info("Cannot write args file. Falling back to classpath as argument. {}", e.getMessage());
            }
        }
        pArgs.add("--add-opens=java.xml/com.sun.org.apache.xerces.internal.dom=ALL-UNNAMED");
        if (null != tracingLevel) {
            pArgs.add(createJvmArg(PlatformInstantiator.KEY_PROPERTY_TRACING, tracingLevel));
        }
        if (null != mvnArgs) {
            pArgs.add(createJvmArg(PlatformInstantiator.KEY_PROPERTY_MVNARGS, mvnArgs));
        }
        if (null != resourcesDir) {
            pArgs.add(createJvmArg("iip.resources", resourcesDir));
        }
        takeOverJvmArg("aether.remoteRepositoryFilter.prefixes.basedir", pArgs);
        takeOverJvmArg("aether.remoteRepositoryFilter.prefixes.resolvePrefixFiles", pArgs);
        takeOverJvmArg("aether.remoteRepositoryFilter.prefixes.verifyDenied", pArgs);
        takeOverJvmArg("maven.resolver.validation", pArgs);
        takeOverJvmArg("mdep.incrementalIndex", pArgs);
        takeOverJvmArg(PlatformInstantiator.KEY_PROPERTY_HOME_DIR, pArgs);
        takeOverJvmArg(PlatformInstantiator.KEY_PROPERTY_UPDATE_SNAPSHOTS, pArgs);
        
        try {
            getLogger().info("Calling platform instantiator as process with {}, tracing {}{}", 
                java.util.Arrays.toString(args), tracingLevel, 
                (null == resourcesDir ? "" : ", resources dir " + resourcesDir));
            long start = System.currentTimeMillis();
            pArgs.add(mainCls);
            Collections.addAll(pArgs, args);
            //info.accept("cmd line: " + pArgs);
            Process process = new ProcessBuilder(pArgs)
                .start(); // inheritIO does not help
            StreamGobbler.attach(process);
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new ExecutionException("Instantiation failed with exit code: " + exitCode, null);
            }
            if (null != executionTimeConsumer) {
                executionTimeConsumer.accept(System.currentTimeMillis() - start);
            }
        } catch (IOException | InterruptedException e) {
            throw new ExecutionException(e.getMessage(), null);
        }
        FileUtils.deleteQuietly(cpFile);
    }
    
    @Override
    public void execute(ClassLoader loader, String resourcesDir, String tracingLevel, 
        String mvnArgs, String... args) throws ExecutionException {
        if (null != tracingLevel) {
            System.setProperty(PlatformInstantiator.KEY_PROPERTY_TRACING, tracingLevel);
        }
        if (null != mvnArgs) {
            System.setProperty(PlatformInstantiator.KEY_PROPERTY_MVNARGS, mvnArgs);
        }
        if (null != resourcesDir) {
            System.setProperty("iip.resources", resourcesDir);
        }
        getLogger().info("Calling platform instantiator with {}, tracing {}{} and properties {}", 
            java.util.Arrays.toString(args), tracingLevel, 
            (null == resourcesDir ? "" : " and resources dir " + resourcesDir), properties);
        long start = System.currentTimeMillis();
        for (String key : properties.keySet()) {
            System.setProperty(key, properties.get(key));
        }
        PlatformInstantiator.setClassLoader(createEasyClassLoader(loader));
        int exitCode = PlatformInstantiator.mainImpl(args);
        if (exitCode != 0) {
            throw new ExecutionException("Instantiation failed with exit code: " + exitCode, null);
        }
        if (null != executionTimeConsumer) {
            executionTimeConsumer.accept(System.currentTimeMillis() - start);
        }
    }
    
    /**
     * Constructs/relocates the class path for EASy-Producer from the {@code config.classpath} file
     * in configuration.configuration.
     * 
     * @param loader the resource class loader
     * @return the classpath, <b>null</b> if creating the classpath fails
     */
    public List<String> createEasyClasspath(ClassLoader loader) {
        List<String> result = null;
        String cpFile = inTesting ? "config-test.classpath" : "config.classpath";
        System.out.println("Loading classpath from " + cpFile);
        if (inTesting) {
            System.out.println("Hint: to update the classpath, see README.MD");
        }
        boolean debug = Boolean.valueOf(System.getProperty("okto.instantiator.debug", "false"));
        InputStream cpIn = loader.getResourceAsStream(cpFile);
        if (null != cpIn) {
            if (null == localRepo) { // usual fallback
                String tmp = System.getenv("M2_REPO");
                if (null == tmp) {
                    tmp = System.getProperty("user.home") + "/.m2/repository";
                }
                localRepo = new File(tmp);
            }
            if (debug) {
                System.out.println("Local repo: " + localRepo);
            }
            try {
                String cpElementString = IOUtils.toString(cpIn, StandardCharsets.UTF_8);
                StringTokenizer cpElements = new StringTokenizer(cpElementString, ":");
                result = new ArrayList<>();
                while (cpElements.hasMoreTokens()) {
                    String cpElement = cpElements.nextToken();
                    int pos = cpElement.indexOf("/");
                    if (pos > 0) {
                        cpElement = localRepo + cpElement.substring(pos);
                    }
                    result.add(cpElement);
                }
                cpIn.close();
                if (debug) {
                    System.out.println("Classpath: " + result);
                }
            } catch (IOException e) {
                getLogger().warn("Cannot load EASy-Producer classpath file from resources: {}", e.getMessage());    
            }
        } else {
            getLogger().warn("Cannot load classpath file from resources");    
        }
        return result;
    }
    
    /**
     * Creates a focused class loader for EASy-Producer. We assume that all dependencies are resolved.
     * 
     * @param parent the parent class loader
     * @return the class loader, may be <b>null</b> for none
     * @see #createEasyClasspath(ClassLoader)
     */
    public ClassLoader createEasyClassLoader(ClassLoader parent) {
        ClassLoader result = null;
        List<String> cp = createEasyClasspath(parent);
        if (null != cp) {
            try {
                List<URL> urls = new ArrayList<>();
                for (String c : cp) {
                    urls.add(new File(c).toURI().toURL());
                }
                result = new URLClassLoader(urls.toArray(new URL[urls.size()]), parent);
            } catch (MalformedURLException e) {
                getLogger().warn("Cannot create EASy-Producer classpath: {}", e.getMessage());    
            }
        }
        return result;
    }
    
    /**
     * Returns the logger instance.
     * 
     * @return the logger instance
     */
    private static Logger getLogger() {
        return LoggerFactory.getLogger(PlatformInstantiatorExecutor.class);
    }
    
}
