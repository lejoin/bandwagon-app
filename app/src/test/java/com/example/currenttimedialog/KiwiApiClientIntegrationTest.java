package com.example.currenttimedialog;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class KiwiApiClientIntegrationTest {
    private ServerSocket server;
    private Thread serverThread;
    private KiwiApiClient client;
    private final AtomicReference<String> method = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @Before public void setUp() throws Exception {
        server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"));
        serverThread = new Thread(this::serve); serverThread.start();
        client = new KiwiApiClient("http://127.0.0.1:" + server.getLocalPort() + "/v1/");
    }

    @After public void tearDown() throws Exception { client.shutdown(); server.close(); serverThread.join(1000); }

    @Test public void postsCredentialsInBodyAndParsesResponse() throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<ServerInfo> result = new AtomicReference<>(); AtomicReference<Exception> failure = new AtomicReference<>();
        client.getServiceInfo(new ServerCredential("id", "", "123", "secret-key"), new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(ServerInfo value) { result.set(value); done.countDown(); }
            @Override public void onError(KiwiApiClient.ApiError error) { failure.set(error); done.countDown(); }
        });
        assertTrue(done.await(3, TimeUnit.SECONDS)); assertNull(failure.get()); assertNotNull(result.get());
        assertEquals("POST", method.get()); assertEquals("veid=123&api_key=secret-key", body.get());
        assertEquals(ServerInfo.State.ONLINE, result.get().state); assertEquals("demo", result.get().hostname); assertEquals("1.2.3.4", result.get().ipAddress);
    }

    @Test public void mapsForbiddenResponseToAuthError() throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<KiwiApiClient.ApiError> failure = new AtomicReference<>();
        client.power(new ServerCredential("id", "", "123", "secret-key"), "start", new KiwiApiClient.Callback<JSONObject>() {
            @Override public void onSuccess(JSONObject value) { done.countDown(); }
            @Override public void onError(KiwiApiClient.ApiError error) { failure.set(error); done.countDown(); }
        });
        assertTrue(done.await(3, TimeUnit.SECONDS)); assertNotNull(failure.get()); assertEquals(KiwiApiClient.ApiError.Kind.AUTH, failure.get().kind);
    }

    @Test public void shellExitCodeIsReturnedAsResultNotApiFailure() throws Exception {
        CountDownLatch done = new CountDownLatch(1); AtomicReference<JSONObject> result = new AtomicReference<>(); AtomicReference<KiwiApiClient.ApiError> failure = new AtomicReference<>();
        client.basicShellExec(new ServerCredential("id", "", "123", "secret-key"), "missing-command", new KiwiApiClient.Callback<>() {
            @Override public void onSuccess(JSONObject value) { result.set(value); done.countDown(); }
            @Override public void onError(KiwiApiClient.ApiError error) { failure.set(error); done.countDown(); }
        });
        assertTrue(done.await(3, TimeUnit.SECONDS)); assertNull(failure.get()); assertNotNull(result.get()); assertEquals(127, result.get().optInt("error")); assertEquals("not found", result.get().optString("message"));
        assertTrue(body.get().contains("command=missing-command"));
    }

    private void serve() {
        while (!server.isClosed()) try (Socket socket = server.accept()) { respond(socket); } catch (Exception ignored) { }
    }

    private void respond(Socket socket) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        String first = reader.readLine(); if (first == null) return; String[] request = first.split(" "); method.set(request[0]); String path = request[1];
        int length = 0; String line; while ((line = reader.readLine()) != null && !line.isEmpty()) if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
        char[] chars = new char[length]; int read = 0; while (read < length) { int count = reader.read(chars, read, length - read); if (count < 0) break; read += count; } body.set(new String(chars, 0, read));
        int status = path.endsWith("/start") ? 403 : 200;
        String response = status == 403 ? "{\"error\":1}" : path.endsWith("/basicShell/exec") ? "{\"error\":127,\"message\":\"not found\"}" : "{\"error\":0,\"ve_status\":\"running\",\"hostname\":\"demo\",\"ip_addresses\":[\"1.2.3.4\"],\"plan_monthly_data\":1000,\"data_counter\":250}";
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8); String reason = status == 200 ? "OK" : "Forbidden";
        OutputStream out = socket.getOutputStream(); out.write(("HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8)); out.write(bytes); out.flush();
    }
}
