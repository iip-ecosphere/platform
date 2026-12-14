/**
 * ******************************************************************************
 * Copyright (c) {2021} The original author or authors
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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

import de.iip_ecosphere.platform.configuration.easyProducer.ConfigurationLifecycleDescriptor.ExecutionMode;
import de.iip_ecosphere.platform.support.CollectionUtils;
import de.iip_ecosphere.platform.support.FileUtils;
import de.iip_ecosphere.platform.support.logging.LoggerFactory;
import de.iip_ecosphere.platform.support.plugins.CurrentClassloaderPluginSetupDescriptor;
import de.iip_ecosphere.platform.support.plugins.FolderClasspathPluginSetupDescriptor;
import de.iip_ecosphere.platform.support.plugins.PluginManager;
import net.ssehub.easy.instantiation.core.model.common.ITraceFilter;
import net.ssehub.easy.instantiation.core.model.common.NoTraceFilter;
import net.ssehub.easy.instantiation.core.model.common.TopLevelExecutionTraceFilter;
import net.ssehub.easy.instantiation.core.model.execution.TracerFactory;
import net.ssehub.easy.reasoning.core.reasoner.ReasoningResult;

/**
 * Instantiates the platform using EASy-Producer.
 * 
 * @author Holger Eichelberger, SSE
 */
public class PlatformInstantiator extends AbstractInstantiator {

    private static ClassLoader classLoader;
    
    /**
     * Sets an explicit class loader for loading EASy-Producer. By default, it's the class loader of the 
     * {@link ConfigurationLifecycleDescriptor}.
     * 
     * @param loader the class loader, ignored if <b>null</b>
     */
    public static void setClassLoader(ClassLoader loader) {
        classLoader = loader;
    }

    /**
     * Performs the platform instantiation. Considers the class loader set before through 
     * {@link #setClassLoader(ClassLoader)}.
     * 
     * @param configurer the configurer
     * @throws ExecutionException in case that the instantiation fails and the configurer re-throws the exception
     */
    public static void instantiate(InstantiationConfigurer configurer) throws ExecutionException {
        ConfigurationSetup setup = ConfigurationSetup.getSetup(false);
        configurer.configure(setup);
        ConfigurationLifecycleDescriptor lcd = configurer.obtainLifecycleDescriptor();
        // classloader is ignored if null
        lcd.startup(classLoader, ExecutionMode.TOOLING, new String[0]); // shall register executor
        configurer.validateConfiguration(ConfigurationManager.getIvmlConfiguration());
        ReasoningResult rRes = ConfigurationManager.validateAndPropagate();
        if (null == rRes) {
            throw new ExecutionException("No valid IVML model loaded/found.", null);
        }
        configurer.validateReasoningResult(rRes);
        ConfigurationManager.setupContainerProperties();
        try {
            ConfigurationManager.instantiate(configurer.getStartRuleName()); // throws exception if it fails
        } catch (ExecutionException e) {
            configurer.handleExecutionException(e);
        } finally {
            lcd.shutdown();
            setup.getEasyProducer().reset();
        }
    }
    
    /**
     * Tracing of language units and function executions but not deeper.
     * 
     * @author Holger Eichelberger, SSE
     */
    private static class FunctionLevelTraceFilter implements ITraceFilter {

        @Override
        public boolean isEnabled(LanguageElementKind kind) {
            return kind == LanguageElementKind.FAILURE || kind == LanguageElementKind.LANGUAGE_UNIT 
                || kind == LanguageElementKind.FUNCTION_EXECUTION;
        }
        
        @Override
        public boolean isWarningEnabled() {
            return false;
        }

    }
    /**
     * Cleans the given output folder.
     * 
     * @param outputFolder the output folder to clean
     */
    static void cleanOutputFolder(File outputFolder) {
        cleanOutputFolder(outputFolder, null);
    }
    
    /**
     * Cleans the given output folder.
     * 
     * @param outputFolder the output folder to clean
     * @param startRuleName the name of the VIL start rule, may be empty or <b>null</b> for none
     */
    static void cleanOutputFolder(File outputFolder, String startRuleName) {
        startRuleName = startRuleName == null ? "" : startRuleName;
        long start = System.currentTimeMillis();
        if (ConfigurationLifecycleDescriptor.INCREMENTAL) {
            if (outputFolder.isDirectory()) {
                LoggerFactory.getLogger(PlatformInstantiator.class).info("Deleting built artifacts in {} ...", 
                    outputFolder);
                try (Stream<Path> paths = Files.walk(outputFolder.toPath())) {
                    paths.filter(Files::isRegularFile)
                         .filter(p -> isOutputArtifactFile(p))
                         .forEach(p -> deleteFile(p));
                } catch (UncheckedIOException e) { // permission? ignore
                } catch (IOException e) {
                    LoggerFactory.getLogger(PlatformInstantiator.class).warn(
                        "Failed to delete output artifacts: {}", e.getMessage());
                }
            }
        } else {
            // legacy may delete everything, keep broker anyway
            Set<String> legacyAppStartRuleNames = CollectionUtils.toSet("generateAppsNoDeps", "generateApps", "", 
                "main", "mainCli");
            Set<String> appInterfacesStartRuleNames = CollectionUtils.toSet("generateInterfaces", 
                "generateInterfacesAndCodeTemplates", "generateBootstrappedApps");
            Set<String> templatesStartRuleNames = CollectionUtils.toSet(
                "generateInterfacesAndCodeTemplates", "generateBootstrappedApps", "generateCodeTemplates");
            Set<String> appStartRuleNames = CollectionUtils.toSet(
                "generateBootstrappedApps", "generateAppsDirect", "generateAppsTemplatesDirect");
            Set<String> brokerStartRuleNames = CollectionUtils.toSet("generateBroker");

            boolean deleteAll = true;
            File[] files = outputFolder.listFiles();
            if (!legacyAppStartRuleNames.contains(startRuleName) && files != null) {
                for (File f : files) {
                    boolean deleteF = false;
                    String name = f.getName();
                    if (f.isDirectory()) {
                        if ("ApplicationInterfaces".equals(name)) {
                            deleteF = appInterfacesStartRuleNames.contains(startRuleName);
                        } else if ("templates".equals(name)) {
                            deleteF = templatesStartRuleNames.contains(startRuleName);
                        } else if ("broker".equals(name)) {
                            deleteF = brokerStartRuleNames.contains(startRuleName);
                        } else if (appStartRuleNames.contains(startRuleName)) {
                            deleteF = true;
                        }
                    } else {
                        if ("ApplicationInterfaces.zip".equals(name)) {
                            deleteF = appInterfacesStartRuleNames.contains(startRuleName);
                        }
                    }
                    if (deleteF) {
                        deleteAll = false;
                        LoggerFactory.getLogger(PlatformInstantiator.class).info("Deleting {} ...", f);
                        FileUtils.deleteQuietly(f);
                    }
                }
            }
            if (deleteAll) {
                LoggerFactory.getLogger(PlatformInstantiator.class).info("Deleting {} ...", outputFolder);
                FileUtils.deleteQuietly(outputFolder);
            }
            outputFolder.mkdirs(); // safe side, initial
        }
        LoggerFactory.getLogger(PlatformInstantiator.class).info("Cleaned output folder {} for rule {} in {} ms", 
            outputFolder, startRuleName, System.currentTimeMillis() - start);
    }

    /**
     * Deletes the given file/path.
     *
     * @param path the path to the file
     */
    private static void deleteFile(Path path) {
        try {
            Files.delete(path);
        } catch (IOException e) {
            LoggerFactory.getLogger(PlatformInstantiator.class).warn("Failed to delete output artifact {}: {}", 
                path, e.getMessage());
        }
    }        
    
    /**
     * Returns whether {@code path} represents an output artifact to be deleted, usually archives.
     * 
     * @param path the path
     * @return {@code true} for output artifact, {@code false} else
     */
    private static boolean isOutputArtifactFile(Path path) {
        String fileName = path.getFileName().toString().toLowerCase();
        boolean isFile = fileName.endsWith(".jar") || fileName.endsWith(".zip");
        if (isFile) {
            isFile = false;
            Path parent = path.getParent();
            if (parent != null) {
                if (parent.getFileName() != null && parent.getFileName().toString().equals("target")) {
                    isFile = true;
                }
            }
        }
        return isFile;
    }
    
    /**
     * Performs the platform instantiation.
     * 
     * @param args command line arguments
     * 
     * @throws ExecutionException in case that the VIL instantiation fails, shall not occur here as handled by 
     * default {@link InstantiationConfigurer}
     */
    public static void main(String[] args) throws ExecutionException {
        if (args.length < 3) {
            System.out.println("oktoflow platform instantiator");
            System.out.println("Following arguments are required:");
            System.out.println(" - name of the model/configuration");
            System.out.println(" - folder the model is located in, src/main/easy is used for the metamodel");
            System.out.println(" - output folder where to place the generated artifacts");
            System.out.println(" - optional VIL start rule name (\"main\", \"generateApps\", \"generateInterfaces\"");
            System.out.println(" - optional IVML meta model folder");
            System.out.println("   - main: app interfaces, apps, platform components (default)");
            System.out.println("   - generateInterfaces: app interfaces, no apps");
            System.out.println("   - generateAppsNoDeps: app interfaces, apps without artifact dependencies");
            System.out.println("   - generateApps: app interfaces, apps with artifact dependencies");
            System.out.println("   - generateBroker: create a sample broker");
            System.out.println("   - generatePlatform: platform components only");
            System.out.println("Optional: Output filtering -D" + KEY_PROPERTY_TRACING 
                + "=ALL|FUNC|TOP, default TOP=toplevel");
        } else {
            System.exit(mainImpl(args));
        }
    }

    /**
     * Sets the trace filter based on the system property {@link #KEY_PROPERTY_TRACING}.
     */
    public static void setTraceFilter() {
        String tracing = System.getProperty(KEY_PROPERTY_TRACING, "TOP").toUpperCase();
        ITraceFilter filter = TopLevelExecutionTraceFilter.INSTANCE;
        if ("FUNC".equals(tracing)) {
            filter = new FunctionLevelTraceFilter();
        } else if ("ALL".equals(tracing)) {
            filter = NoTraceFilter.INSTANCE;
        }
        TracerFactory.setTraceFilter(filter);
    }
    
    /**
     * Main functionality without returning exit code/output of help for re-use. Could be with explicit parameters...
     * 
     * @param args command line arguments
     * @return the exit code
     * @throws ExecutionException in case that the VIL instantiation fails, shall not occur here as handled by 
     *     default {@link InstantiationConfigurer}
     */
    public static int mainImpl(String[] args) throws ExecutionException {
        String plugins = System.getProperty(KEY_PROPERTY_PLUGINS);
        if (null != plugins) {
            String[] pls = plugins.split(File.pathSeparator);
            for (String pl: pls) {
                PluginManager.registerPlugin(new FolderClasspathPluginSetupDescriptor(new File(pl)));
            }
            PluginManager.registerPlugin(CurrentClassloaderPluginSetupDescriptor.INSTANCE);
        }

        ConfigurationManager.setStandalone(true);
        setTraceFilter();
        InstantiationConfigurer c = new InstantiationConfigurer(args[0], new File(args[1]), new File(args[2]));
        if (args.length >= 4) {
            c.setStartRuleName(args[3]);
        }
        if (args.length >= 5) {
            c.setIvmlMetaModelFolder(new File(args[4]));
        }
        instantiate(c);
        return getExitCode();
    }

}
