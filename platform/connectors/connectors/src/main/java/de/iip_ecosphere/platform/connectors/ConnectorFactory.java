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

package de.iip_ecosphere.platform.connectors;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Iterator;
import java.util.function.Supplier;

import de.iip_ecosphere.platform.connectors.ConnectorFactoryDescriptor.ConnectorFactoryCreator;
import de.iip_ecosphere.platform.connectors.types.ProtocolAdapter;
import de.iip_ecosphere.platform.connectors.types.ChanneledConnectorOutputTypeAdapter.ChanneledSerializer;
import de.iip_ecosphere.platform.support.jsl.ServiceLoaderUtils;
import de.iip_ecosphere.platform.support.logging.LoggerFactory;
import de.iip_ecosphere.platform.support.metrics.MetricsProvider;
import de.iip_ecosphere.platform.support.plugins.Plugin;
import de.iip_ecosphere.platform.support.plugins.PluginManager;
import de.iip_ecosphere.platform.support.plugins.PluginSetup;

/**
 * Creates a single connector instance or allows to dynamically choose among multiple connector
 * types of the same kind. Implementations must have a publicly accessible no-arg constructor.
 * 
 * @author Holger Eichelberger, SSE
 *
 * @param <O> the output type from the underlying machine/platform
 * @param <I> the input type to the underlying machine/platform
 * @param <CO> the output type of the connector
 * @param <CI> the input type of the connector
 * @param <A> the protocol adapter type
 */
public interface ConnectorFactory<O, I, CO, CI, A extends ProtocolAdapter<O, I, CO, CI>> {

    /**
     * Creates a connector based on the given connector parameters.
     * 
     * @param params the parameters
     * @param adapter the protocol adapters to create the connector for
     * @return the connector
     */
    @SuppressWarnings("unchecked")
    public Connector<O, I, CO, CI> createConnector(ConnectorParameter params, 
        A... adapter);

    /**
     * Returns whether connector parameter is given and has a service.
     * 
     * @param params the parameters
     * @return {@code true} for service, {@code false else}
     */
    public static boolean hasService(ConnectorParameter params) {
        return null != params && params.getService() != null;
    }

    /**
     * Returns whether connector parameter is given and has service containing a version
     * with version number.
     * 
     * @param params the parameters
     * @return {@code true} for version, {@code false else}
     */
    public static boolean hasVersion(ConnectorParameter params) {
        return hasService(params)
            && params.getService().getVersion() != null 
            && params.getService().getVersion().getSegmentCount() > 0;
    }

    /**
     * Creates a connector instance.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param <A> the adapter type
     * @param cls the class or plugin id of the connector or of the connector factory indirectly creating 
     *    the connector. Connectors must have at least a one-arg public constructor taking {@code adapters}
     * @param params the connector parameters supplier
     * @param adapter the protocol adapters to create the connector for
     * @return the connector instance or <b>null</b> if none can be created
     * @see #createConnector(String, Supplier, ProtocolAdapter...)
     */
    @SafeVarargs
    public static <O, I, CO, CI, A extends ProtocolAdapter<O, I, CO, CI>> 
        Connector<O, I, CO, CI> createConnector(String cls, ConnectorParameter params, A... adapter) {
        return createConnector(cls, () -> params, adapter);
    }
    
    /**
     * Creates a connector instance.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param <A> the adapter type
     * @param cls the class or plugin id of the connector or of the connector factory indirectly creating 
     *    the connector. Connectors must have at least a one-arg public constructor taking {@code adapters}
     * @param params the connector parameters supplier
     * @param adapter the protocol adapters to create the connector for
     * @return the connector instance or <b>null</b> if none can be created
     */
    @SuppressWarnings("unchecked")
    @SafeVarargs
    public static <O, I, CO, CI, A extends ProtocolAdapter<O, I, CO, CI>> 
        Connector<O, I, CO, CI> createConnector(String cls, Supplier<ConnectorParameter> params, A... adapter) {
        Connector<O, I, CO, CI> result = createConnectorByPlugin(cls, false, params, null, adapter);
        if (null == result) {
            try {
                Class<?> fClass = null;
                try {
                    fClass = Class.forName(cls, true, PluginSetup.getClassLoader());
                } catch (ClassNotFoundException e) {
                }
                if (null == fClass) { // legacy, works only if no plugins/isolated loading is enabled
                    fClass = Class.forName(cls);
                }
                if (ConnectorFactory.class.isAssignableFrom(fClass)) {
                    ConnectorFactory<O, I, CO, CI, A> factory = 
                        (ConnectorFactory<O, I, CO, CI, A>) fClass.getConstructor().newInstance();
                    result = factory.createConnector(params.get(), adapter);
                } else if (Connector.class.isAssignableFrom(fClass)) {
                    Constructor<?> cons = null;
                    for (Constructor<?> c: fClass.getDeclaredConstructors()) {
                        if (1 == c.getParameterCount()) {
                            Class<?> p = c.getParameters()[0].getType();
                            if (p.isArray()) { // array type
                                cons = c;
                            }
                        }
                    }
                    if (null == cons) {
                        throw new NoSuchMethodException();
                    }
                    result = (Connector<O, I, CO, CI>) cons.newInstance((Object) adapter);
                }
            } catch (ClassNotFoundException | NoSuchMethodException | InvocationTargetException 
                | IllegalAccessException | InstantiationException e) {
                LoggerFactory.getLogger(ConnectorFactory.class).error("Cannot create connector/factory {}: {} {}", 
                    cls, e.getClass().getSimpleName(), e.getMessage());
            }
        }
        return result;
    }

    /**
     * Creates a connector instance from a plugin of type {@link ConnectorDescriptor}, 
     * see also {@link AbstractPluginConnectorDescriptor}. Logs errors.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param <A> the adapter type
     * @param pluginId the plugin id 
     * @param params the connector parameters supplier
     * @param adapter the protocol adapters to create the connector for
     * @return the connector instance or <b>null</b> if none can be created
     */
    @SuppressWarnings("unchecked")
    public static <O, I, CO, CI, A extends ProtocolAdapter<O, I, CO, CI>> 
        Connector<O, I, CO, CI> createConnectorByPlugin(String pluginId, Supplier<ConnectorParameter> params, 
        A... adapter) {
        return createConnectorByPlugin(pluginId, true, params, null, adapter);
    }    

    /**
     * Creates a connector instance from a plugin of type {@link ConnectorDescriptor}, 
     * see also {@link AbstractPluginConnectorDescriptor}.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param <S> the selector type
     * @param <A> the adapter type
     * @param pluginId the plugin id 
     * @param log shall plugin errors be logged
     * @param params the connector parameters supplier
     * @param selector the adapter selector, may be <b>null</b> for none
     * @param adapter the protocol adapters to create the connector for
     * @return the connector instance or <b>null</b> if none can be created
     */
    @SuppressWarnings("unchecked")
    public static <O, I, CO, CI, S extends AdapterSelector <O, I, CO, CI>, A extends ProtocolAdapter<O, I, CO, CI>> 
        Connector<O, I, CO, CI> createConnectorByPlugin(String pluginId, boolean log, 
        Supplier<ConnectorParameter> params, S selector, A... adapter) {
        Connector<O, I, CO, CI> result = null;
        Plugin<ConnectorDescriptor> plugin = PluginManager.getPlugin(pluginId, ConnectorDescriptor.class);
        if (null == plugin) {
            if (log) {
                LoggerFactory.getLogger(ConnectorFactory.class).error("Cannot create connector, there is no plugin for "
                    + "id '{}' registered", pluginId);
            }
        } else {
            result = plugin.getInstance().createConnector(selector, params, adapter);
        }
        return result;
    }

    /**
     * Creates the default  connector parameter for a given {@code serviceId}.
     * 
     * @return the connector parameter instance or <b>null</b> if no instance can be created
     */
    public static ConnectorParameter createConnectorParameter(String serviceId) {
        ConnectorParameter result = null;
        Iterator<ConnectorFactoryDescriptor> iter 
            = ServiceLoaderUtils.load(ConnectorFactoryDescriptor.class).iterator();
        while (iter.hasNext() && result == null) {
            ConnectorFactoryDescriptor desc = iter.next();
            ConnectorFactoryCreator creator = desc.getCreator(serviceId);
            if (creator != null) {
                result = creator.createConnectorParameter();
            }
        }
        return result;
    }

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, 
        Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, null, null, null, null, null, oClass, iClass, coClass, ciClass);
    }
    
    // checkstyle: stop parameter number check

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param params connector params to use, may be <b>null</b> for implicitly obtaining the default connector params
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, ConnectorParameter params,
        Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, params, null, null, null, null, oClass, iClass, coClass, ciClass);
    }
    
    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param params connector params to use, may be <b>null</b> for implicitly obtaining the default connector params
     * @param inPathSupplier function returning the actual input base path to use for data accesses, may be <b>null</b>
     * @param outPathSupplier function returning the actual output base path to use for data accesses, may be 
     *     <b>null</b>
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, ConnectorParameter params,
        Supplier<String> inPathSupplier, Supplier<String> outPathSupplier,
        Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, params, null, null, inPathSupplier, outPathSupplier, oClass, iClass, 
            coClass, ciClass);
    }    

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param inPathSupplier function returning the actual input base path to use for data accesses, may be <b>null</b>
     * @param outPathSupplier function returning the actual output base path to use for data accesses, may be 
     *     <b>null</b>
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, 
        Supplier<String> inPathSupplier, Supplier<String> outPathSupplier,
        Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, null, null, null, inPathSupplier, outPathSupplier, oClass, iClass, 
            coClass, ciClass);
    }

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * becomes active if {@code metrics} is not <b>null</b>
     * @param metrics the metrics provider to use, <b>null</b> for no metric measurements
     * @param log the log file to use to record individual measurements in experiments, <b>null</b> for no logging. Only
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId,
        MetricsProvider metrics, File log, Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, null, metrics, log, null, null, oClass, iClass, 
            coClass, ciClass);
    }

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param params connector params to use, may be <b>null</b> for implicitly obtaining the default connector params
     * becomes active if {@code metrics} is not <b>null</b>
     * @param metrics the metrics provider to use, <b>null</b> for no metric measurements
     * @param log the log file to use to record individual measurements in experiments, <b>null</b> for no logging. Only
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, ConnectorParameter params,
        MetricsProvider metrics, File log, Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        return createConnector(serviceId, params, metrics, log, null, null, oClass, iClass, 
            coClass, ciClass);
    }

    /**
     * Creates a connector for a given {@code serviceId}. Connector instances may only be available after the app 
     * build process has been completed once.
     * 
     * @param <O> the output type from the underlying machine/platform
     * @param <I> the input type to the underlying machine/platform
     * @param <CO> the output type of the connector
     * @param <CI> the input type of the connector
     * @param serviceId the id of the service to create the connector for (not the plugin id!)
     * @param params connector params to use, may be <b>null</b> for implicitly obtaining the default connector params
     * @param metrics the metrics provider to use, <b>null</b> for no metric measurements
     * @param log the log file to use to record individual measurements in experiments, <b>null</b> for no logging. Only
     * becomes active if {@code metrics} is not <b>null</b>
     * @param inPathSupplier function returning the actual input base path to use for data accesses, may be <b>null</b>
     * @param outPathSupplier function returning the actual output base path to use for data accesses, may be 
     *     <b>null</b>
     * @param oClass the actual type of {@code O}
     * @param iClass the actual type of {@code I}
     * @param coClass the actual type of {@code CO}
     * @param ciClass the actual type of {@code CI}
     * @return the connector or <b>null</b> if no connector can be created
     */
    public static <O, I, CO, CI> Connector<O, I, CO, CI> createConnector(String serviceId, ConnectorParameter params,
        MetricsProvider metrics, File log, Supplier<String> inPathSupplier, Supplier<String> outPathSupplier,
        Class<O> oClass, Class<I> iClass, Class<CO> coClass, Class<CI> ciClass) {
        Connector<O, I, CO, CI> result = null;
        Iterator<ConnectorFactoryDescriptor> iter 
            = ServiceLoaderUtils.load(ConnectorFactoryDescriptor.class).iterator();
        while (iter.hasNext() && result == null) {
            ConnectorFactoryDescriptor desc = iter.next();
            ConnectorFactoryCreator creator = desc.getCreator(serviceId);
            if (creator != null) {
                ConnectorParameter p = null == params ? creator.createConnectorParameter() : params;
                ProtocolAdapter<O, I, CO, CI>[] adapter = creator.createProtocolAdapter(metrics, log, inPathSupplier, 
                    outPathSupplier, oClass, iClass, coClass, ciClass);
                result = createConnector(creator.getPluginId(), p, adapter);
            }
        }
        return result;
    }
    
    // checkstyle: resume parameter number check
    
    /**
     * Creates a channeled input/output serializer for the given {@code serviceId} and the given type {@code cls}. If 
     * serializers are registered, they shall be available already in early app build stages so that service unit test 
     * can rely on the instances.
     * 
     * @param <T> the data type
     * @param serviceId the service id
     * @param input input (parser) or output formatter
     * @param cls the data type
     * @return the serializer or <b>null</b> if unknown
     */
    public static <T> ChanneledSerializer<T> createChanneledSerializer(String serviceId, boolean input, Class<T> cls) {
        ChanneledSerializer<T> result = null;
        Iterator<ConnectorFactoryDescriptor> iter 
            = ServiceLoaderUtils.load(ConnectorFactoryDescriptor.class).iterator();
        while (iter.hasNext() && result == null) {
            ConnectorFactoryDescriptor desc = iter.next();
            ConnectorFactoryCreator creator = desc.getCreator(serviceId);
            if (creator != null) {
                if (input) {
                    result = creator.createChanneledInputSerializer(cls);
                } else {
                    result = creator.createChanneledOutputSerializer(cls);
                }
            }
        }
        return result;
    }

}
