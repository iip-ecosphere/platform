/********************************************************************************
 * Copyright (c) {2021} The original author or authors
 *
 * All rights reserved. This program and the accompanying materials are made 
 * available under the terms of the Eclipse Public License 2.0 which is available 
 * at http://www.eclipse.org/legal/epl-2.0, or the Apache License, Version 2.0
 * which is available at https://www.apache.org/licenses/LICENSE-2.0.
 *
 * SPDX-License-Identifier: Apache-2.0 OR EPL-2.0
 ********************************************************************************/
package test.de.oktoflow.platform.cmdTools;

import org.junit.runner.RunWith;
import org.junit.runners.Suite;

import test.de.oktoflow.platform.cmdTools.jenkins.JenkinsCoverageCollectorTest;
import test.de.oktoflow.platform.cmdTools.maven.MavenBuildExtractorTest;
import test.de.oktoflow.platform.cmdTools.maven.MavenProfilerToCsvTest;
import test.de.oktoflow.platform.cmdTools.maven.MavenTestTimeExtractorTest;
import test.de.oktoflow.platform.cmdTools.maven.PluginLoadingTimeExtractorTest;
import test.de.oktoflow.platform.cmdTools.maven.PomReaderTest;

/**
 * Defines the tests to be executed.
 * 
 * @author Holger Eichelberger, SSE
 * @author ChatGPT codex
 */
@RunWith(Suite.class)
@Suite.SuiteClasses({
    PomReaderTest.class,
    MavenProfilerToCsvTest.class,
    MavenTestTimeExtractorTest.class,
    PluginLoadingTimeExtractorTest.class,
    MavenBuildExtractorTest.class,
    JenkinsCoverageCollectorTest.class
})
public class AllTests {
}
