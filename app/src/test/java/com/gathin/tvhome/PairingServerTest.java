package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class PairingServerTest {
    private final BlockingQueue<Dashboards.Item> received = new LinkedBlockingQueue<>();
    private PairingServer server;
    private boolean browser;
    private URI address;

    @Before public void open() throws Exception {
        open(null);
    }

    private void open(Dashboards.Item edited) throws Exception {
        if (server != null) server.close();
        server = new PairingServer(InetAddress.getByName("127.0.0.1"), edited, browser, received::add);
        address = URI.create(server.url());
    }

    @After public void close() {
        server.close();
    }

    private String send(String request) throws IOException {
        try (Socket socket = new Socket(address.getHost(), address.getPort())) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream answer = new ByteArrayOutputStream();
            InputStream in = socket.getInputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) answer.write(buffer, 0, n);
            return new String(answer.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private String get(String path) throws IOException {
        return send("GET " + path + " HTTP/1.1\r\nHost: tv\r\n\r\n");
    }

    private String post(String path, String name, String url) throws IOException {
        String body = "url=" + URLEncoder.encode(url, "UTF-8") + "&name=" + URLEncoder.encode(name, "UTF-8");
        return send("POST " + path + " HTTP/1.1\r\nHost: tv\r\nContent-Length: " + body.length() + "\r\n\r\n" + body);
    }

    @Test public void takesOneDashboard() throws Exception {
        assertTrue(get(address.getPath()).startsWith("HTTP/1.1 200 "));
        assertTrue(post(address.getPath(), "Сату", "https://example.com/a?b=1&c=2").startsWith("HTTP/1.1 200 "));
        Dashboards.Item item = received.poll(5, TimeUnit.SECONDS);
        assertNotNull(item);
        assertEquals("Сату", item.name);
        assertEquals("https://example.com/a?b=1&c=2", item.url);
        post(address.getPath(), "Екінші", "https://example.com/b");
        assertNull(received.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test public void onlyThePathInTheCodeAnswers() throws Exception {
        for (String path : new String[]{"/", "/favicon.ico", address.getPath() + "0", address.getPath() + "?x"})
            assertTrue(path, get(path).startsWith("HTTP/1.1 404 "));
        assertTrue(post("/", "x", "https://example.com/").startsWith("HTTP/1.1 404 "));
        assertNull(received.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test public void aBadLinkCanBeCorrected() throws Exception {
        String answer = post(address.getPath(), "\"><script>", "http://example.com/<b>");
        assertTrue(answer.contains("role=alert"));
        assertTrue(answer.contains("http://example.com/&lt;b&gt;"));
        assertFalse(answer.contains("<script>"));
        assertNull(received.poll(300, TimeUnit.MILLISECONDS));
        post(address.getPath(), "", "https://example.com/");
        assertEquals("example.com", received.poll(5, TimeUnit.SECONDS).name);
    }

    @Test public void theFormHoldsWhatIsBeingChanged() throws Exception {
        assertFalse(get(address.getPath()).contains("example.com"));
        open(new Dashboards.Item("Ескі \"ат\"", "https://example.com/old"));
        String answer = get(address.getPath());
        assertTrue(answer.contains("https://example.com/old"));
        assertTrue(answer.contains("Ескі &quot;ат&quot;"));
    }

    @Test public void tooMuchOrBrokenInputIsDropped() throws Exception {
        assertTrue(send("POST " + address.getPath() + " HTTP/1.1\r\nContent-Length: 999999\r\n\r\n").startsWith("HTTP/1.1 413 "));
        assertEquals("", send("POST " + address.getPath() + " HTTP/1.1\r\nContent-Length: x\r\n\r\n"));
        assertTrue(get(address.getPath()).startsWith("HTTP/1.1 200 "));
    }

    @Test public void anIdlePhoneDoesNotBlockAnother() throws Exception {
        try (Socket idle = new Socket(address.getHost(), address.getPort())) {
            assertTrue(idle.isConnected());
            long start = System.nanoTime();
            get(address.getPath());
            assertTrue(System.nanoTime() - start < 3_000_000_000L);
        }
    }

    @Test(expected = ConnectException.class) public void closedMeansClosed() throws Exception {
        server.close();
        get(address.getPath());
    }

    @Test public void theBrowsersFormTakesASearch() throws Exception {
        browser = true;
        open(null);
        assertTrue(get(address.getPath()).contains("іздейтін сөз"));
        String body = "url=" + URLEncoder.encode("жаңа кино 2026", "UTF-8");
        send("POST " + address.getPath() + " HTTP/1.1\r\nHost: tv\r\nContent-Length: " + body.length() + "\r\n\r\n" + body);
        Dashboards.Item item = received.poll(5, TimeUnit.SECONDS);
        assertNotNull(item);
        assertEquals(WebAddress.resolve("жаңа кино 2026"), item.url);
    }
}
