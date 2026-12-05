package test.de.iip_ecosphere.platform.connectors.rest;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import de.iip_ecosphere.platform.connectors.Connector;
import de.iip_ecosphere.platform.connectors.ConnectorDescriptor;
import de.iip_ecosphere.platform.connectors.ConnectorExtensionDescriptor.DefaultConnectorExtension;
import de.iip_ecosphere.platform.connectors.ConnectorParameter;
import de.iip_ecosphere.platform.connectors.ConnectorParameter.ConnectorParameterBuilder;
import de.iip_ecosphere.platform.connectors.events.StringTriggerQuery;
import de.iip_ecosphere.platform.connectors.rest.RESTConnector;
import de.iip_ecosphere.platform.connectors.rest.RESTItem;
import de.iip_ecosphere.platform.connectors.types.ProtocolAdapter;
import de.iip_ecosphere.platform.connectors.types.TranslatingProtocolAdapter;
import de.iip_ecosphere.platform.support.Endpoint;
import de.iip_ecosphere.platform.support.Schema;
import de.iip_ecosphere.platform.support.ServerAddress;
import de.iip_ecosphere.platform.support.TimeUtils;
import de.iip_ecosphere.platform.support.iip_aas.ActiveAasBase;
import de.iip_ecosphere.platform.support.iip_aas.ActiveAasBase.NotificationMode;
import de.iip_ecosphere.platform.support.logging.Logger;
import de.iip_ecosphere.platform.support.logging.LoggerFactory;
import de.iip_ecosphere.platform.transport.connectors.ReceptionCallback;
import test.de.iip_ecosphere.platform.connectors.ConnectorTest;
import test.de.iip_ecosphere.platform.support.TestWithPlugin;

public class RESTConnectorTest extends TestWithPlugin {

    private static final String CONN_SET_ID = "set";
    private static final String CONN_SINGLE_ID = "single";
    private static final Logger LOGGER = LoggerFactory.getLogger(RESTConnectorTest.class);
    private static TestServer testServer;
    private static String expectedStringValue = "Hello World!";
    private static Schema schema = Schema.HTTP;
    private static String host = ServerAddress.LOCALHOST;
    private static int port;
    
    static {
        addPluginLocation("support", "support.json-jackson");
    }
    
    /**
     * Creates an instance of this test.
     */
    public RESTConnectorTest() {
    }

    /**
     * Sets the test up by starting an embedded REST server.
     */
    @BeforeClass
    public static void init() {
        testServer = new TestServer();
        port = testServer.start();
        LOGGER.info("RESTConnectorTest -> REST server started on port {}", port);
    }

    /**
     * Shuts down the test server.
     */
    @AfterClass
    public static void shutdown() {
        LOGGER.info("RESTConnectorTest -> REST server stopped");
        if (null != testServer) {
            testServer.stop();
        }
    }

    /**
     * Tests the connector in polling mode.
     * 
     * @throws IOException          in case that creating the connector fails
     * @throws InterruptedException
     */
    @Test
    public void testWithPolling() throws IOException, InterruptedException {
        LOGGER.info("RESTConnectorTest -> testWithPolling()");

        testRequestTypeSingle(null);
        testRequestTypeSingle("/TestServer/api1/");
        testRequestTypeSingle(schema.toUri() + host + ":" + port + "/TestServer/api/");
        testRequestTypeSingleWP();
        testRequestTypeSet();
        testRequestTypeSetWP();
    }

    /**
     * Test with RequestType = Single.
     * 
     * @param path to send in via {@link StringTriggerQuery}, may be <b>null</b> for none
     */
    private void testRequestTypeSingle(String path) {
        LOGGER.info("RESTConnectorTest -> testWithPolling() -> testRequestTypeSingle()");

        ActiveAasBase.setNotificationMode(NotificationMode.NONE);

        RESTConnector<MachineOutputSingle, MachineInputSingle> connector = new RESTConnector<>(
                getProtocolAdapterSingle());
        connector.setInstanceIdentification(CONN_SINGLE_ID);

        try {
            connector.connect(getConnectorParameter("single", path));
            if (null != path) {
                connector.trigger(new StringTriggerQuery(path));
            }                
            AtomicReference<MachineOutputSingle> restReference = new AtomicReference<MachineOutputSingle>();
            AtomicInteger count = new AtomicInteger(0);
            connector.setReceptionCallback(createCallbackSingle(restReference, count));

            ConnectorTest.assertInstance(connector, true);
            MachineOutputSingle rest = restReference.get();

            while (rest == null) {
                TimeUtils.sleep(10);
                rest = restReference.get();
            }

            Assert.assertNotNull(rest);
            Assert.assertEquals(expectedStringValue, rest.getStringValue().getValue());
            Assert.assertEquals(1, toShort(rest.getShortValue().getValue()));
            Assert.assertEquals(100, toInt(rest.getIntegerValue().getValue()));
            Assert.assertEquals(10000, toLong(rest.getLongValue().getValue()));
            Assert.assertEquals((float) Math.PI, toFloat(rest.getFloatValue().getValue()), 0.001);
            Assert.assertEquals(Math.PI, toDouble(rest.getDoubleValue().getValue()), 0.001);

            MachineInputSingle input = new MachineInputSingle();
            expectedStringValue = "New String Value";
            input.setStringValue(expectedStringValue);
            connector.write(input);

            int currentCount = count.get();
            int targetCount = currentCount + 1;

            while (currentCount < targetCount) {
                TimeUtils.sleep(10);
                rest = restReference.get();
                currentCount = count.get();
            }

            Assert.assertEquals(expectedStringValue, rest.getStringValue().getValue());

            System.out.println("");
            LOGGER.info("testRequestTypeSingle() -> success" + "\n");
            connector.disconnect();

        } catch (IOException e) {

            e.printStackTrace();
        }
    }
    
    /**
     * Turns {@code value} to a short. Considers string.
     * 
     * @param value the value
     * @return the short value
     * @throws NullPointerException if {@code value} is null
     */
    private static short toShort(Object value) {
        short result;
        if (value instanceof Number) {
            result = ((Number) value).shortValue();
        } else { // risk NPE here for now
            result = Short.parseShort(value.toString());
        }
        return result;
    }

    /**
     * Turns {@code value} to an int. Considers string.
     * 
     * @param value the value
     * @return the int value
     * @throws NullPointerException if {@code value} is null
     */
    private static int toInt(Object value) {
        int result;
        if (value instanceof Number) {
            result = ((Number) value).intValue();
        } else { // risk NPE here for now
            result = Integer.parseInt(value.toString());
        }
        return result;
    }

    /**
     * Turns {@code value} to an int. Considers string.
     * 
     * @param value the value
     * @return the long value
     * @throws NullPointerException if {@code value} is null
     */
    private static long toLong(Object value) {
        long result;
        if (value instanceof Number) {
            result = ((Number) value).longValue();
        } else { // risk NPE here for now
            result = Long.parseLong(value.toString());
        }
        return result;
    }

    /**
     * Turns {@code value} to a float. Considers string.
     * 
     * @param value the value
     * @return the float value
     * @throws NullPointerException if {@code value} is null
     */
    private static float toFloat(Object value) {
        float result;
        if (value instanceof Number) {
            result = ((Number) value).floatValue();
        } else { // risk NPE here for now
            result = Float.parseFloat(value.toString());
        }
        return result;
    }

    /**
     * Turns {@code value} to a double. Considers string.
     * 
     * @param value the value
     * @return the double value
     * @throws NullPointerException if {@code value} is null
     */
    private static double toDouble(Object value) {
        double result;
        if (value instanceof Number) {
            result = ((Number) value).doubleValue();
        } else { // risk NPE here for now
            result = Double.parseDouble(value.toString());
        }
        return result;
    }

    /**
     * Test with RequestType = SingleWP.
     */
    private void testRequestTypeSingleWP() {
        LOGGER.info("RESTConnectorTest -> testWithPolling() -> testRequestTypeSingleWP()");

        ActiveAasBase.setNotificationMode(NotificationMode.NONE);

        RESTConnector<MachineOutputSingle, MachineInputSingle> connector = new RESTConnector<>(
                getProtocolAdapterSingle());
        connector.setInstanceIdentification(CONN_SINGLE_ID);

        try {
            connector.connect(getConnectorParameter("singleWP", null));
            AtomicReference<MachineOutputSingle> restReference = new AtomicReference<MachineOutputSingle>();
            AtomicInteger count = new AtomicInteger(0);
            connector.setReceptionCallback(createCallbackSingle(restReference, count));

            ConnectorTest.assertInstance(connector, true);

            MachineOutputSingle rest = restReference.get();

            while (rest == null) {
                TimeUtils.sleep(10);
                rest = restReference.get();
            }

            Assert.assertNotNull(rest);
            Assert.assertEquals("New String Value", rest.getStringValue().getValue());
            Assert.assertEquals(1, toShort(rest.getShortValue().getValue()));
            Assert.assertEquals(100, toInt(rest.getIntegerValue().getValue()));
            Assert.assertEquals(10000, toLong(rest.getLongValue().getValue()));
            Assert.assertEquals((float) Math.PI, toFloat(rest.getFloatValue().getValue()), 0.001);
            Assert.assertEquals(Math.PI, toDouble(rest.getDoubleValue().getValue()), 0.001);

            MachineInputSingle input = new MachineInputSingle();
            input.setStringValue("Hello World!");
            connector.write(input);

            int currentCount = count.get();
            int targetCount = currentCount + 1;

            while (currentCount < targetCount) {
                TimeUtils.sleep(5);
                rest = restReference.get();
                currentCount = count.get();
            }

            Assert.assertEquals("Hello World!", rest.getStringValue().getValue());

            System.out.println("");
            LOGGER.info("testRequestTypeSingleWP() -> success" + "\n");
            connector.disconnect();

        } catch (IOException e) {

            e.printStackTrace();
        }
    }
    
    
    /**
     * Connector extension providing the response classes.
     * 
     * @author Holger Eichelberger, SSE
     */
    public static class SetTestConnectorExtension extends DefaultConnectorExtension<Class<?>[]> {

        /**
         * Creates an instance. [JSL]
         */
        public SetTestConnectorExtension() {
            super(CONN_SET_ID, () -> new Class[]{TestServerResponseSetRestType.class});
        }
        
    }

    /**
     * Connector extension providing the response classes.
     * 
     * @author Holger Eichelberger, SSE
     */
    public static class SingleTestConnectorExtension extends DefaultConnectorExtension<Class<?>[]> {

        /**
         * Creates an instance. [JSL]
         */
        public SingleTestConnectorExtension() {
            super(CONN_SINGLE_ID, () -> new Class[]{TestServerResponsSingleRestType.class});
        }
        
    }

    /**
     * Test with RequestType = Set.
     */
    private void testRequestTypeSet() {
        LOGGER.info("RESTConnectorTest -> testWithPolling() -> testRequestTypeSet()");

        ActiveAasBase.setNotificationMode(NotificationMode.NONE);

        RESTConnector<MachineOutputSet, MachineInputSet> connector = 
                new RESTConnector<>(getProtocolAdapterSet());
        connector.setInstanceIdentification(CONN_SET_ID);

        try {
            connector.connect(getConnectorParameter("set", null));
            AtomicReference<MachineOutputSet> restReference = new AtomicReference<MachineOutputSet>();
            AtomicInteger count = new AtomicInteger(0);
            connector.setReceptionCallback(createCallbackSet(restReference, count));

            ConnectorTest.assertInstance(connector, true);

            MachineOutputSet rest = restReference.get();

            while (rest == null) {
                TimeUtils.sleep(10);
                rest = restReference.get();
            }

            Assert.assertNotNull(rest);
            Assert.assertEquals("Hello World!", rest.getStringValue().getValue());
            Assert.assertEquals(1, toShort(rest.getShortValue().getValue()));
            Assert.assertEquals(100, toInt(rest.getIntegerValue().getValue()));
            Assert.assertEquals(10000, toLong(rest.getLongValue().getValue()));
            Assert.assertEquals((float) Math.PI, toFloat(rest.getFloatValue().getValue()), 0.001);
            Assert.assertEquals(Math.PI, toDouble(rest.getDoubleValue().getValue()), 0.001);

            System.out.println("");
            LOGGER.info("testRequestTypeSet() -> success" + "\n");
            connector.disconnect();

        } catch (IOException e) {

            e.printStackTrace();
        }
    }

    /**
     * Test with RequestType = SetWP.
     */
    private void testRequestTypeSetWP() {
        LOGGER.info("RESTConnectorTest -> testWithPolling() -> testRequestTypeSetWP()");

        ActiveAasBase.setNotificationMode(NotificationMode.NONE);

        RESTConnector<MachineOutputSet, MachineInputSet> connector = 
                new RESTConnector<>(getProtocolAdapterSet());
        connector.setInstanceIdentification(CONN_SET_ID);

        try {
            connector.connect(getConnectorParameter("setWP", null));
            AtomicReference<MachineOutputSet> restReference = new AtomicReference<MachineOutputSet>();
            AtomicInteger count = new AtomicInteger(0);
            connector.setReceptionCallback(createCallbackSet(restReference, count));

            ConnectorTest.assertInstance(connector, true);

            MachineOutputSet rest = restReference.get();

            while (rest == null) {
                TimeUtils.sleep(10);
                rest = restReference.get();
            }

            Assert.assertNotNull(rest);
            Assert.assertEquals("Hello World!", rest.getStringValue().getValue());
            Assert.assertEquals(1, toShort(rest.getShortValue().getValue()));
            Assert.assertEquals(100, toInt(rest.getIntegerValue().getValue()));
            Assert.assertEquals(10000, toLong(rest.getLongValue().getValue()));
            Assert.assertEquals((float) Math.PI, toFloat(rest.getFloatValue().getValue()), 0.001);
            Assert.assertEquals(Math.PI, toDouble(rest.getDoubleValue().getValue()), 0.001);

            System.out.println("");
            LOGGER.info("testRequestTypeSetWP() -> success" + "\n");
            connector.disconnect();

        } catch (IOException e) {

            e.printStackTrace();
        }
    }

    /**
     * Creates and returns a ProtocolAdapter for testing.
     * 
     * @return ProtocolAdapter for testing
     */
    private ProtocolAdapter<RESTItem, Object, MachineOutputSingle, MachineInputSingle> getProtocolAdapterSingle() {

        ProtocolAdapter<RESTItem, Object, MachineOutputSingle, MachineInputSingle> adapter = 
                new TranslatingProtocolAdapter<RESTItem, Object, MachineOutputSingle, MachineInputSingle>(
                new MachineOutputTranslatorSingle<RESTItem>(false, RESTItem.class),
                new MachineInputTranslatorSingle<Object>());

        return adapter;
    }

    /**
     * Creates and returns a ProtocolAdapter for testing.
     * 
     * @return ProtocolAdapter for testing
     */
    private ProtocolAdapter<RESTItem, Object, MachineOutputSet, MachineInputSet> getProtocolAdapterSet() {

        ProtocolAdapter<RESTItem, Object, MachineOutputSet, MachineInputSet> adapter = 
                new TranslatingProtocolAdapter<RESTItem, Object, MachineOutputSet, MachineInputSet>(
                new MachineOutputTranslatorSet<RESTItem>(false, RESTItem.class), 
                new MachineInputTranslatorSet<Object>());

        return adapter;
    }

    /**
     * Creates and returns a ReceptionCallback&lt;MachineOutputSingle&gt; for the
     * Connector.
     * 
     * @param restRef AtomicReference&lt;MachineOutputSingle&gt; to set received data
     * @return ReceptionCallback&lt;MachineOutputSingle&gt; callback
     */
    private ReceptionCallback<MachineOutputSingle> createCallbackSingle(AtomicReference<MachineOutputSingle> restRef,
            AtomicInteger count) {

        ReceptionCallback<MachineOutputSingle> callback = new ReceptionCallback<MachineOutputSingle>() {

            @Override
            public void received(MachineOutputSingle data) {
                restRef.set(data);
                count.incrementAndGet();
            }

            @Override
            public Class<MachineOutputSingle> getType() {
                return MachineOutputSingle.class;
            }
        };

        return callback;
    }

    /**
     * Creates and returns a ReceptionCallback&lt;MachineOutputSet&gt; for the Connector.
     * 
     * @param restRef AtomicReference&lt;MachineOutputSet&gt; to set received data
     * @return ReceptionCallback&lt;MachineOutputSet&gt; callback
     */
    private ReceptionCallback<MachineOutputSet> createCallbackSet(AtomicReference<MachineOutputSet> restRef,
            AtomicInteger count) {

        ReceptionCallback<MachineOutputSet> callback = new ReceptionCallback<MachineOutputSet>() {

            @Override
            public void received(MachineOutputSet data) {
                restRef.set(data);
                count.incrementAndGet();
            }

            @Override
            public Class<MachineOutputSet> getType() {
                return MachineOutputSet.class;
            }
        };

        return callback;
    }

    /**
     * Returns the connector descriptor.
     * 
     * @return the connector descriptor
     */
    protected Class<? extends ConnectorDescriptor> getConnectorDescriptor() {
        return RESTConnector.Descriptor.class;
    }

    /**
     * Returns the connector parameters for
     * {@link Connector#connect(ConnectorParameter)}.
     * 
     * @param type the type to create the connector parameter for
     * @param path to send in via {@link StringTriggerQuery}, may be <b>null</b> for none; only taken into account 
     *   here if full URL
     * @return the connector parameters
     */
    protected ConnectorParameter getConnectorParameter(String type, String path) {
        testServer.setEndpointPrefix(null); // reset

        Endpoint endpoint = new Endpoint(schema, host, port, "TestServer/api/");
        String endpointPath = endpoint.toUri();
        // special case, only if specified and full URI, then take over as endpoint path
        if (null != path && path.contains("://")) {
            try {
                endpointPath = path;
                testServer.setEndpointPrefix(endpointPath);
            } catch (IllegalArgumentException e) {
            }
        }

        String endpoints = null;
        if (type.equals("single")) {
            endpoints = testServer.getEndpointDescriptionSingle();
        } else if (type.equals("singleWP")) {
            endpoints = testServer.getEndpointDescriptionSingleWP();
        } else if (type.equals("set")) {
            endpoints = testServer.getEndpointDescriptionSet();
        } else if (type.equals("setWP")) {
            endpoints = testServer.getEndpointDescriptionSetWP();
        }

        ConnectorParameterBuilder testParameter = ConnectorParameterBuilder.newBuilder(endpoint);
        testParameter.setApplicationInformation("App_Id", "App_Description");
        testParameter.setEndpointPath(endpointPath);
        testParameter.setSpecificSetting("SERVER_STRUCTURE", endpoints);

        return testParameter.build();
    }

}
