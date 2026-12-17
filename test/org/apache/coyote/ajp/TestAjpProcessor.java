/*
 *  Licensed to the Apache Software Foundation (ASF) under one or more
 *  contributor license agreements.  See the NOTICE file distributed with
 *  this work for additional information regarding copyright ownership.
 *  The ASF licenses this file to You under the Apache License, Version 2.0
 *  (the "License"); you may not use this file except in compliance with
 *  the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.apache.coyote.ajp;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.PreDestroy;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpUpgradeHandler;
import javax.servlet.http.WebConnection;

import org.junit.Assert;
import org.junit.Test;

import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;

public class TestAjpProcessor extends AjpBaseTest {

    /*
     * HTTP upgrade is not supported by AJP. The attempt to upgrade must fail and the HttpUpgradeHandler instance, that
     * has been created by the time the failure is detected, must be destroyed rather than leaked.
     */
    @Test
    public void testUpgradeNotSupported() throws Exception {
        Tomcat tomcat = getTomcatInstance();

        // No file system docBase required
        Context ctx = tomcat.addContext("", null);

        UpgradeAttemptServlet servlet = new UpgradeAttemptServlet();
        Tomcat.addServlet(ctx, "servlet", servlet);
        ctx.addServletMappingDecoded("/", "servlet");

        tomcat.start();

        SimpleAjpClient ajpClient = new SimpleAjpClient();
        ajpClient.setPort(getPort());
        ajpClient.connect();

        TesterAjpMessage forwardMessage = ajpClient.createForwardMessage();
        forwardMessage.end();
        TesterAjpMessage responseHeaders = ajpClient.sendMessage(forwardMessage);
        TestAbstractAjpProcessor.validateResponseHeaders(responseHeaders, 200, "200");

        Assert.assertTrue(servlet.attempted.await(5, TimeUnit.SECONDS));
        Assert.assertTrue("The upgrade attempt must fail", servlet.failure.get() != null);
        Assert.assertTrue(servlet.failure.get().toString(),
                servlet.failure.get() instanceof UnsupportedOperationException);
        Assert.assertTrue("The HttpUpgradeHandler must have been created", UpgradeAttemptHandler.created.get());
        Assert.assertTrue("The HttpUpgradeHandler must be destroyed", UpgradeAttemptHandler.destroyed.get());
        Assert.assertFalse("The HttpUpgradeHandler must not be initialised", UpgradeAttemptHandler.initialised.get());
        Assert.assertFalse("destroy() must not be called if init() was not called",
                UpgradeAttemptHandler.destroyMethodCalled.get());

        ajpClient.disconnect();
    }


    static final class UpgradeAttemptServlet extends HttpServlet {

        private static final long serialVersionUID = 1L;

        private final transient CountDownLatch attempted = new CountDownLatch(1);
        private final transient AtomicReference<Throwable> failure = new AtomicReference<>();

        @Override
        protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
            try {
                req.upgrade(UpgradeAttemptHandler.class);
            } catch (Throwable t) {
                failure.set(t);
            }
            resp.setStatus(HttpServletResponse.SC_OK);
            attempted.countDown();
        }
    }


    public static class UpgradeAttemptHandler implements HttpUpgradeHandler {

        static final AtomicBoolean created = new AtomicBoolean();
        static final AtomicBoolean initialised = new AtomicBoolean();
        static final AtomicBoolean destroyed = new AtomicBoolean();
        static final AtomicBoolean destroyMethodCalled = new AtomicBoolean();

        public UpgradeAttemptHandler() {
            created.set(true);
        }

        @Override
        public void init(WebConnection connection) {
            initialised.set(true);
        }

        @Override
        public void destroy() {
            destroyMethodCalled.set(true);
        }

        @PreDestroy
        public void preDestroy() {
            destroyed.set(true);
        }
    }

}
