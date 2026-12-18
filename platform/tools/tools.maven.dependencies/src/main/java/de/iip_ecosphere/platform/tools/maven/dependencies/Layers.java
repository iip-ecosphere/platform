/**
 * ******************************************************************************
 * Copyright (c) {2025} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package de.iip_ecosphere.platform.tools.maven.dependencies;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;

import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;

import de.oktoflow.platform.tools.lib.loader.LoaderIndex;

/**
 * Knows plugin artifact-layer-dependencies/exclusions.
 * 
 * @author Holger Eichelberger, SSE
 */
public class Layers {

    public static final String DEFAULT_JAR_PREFIX = "target/jars";

    private static final String[] LAYERS = {
        "tools.lib",
        "support.boot",
        "support", 
        "support.aas", 
        "support.iip-aas", 
        "transport", 
        "connectors",
        "services.environment", 
        "services", 
        "security", 
        "kiServices", "aiServices", "energyServices", 
        "deviceMgt",
        "ecsRuntime",
        "monitoring",
        "configuration.iface",
        "configuration",
        "platform"
    };
    
    private static final String[] MAIN_ARTID_PATTERNS = {
        "tools.lib-", 
        "maven-python-", // legacy, shall be replaced by tools.lib-
        "support.boot-",
        "support-", 
        "support.aas-", 
        "support.iip-aas-", 
        "transport-", 
        "connectors-", 
        "services.environment-", 
        "services.spring.loader-"            
    };
    
    /**
     * Adds the main plugin artifactId name patterns to {@code #mainPatterns}.
     * 
     * @param mainPatterns the collection to add the patterns to
     * @param includeNonPlugins also include (preliminary) patterns needed during migration
     */
    public static void addMainPatterns(Collection<String> mainPatterns, boolean includeNonPlugins) {
        Collections.addAll(mainPatterns, MAIN_ARTID_PATTERNS);
        if (includeNonPlugins) {
            // preliminary, to become plugins // TODO clean up!!!
            Collections.addAll(mainPatterns, "commons-io", "commons-lang3", "jackson-", "joda-", "jsoniter");
        }
    }
    
    /**
     * Determines the exclude artifact ids.
     * 
     * @param artifactId the actual artifact id
     * @param excludeIds the given excludeArtifactids
     * @return {@code excludeIds} or the known exclude ids
     */
    public static String getExcludeArtifactIds(String artifactId, String excludeIds, boolean asTest, Log log) {
        String result = excludeIds;
        if (null == result || result.length() == 0) {
            int last = -1; // e.g. test has no excludes
            for (int l = 0; l < LAYERS.length; l++) {
                if (artifactId.startsWith(LAYERS[l] + ".")) {
                    last = l;
                }
            }
            if (last >= 0) {
                result = String.join(", ", Arrays.copyOfRange(LAYERS, 0, last + 1));
            }
            result = append(result, "maven-python"); // through support
        }
        if (asTest) {
            result = append(result, "junit", "junit-jupiter-api", "junit-jupiter-engine", "junit-jupiter-params", 
                "junit-platform-commons", "junit-platform-engine");
        }
        if (log != null && result != null && result.length() > 0) {
            log.info("Using excludeArtifactIds: " + result);
        }
        return result;
    }

    /**
     * Appends {@code addition} to {@code text} using "," as separator.
     * 
     * @param text
     * @param addition
     * @return
     */
    private static String append(String text, String... addition) {
        String result = text;
        if (result == null) {
            result = "";
        }
        for (String a: addition) {
            if (result.length() > 0) {
                result += ", ";
            }
            result += a;
        }
        return result;
    }

    /**
     * Returns whether a classpath {@code file} is operating system specific.
     * 
     * @param file the file to check for
     * @return {@code true} for OS specific, {@code false} else
     */
    static boolean isOsCpFile(File file) {
        return isOsCpFile(file.toString());
    }

    /**
     * Returns whether a classpath {@code file} is operating system specific.
     * 
     * @param file the file to check for
     * @return {@code true} for OS specific, {@code false} else
     */
    static boolean isOsCpFile(String file) {
        return file.endsWith("-win") || file.endsWith("-linux") || isIndexFile(file);
    }

    /**
     * Returns whether {@code file} is an index file.
     * 
     * @param file the file to check for
     * @return {@code true} for index, {@code false} else
     */
    static boolean isIndexFile(File file) {
        return isIndexFile(file.toString());
    }

    /**
     * Returns whether {@code file} is an index file.
     * 
     * @param file the file to check for
     * @return {@code true} for index, {@code false} else
     */
    static boolean isIndexFile(String file) {
        return file.endsWith(LoaderIndex.INDEX_SUFFIX);
    }
    
    /**
     * Composes the own artifact.
     * 
     * @param targetDirectory the folder whether the file to prepend
     * @param classifier optional classifier, may be <b>null</b> or empty for none
     * @param type the artifact type/file extension (without ".")
     * @param project the Maven project
     * @return the artifact file
     */
    static File composeArtifact(File targetDirectory, String classifier, String type, MavenProject project) {
        String postfix = "";
        if (classifier != null && classifier.length() > 0) {
            postfix += "-" + classifier;
        }
        postfix += "." + type;
        return new File(targetDirectory, project.getArtifactId() + "-" + project.getVersion() + postfix);
    }
    
    /**
     * Prepends the group id before an usual Maven artifact as we need it that way for resolution on unpacking.
     * 
     * @param file the file to prepend, see {@link #composeArtifact(File, String, String, MavenProject)}
     * @param project the Maven project
     * @return the prepended file
     */
    static File prependGroup(File file, MavenProject project) {
        return new File(file.getParent(), project.getGroupId() + "." + file.getName());
    }
    
    /**
     * Composes the group prepended artifact, i.e., combines 
     * {@link #composeArtifact(File, String, String, MavenProject)} and {@link #prependGroup(File, MavenProject)}.
     * 
     * @param targetDirectory the folder whether the file to prepend
     * @param classifier optional classifier, may be <b>null</b> or empty for none
     * @param type the artifact type/file extension (without ".")
     * @param project the Maven project
     * @return the group-prepended artifact file
     */
    static File composeGroupArtifact(File targetDirectory, String classifier, String type, MavenProject project) {
        return prependGroup(composeArtifact(targetDirectory, classifier, type, project), project);
    }
    
    /**
     * Prepends the group id before an usual Maven artifact as we need it that way for resolution on unpacking.
     * 
     * @param targetDirectory the folder whether the file to prepend
     * @param classifier optional classifier, may be <b>null</b> or empty for none
     * @param type the artifact type/file extension (without ".")
     * @param project the Maven project
     * @param log the log instance
     * @return the prepended file
     * @see #composeGroupArtifact(File, String, String, MavenProject)
     * @see #prependGroupAndCopy(File, MavenProject, Log)
     */
    static File copyGroupArtifact(File targetDirectory, String classifier, String type, MavenProject project, Log log) {
        return prependGroupAndCopy(composeArtifact(targetDirectory, classifier, type, project), project, log);
    }
    
    /**
     * Prepends the group id before an usual Maven artifact as we need it that way for resolution on unpacking.
     * 
     * @param file the file to prepend, copy from
     * @param project the Maven project
     * @param log the log instance
     * @return the prepended file
     */
    static File prependGroupAndCopy(File file, MavenProject project, Log log) {
        File result = prependGroup(file, project);
        try {
            Files.copy(file.toPath(), result.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("While prepending groupId: " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        return result;
    }

}
