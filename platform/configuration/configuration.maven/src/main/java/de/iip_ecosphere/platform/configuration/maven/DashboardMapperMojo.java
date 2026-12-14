/**
 * ******************************************************************************
 * Copyright (c) {2026} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/

package de.iip_ecosphere.platform.configuration.maven;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

import javax.inject.Inject;

import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;

import de.iip_ecosphere.platform.configuration.cfg.ConfigurationFactory;
import de.iip_ecosphere.platform.configuration.cfg.DashboardMapper;
import de.iip_ecosphere.platform.configuration.cfg.DashboardMapper.MapperParams;

/**
 * Experimental dashboard mapper build process integration.
 * 
 * @author Holger Eichelberger, SSE
 */
@Mojo(name = "mapDashboard", defaultPhase = LifecyclePhase.PACKAGE)
public class DashboardMapperMojo extends AbstractPluginLoadingMojo {
    
    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;
    
    @Parameter(defaultValue = "${session}", required = true, readonly = true)
    private MavenSession session;

    private RepositorySystem repoSystem;

    private ProjectBuilder projectBuilder;
    
    @Parameter(defaultValue = "${repositorySystemSession}", readonly = true, required = true)
    private RepositorySystemSession repoSession;
    
    @Parameter(property = "configuration.aasPlugins", required = false, 
        defaultValue = "support.aas.basyx, support.aas.basyx2")
    private String plugins;

    @Parameter(property = "configuration.mainConfiguration", required = false, defaultValue = "PlatformConfiguration")
    private String mainConfiguration;

    @Parameter(property = "configuration.projectDirectory", required = false, defaultValue = "")
    private String projectDirectory;
    
    @Parameter(property = "configuration.modelDirectory", required = false, defaultValue = "src/main/easy")
    private String modelDirectory;
    
    @Parameter(property = "configuration.metaModelDirectory", required = false, defaultValue = "target/easy")
    private String metaModelDirectory;
    
    @Parameter(property = "configuration.outputFile", required = false, defaultValue = "")
    private String outputFile;

    @Parameter(property = "configuration.pluginId", required = false, defaultValue = "")
    private String pluginId;

    @Parameter(property = "configuration.postUrl", required = false, defaultValue = "")
    private String postUrl;

    @Parameter(property = "configuration.cleanTemp", required = false, defaultValue = "false")
    private boolean cleanTemp;

    @Parameter(property = "configuration.skip", required = false, defaultValue = "false")
    private boolean skip;

    @Parameter(property = "configuration.skipMapDashboard", required = false, defaultValue = "false")
    private boolean skipMapDashboard;

    @Parameter(property = "configuration.inContainer", required = false, defaultValue = "true")
    private boolean inContainer;

    @Parameter(property = "configuration.failOnError", required = false, defaultValue = "false")
    private boolean failOnError;
    
    @Parameter(defaultValue = "${project.basedir}", required = true, readonly = true)
    private File basedir;

    /**
     * Creates an instance.
     * 
     * @param projectBuilder the project builder
     * @param repoSystem the repo system
     */
    @Inject
    public DashboardMapperMojo(ProjectBuilder projectBuilder, 
        RepositorySystem repoSystem) {
        this.projectBuilder = projectBuilder;
        this.repoSystem = repoSystem;
    }
    
    @Override
    public MavenSession getSession() {
        return session;
    }

    @Override
    public ProjectBuilder getProjectBuilder() {
        return projectBuilder;
    }

    @Override
    public RepositorySystem getRepoSystem() {
        return repoSystem;
    }
    
    @Override
    public MavenProject getProject() {
        return project;
    }    
    
    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        if (skip || skipMapDashboard) {
            return;
        }
        loadPluginsDflt(plugins.split(","));
        MavenLogger.install(getLog());

        DashboardMapper mapper = ConfigurationFactory.createDashboardMapper();
        File prjDir;
        if (projectDirectory == null || projectDirectory.equals("")) {
            prjDir = basedir;
        } else {
            prjDir = toFile(projectDirectory, "");
        }
        File modelDir = toModelDirectory(modelDirectory, prjDir, "src/main/easy");
        MapperParams params = new MapperParams(mainConfiguration, modelDir)
            .setMetaModelFolder(toModelDirectory(metaModelDirectory, prjDir, "target/easy", "src/main/easy"))
            .setOutputFile(toFile(outputFile))
            .setPluginId(pluginId)
            .setPostUrl(postUrl)
            .setInContainer(inContainer);
        try {
            if (AS_PROCESS) {
                mapper.mapConfigurationToDashboardAsProcess(params, getPlugins());
            } else  {
                mapper.mapConfigurationToDashboard(params);
            }            
        } catch (ExecutionException e) {
            if (failOnError) {
                throw new MojoExecutionException(e.getMessage());
            } else {
                error(e.getMessage());
            }
        }
        if (cleanTemp) {
            cleanPlugins();
        }
    }
    
    /**
     * Turns the specified {@code path} into a model directory. If absolute, take {@code path}. If not,
     * try to validate {@code path}, alternatively {@code fldrs} in the given sequence whether they can be found in 
     * {@code projectDirectory} or one of its parent directories. This search is needed in particular for test setups
     * where the actual meta model resides in a parent directory and we do not want to include that path in all uses
     * of this plugin.
     * 
     * @param path the specified path, may be empty or <b>null</b> for none specified
     * @param projectDirectory the project directory to start searching at
     * @param fldrs relative folders to search for
     * @return the meta model folder
     */
    private File toModelDirectory(String path, File projectDirectory, String... fldrs) {
        File result = new File(path);
        if (!result.isAbsolute()) {
            result = null;
            List<String> folders = new ArrayList<>();
            for (String f : fldrs) {
                folders.add(f);
            }
            if (!folders.contains(path)) { // may be relative and different from default
                folders.add(path);
            }
            if (path != null && path.length() > 0 && !folders.contains(path)) {
                File tmp = new File(path);
                if (tmp.isAbsolute()) {
                    result = tmp;
                } else {
                    folders.add(path);
                }
            }            
            File dir = projectDirectory;
            while (result == null && dir != null) {
                for (String f : folders) {
                    File tmp = new File(dir, f);
                    if (tmp.exists()) {
                        result = tmp;
                        break;
                    }
                }
                dir = dir.getParentFile();
            }
        }
        if (result == null) {  // do not return null
            result = new File(projectDirectory, path);
            if (!result.exists()) {
                result = new File(path); // revert to initial
            }
        }
        return result;
    }

    /**
     * Turns a string path into a file instance.
     * 
     * @param path the path, may be <b>null</b> or empty for none
     * @param dflt the default path if path is empty or <b>null</b>
     * @return the file instance, will be <b>null</b> if there was no path given
     */
    private File toFile(String path, String dflt) {
        if (path == null || path.length() == 0) {
            return new File(dflt);
        } else {
            return toFile(path);
        }
    }

    /**
     * Turns a string path into a file instance.
     * 
     * @param path the path, may be <b>null</b> or empty for none
     * @return the file instance, will be <b>null</b> if there was no path given
     */
    private File toFile(String path) {
        File result = null;
        if (path != null && path.length() > 0) {
            result = new File(path);
        }
        return result;
    }

    @Override
    File getLocalRepoBaseDir() {
        return repoSession.getLocalRepository().getBasedir();
    }    

}
