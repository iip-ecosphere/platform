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

package test.de.iip_ecosphere.platform.examples.energy;

import java.io.IOException;

import de.iip_ecosphere.platform.examples.energy.GeneratedConnector;
import test.de.iip_ecosphere.platform.support.TestWithPlugin;

/**
 * Wraps the command line execution so that plugins are loaded.
 * 
 * @author Holger Eichelberger, SSE
 */
public class TestWrapper {
    
    /**
     * Runs the generated connector. Currently not integrated with test as the VDW OPC server must be online 
     * (external, not guaranteed).
     * 
     * @param args the command line arguments, ignored
     * @throws IOException in case that the VDW server cannot be accessed
     */
    public static void main(String[] args) throws IOException {
        TestWithPlugin.setupBasicPlugins();
        TestWithPlugin.loadPlugins();
        GeneratedConnector.main(args);
    }

}
