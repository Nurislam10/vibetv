package com.gathin.tvhome;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The form a phone fills in to add a dashboard. It answers only while the QR code is on the TV's screen, only on the
 * TV's own network address, and only at the random path in that code, so nobody can add a page without seeing the
 * screen. It takes one valid form and never gives out the dashboards already on the TV.
 */
final class PairingServer implements Closeable {
    private static final int MAX_HEADERS = 16 * 1024;
    private static final int MAX_BODY = 16 * 1024;

    private final ServerSocket socket;
    private final String path;
    private final Dashboards.Item edited;
    private final Consumer<Dashboards.Item> onItem;
    /** The form is for the browser: one field, which takes a search too. */
    private final boolean browser;
    private boolean taken;
    private final ExecutorService workers = new ThreadPoolExecutor(0, 8, 10, TimeUnit.SECONDS, new SynchronousQueue<>(),
            new ThreadPoolExecutor.DiscardPolicy() {
                @Override public void rejectedExecution(Runnable work, ThreadPoolExecutor pool) {
                    ((Connection) work).close();
                }
            });

    /** @param edited the dashboard being changed, whose name and link fill the form, or null for a new one
     *  @param onItem called once, on a worker thread, after the phone has its answer */
    PairingServer(InetAddress address, Dashboards.Item edited, boolean browser, Consumer<Dashboards.Item> onItem)
            throws IOException {
        this.browser = browser;
        this.edited = edited;
        this.onItem = onItem;
        byte[] random = new byte[12];
        new SecureRandom().nextBytes(random);
        StringBuilder secret = new StringBuilder("/");
        for (byte b : random) secret.append(String.format("%02x", b));
        path = secret.toString();
        socket = new ServerSocket(0, 8, address);
        new Thread(this::accept, "DashboardPairing").start();
    }

    String url() {
        return "http://" + socket.getInetAddress().getHostAddress() + ":" + socket.getLocalPort() + path;
    }

    private void accept() {
        while (!socket.isClosed()) {
            try {
                workers.execute(new Connection(socket.accept()));
            } catch (IOException | java.util.concurrent.RejectedExecutionException closed) {
                if (socket.isClosed()) return;
            }
        }
    }

    @Override public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        workers.shutdown();
    }

    private final class Connection implements Runnable {
        private final Socket client;

        Connection(Socket client) {
            this.client = client;
        }

        void close() {
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }

        @Override public void run() {
            Dashboards.Item item = null;
            try {
                client.setSoTimeout(5000);
                item = answer(client.getInputStream(), client.getOutputStream());
            } catch (IOException | RuntimeException dropped) {
                // The phone went away or sent something that is not a form.
            } finally {
                close();
            }
            if (item != null) onItem.accept(item);
        }
    }

    private Dashboards.Item answer(InputStream in, OutputStream out) throws IOException {
        String[] head = headers(in).split("\r\n");
        String[] request = head[0].split(" ");
        if (request.length < 2 || !request[1].equals(path)) {
            send(out, "404 Not Found", page("<h1>Бет табылмады</h1><p>Теледидардағы QR кодты қайта сканерлеңіз.</p>"));
            return null;
        }
        if (request[0].equals("GET")) {
            send(out, "200 OK", form(edited == null ? "" : edited.name, edited == null ? "" : edited.url, null));
            return null;
        }
        if (!request[0].equals("POST")) {
            send(out, "405 Method Not Allowed", page(""));
            return null;
        }
        int length = 0;
        for (String line : head)
            if (line.toLowerCase(java.util.Locale.ROOT).startsWith("content-length:"))
                length = Integer.parseInt(line.substring(15).trim());
        if (length < 0 || length > MAX_BODY) {
            send(out, "413 Payload Too Large", form("", "", "Мәтін тым ұзын."));
            return null;
        }
        byte[] body = new byte[length];
        for (int at = 0; at < length; ) {
            int n = in.read(body, at, length - at);
            if (n < 0) throw new IOException("short body");
            at += n;
        }
        String fields = new String(body, StandardCharsets.US_ASCII);
        String typed = field(fields, "url");
        String url = browser ? WebAddress.resolve(typed) : Dashboards.link(typed);
        if (url == null) {
            send(out, "200 OK", form(field(fields, "name"), typed,
                    browser ? "Сілтеме не іздейтін сөз жазыңыз." : "Сілтеме дұрыс емес: ол https:// деп басталуы керек."));
            return null;
        }
        synchronized (this) {
            if (taken) {
                send(out, "200 OK", page("<h1>Бұл код қолданылып қойған</h1><p>Теледидардан қайта ашыңыз.</p>"));
                return null;
            }
            taken = true;
        }
        try {
            send(out, "200 OK", page(browser ? "<h1>Теледидарға жіберілді</h1><p>Бет теледидарда ашылып жатыр.</p>"
                    : "<h1>Теледидарға жіберілді</h1><p>Енді теледидарға қараңыз: бет дұрыс ашылса, "
                    + "пультпен «Сақтау» дегенді басыңыз.</p>"));
        } catch (IOException gone) {
            // The TV has the link all the same.
        }
        return new Dashboards.Item(Dashboards.name(field(fields, "name"), url), url);
    }

    private static String headers(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int end = 0;   // how much of \r\n\r\n was just read
        while (end < 4) {
            int b = in.read();
            if (b < 0 || bytes.size() > MAX_HEADERS) throw new IOException("no request");
            bytes.write(b);
            end = b == (end % 2 == 0 ? '\r' : '\n') ? end + 1 : b == '\r' ? 1 : 0;
        }
        return new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    static String field(String form, String name) throws IOException {
        for (String pair : form.split("&"))
            if (pair.startsWith(name + "=")) return URLDecoder.decode(pair.substring(name.length() + 1), "UTF-8");
        return "";
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private String form(String name, String url, String error) {
        if (browser) return page("<h1>Теледидардағы браузер</h1>"
                + (error == null ? "" : "<p class=e role=alert>" + escape(error) + "</p>")
                + "<form method=post><label>Сілтеме не іздейтін сөз<textarea name=url rows=3 required autofocus>"
                + escape(url) + "</textarea></label><button>Теледидарда ашу</button></form>");
        return page("<h1>Теледидарға дашборд</h1>"
                + (error == null ? "" : "<p class=e role=alert>" + escape(error) + "</p>")
                + "<form method=post><label>Сілтеме<textarea name=url rows=4 required autocapitalize=off autocorrect=off "
                + "spellcheck=false placeholder=\"https://…\">" + escape(url) + "</textarea></label>"
                + "<label>Атауы<input name=name maxlength=60 value=\"" + escape(name) + "\" placeholder=\"Мысалы: Сату\"></label>"
                + "<button>Теледидарға жіберу</button></form>"
                + "<p>Бет аккаунтсыз ашылатын болуы керек. Claude дашборды болса, алдымен «Share» арқылы сілтемесі бар "
                + "кез келген адамға ашыңыз.</p>");
    }

    private static String page(String body) {
        return "<!doctype html><html lang=kk><meta charset=utf-8><meta name=viewport content=\"width=device-width\">"
                + "<title>Теледидарға дашборд</title><style>body{font:18px/1.45 system-ui,sans-serif;margin:0 auto;"
                + "padding:24px;max-width:520px;background:#111;color:#eee}h1{font-size:26px}label{display:block;margin:18px 0}"
                + "textarea,input{box-sizing:border-box;width:100%;margin-top:6px;padding:14px;font:inherit;color:#fff;"
                + "background:#222;border:1px solid #666;border-radius:12px}button{width:100%;padding:16px;font:inherit;"
                + "font-weight:600;border:0;border-radius:12px;background:#fff;color:#111}.e{color:#ffb4a8}</style>" + body;
    }

    private static void send(OutputStream out, String status, String html) throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"
                + "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'\r\n"
                + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }
}
