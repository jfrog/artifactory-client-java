package org.jfrog.artifactory.client;

import com.sun.net.httpserver.HttpServer;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.testng.Assert.assertEquals;

/**
 * Verifies {@code repository(key).exists()} against a local HTTP server that answers GET with a configurable status
 * code. Artifactory 7.168+ answers HEAD with 403 to non-admin users even when they can read the repository
 * (RTDEV-112851), so exists() uses GET.
 */
public class RepositoryExistsTest {

    private static final String PATH = "/artifactory/api/repositories/libs";

    private HttpServer server;
    private Artifactory artifactory;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int getStatus;

    @BeforeClass
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getRawPath());
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(getStatus, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
            exchange.close();
        });
        server.start();
        artifactory = ArtifactoryClientBuilder.create()
                .setUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/artifactory")
                .setUsername("user")
                .setPassword("password")
                .build();
    }

    @AfterClass(alwaysRun = true)
    public void stopServer() {
        if (artifactory != null) {
            artifactory.close();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeMethod
    public void reset() {
        requests.clear();
    }

    @DataProvider(name = "statuses")
    public Object[][] statuses() {
        return new Object[][]{
                {200, true},
                {204, true},
                {400, false},
                {401, false},
                {403, false},
                {404, false},
                {500, false},
        };
    }

    @Test(dataProvider = "statuses")
    public void existsDependsOnGetStatus(int status, boolean expected) {
        getStatus = status;
        assertEquals(artifactory.repository("libs").exists(), expected);
        assertEquals(requests, Arrays.asList("GET " + PATH));
    }

    @Test(expectedExceptions = IOException.class)
    public void connectionFailurePropagates() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        try (Artifactory closed = ArtifactoryClientBuilder.create()
                .setUrl("http://127.0.0.1:" + port + "/artifactory")
                .setUsername("user")
                .setPassword("password")
                .build()) {
            closed.repository("libs").exists();
        }
    }
}
