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

package de.iip_ecosphere.platform.configuration.easyProducer;

import java.util.concurrent.ExecutionException;

import org.json.simple.JSONArray;
import org.json.simple.JSONObject;

import de.iip_ecosphere.platform.configuration.easyProducer.ivml.DecisionVariableProvider;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.GraphFactory;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.GraphFormat;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.IvmlGraphMapper.IvmlGraph;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.IvmlGraphMapper.IvmlGraphNode;
import de.iip_ecosphere.platform.configuration.easyProducer.ivml.IvmlUtils;
import net.ssehub.easy.varModel.confModel.Configuration;
import net.ssehub.easy.varModel.confModel.IDecisionVariable;

/**
 * Writes a graph as simple node list. Does not permit changing graphs in the model.
 * 
 * @author Holger Eichelberger, SSE
 */
public class NodeListFormat implements GraphFormat {

    public static final String NAME = "nodelist";
    
    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getFormatKind() {
        return "JSON";
    }

    @Override
    @SuppressWarnings("unchecked")
    public String toString(IvmlGraph graph) throws ExecutionException {
        JSONArray result = new JSONArray();
        if (null != graph) {
            for (IvmlGraphNode node : graph.nodes()) {
                JSONObject jNode = new JSONObject();
                jNode.put("name", node.getName());
                String varName = "";
                if (node.getVariable() != null) {
                    varName = node.getVariable().getDeclaration().getName();
                }
                jNode.put("ivmlVar", varName);
                IDecisionVariable service = IvmlUtils.getNestedSafe(node.getVariable(), "impl");
                if (null != service) {
                    service = Configuration.dereference(service); // if this is as often a refTo(Service)
                    String sId = IvmlUtils.getStringValue(IvmlUtils.getNestedSafe(service, "id"), "");
                    jNode.put("impl", sId);
                }
                result.add(jNode);
            }
        }
        return result.toJSONString();
    }
    
    @Override
    public IvmlGraph fromString(String graph, GraphFactory factory, DecisionVariableProvider varProvider) 
        throws ExecutionException {
        throw new ExecutionException(NAME + " format does not support this operation", null);
    }

}
