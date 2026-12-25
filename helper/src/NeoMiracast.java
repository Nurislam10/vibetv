/* SPDX-License-Identifier: GPL-3.0-or-later */
import android.content.*;
import android.net.*;
import android.net.wifi.p2p.*;
import android.os.*;
import dalvik.system.PathClassLoader;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Shell-owned adapter for this TV's installed MediaTek libraries. No vendor code is bundled.
 * Built into the launcher APK too; it runs only under app_process as the shell user, never in the app,
 * so lint's checks for app code (private APIs, Wi-Fi context) do not apply here.
 */
@android.annotation.SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi",
        "WifiManagerLeak", "WifiManagerPotentialLeak", "WrongConstant", "MissingPermission", "DiscouragedApi"})
public final class NeoMiracast {
    private static final String SOCKET = "neo.miracast.v1";
    /** HelperStarter replaces an idle helper that answers anything else. Raise both when the commands change. */
    private static final String VERSION = "V5";
    /** What senders see; the launcher's AirPlayController.receiverName says the same on the TV's screen. */
    private static final String TV_NAME = "314 TV";
    private Context context;
    private Handler main;
    private Object wfd, p2pVendor, audioPatch;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel channel;
    private int appUid;
    private final MiracastSession session = new MiracastSession(new TvCalls());
    private int port = 7236;
    private int listenGeneration;
    private Object call(Object object, String method, Class<?>[] types, Object... args) throws Exception {
        return object.getClass().getMethod(method, types).invoke(object, args);
    }
    private Object call(Object object, String method) throws Exception { return call(object, method, new Class<?>[0]); }
    private void log(String text) { android.util.Log.i("NeoMiracast", text); }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            try (LocalSocket socket = new LocalSocket()) {
                socket.connect(new LocalSocketAddress(SOCKET));
                socket.setSoTimeout(8000);
                socket.getOutputStream().write((args[0] + "\n").getBytes("UTF-8"));
                System.out.println(new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine());
            }
            return;
        }
        Looper.prepareMainLooper();
        NeoMiracast helper = new NeoMiracast();
        helper.init();
        Looper.loop();
    }
    private void init() throws Exception {
        main = new Handler(Looper.getMainLooper());
        Class<?> thread = Class.forName("android.app.ActivityThread");
        Object activityThread = thread.getMethod("systemMain").invoke(null);
        Context system = (Context) thread.getMethod("getSystemContext").invoke(activityThread);
        context = system.createPackageContext("com.android.shell", 0);
        appUid = context.getPackageManager().getApplicationInfo("com.gathin.tvhome", 0).uid;
        // Parent: the boot class loader, not ours. Run from the launcher APK, our loader holds the launcher's
        // shrunk androidx classes, and parent-first lookup would hand those to MediaTek's code instead of its own.
        PathClassLoader loader = new PathClassLoader(
                "/system/system_ext/app/WFDSinkTest/WFDSinkTest.apk", ClassLoader.getSystemClassLoader().getParent());
        wfd = Class.forName("com.mediatek.wfdsink.MtkWfdManager", true, loader)
                .getMethod("getInstance", Context.class).invoke(null, context);
        Class<?> callback = Class.forName("com.mediatek.wfdsink.MtkWfdManager$MtkWfdCallback", true, loader);
        Object listener = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, method, values) -> {
            if (method.getDeclaringClass() == Object.class) {
                if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                if (method.getName().equals("equals")) return proxy == values[0];
                return "NeoMiracastCallback";
            }
            String event = java.util.Arrays.toString(values);
            log("WFD " + event);
            main.post(() -> session.event(event));
            return null;
        });
        call(wfd, "setUpdateCallback", new Class<?>[]{callback}, listener);
        p2p = (WifiP2pManager) context.getSystemService("wifip2p");
        channel = p2p.initialize(context, Looper.getMainLooper(), () -> session.fail("ERROR:P2P"));
        Class<?> vendor = Class.forName("com.mediatek.wfdsink.MtkP2pManager", true, loader);
        p2pVendor = vendor.getMethod("getInstance", Context.class).invoke(null, context);
        // app_process is not an ActivityManager app process and cannot register a receiver.
        // Query P2P through the shell-authorized manager instead.
        main.post(new Runnable() {
            @Override public void run() {
                if (session.enabled()) {
                    p2p.requestConnectionInfo(channel, info -> session.group(info.groupFormed));
                    findPeer(0);
                }
                main.postDelayed(this, session.tickMs());
            }
        });
        LocalServerSocket server = new LocalServerSocket(SOCKET);
        new Thread(() -> {
            while (true) try (LocalSocket socket = server.accept()) {
                int uid = socket.getPeerCredentials().getUid();
                if (uid != appUid && uid != 2000) continue;
                socket.setSoTimeout(3000);
                String command = new BufferedReader(new InputStreamReader(socket.getInputStream(), "UTF-8")).readLine();
                if ("VERSION".equals(command) || command != null && command.startsWith("WIFI_")) {
                    String reply = "VERSION".equals(command) ? VERSION : wifi(command.split(" "));
                    socket.getOutputStream().write((reply + "\n").getBytes("UTF-8"));
                    continue;
                }
                CountDownLatch done = new CountDownLatch(1);
                main.post(() -> {
                    try {
                        if ("START".equals(command)) start();
                        else if ("STOP".equals(command)) stop();
                    } catch (Exception error) { session.fail("ERROR:" + error.getClass().getSimpleName()); log(error.toString()); }
                    finally { done.countDown(); }
                });
                if (!done.await(5, TimeUnit.SECONDS)) throw new IOException("Main command timed out");
                socket.getOutputStream().write((session.state() + "\n").getBytes("UTF-8"));
            } catch (Exception error) { log(error.toString()); }
        }, "NeoMiracastControl").start();
        allowAutojoin(true); // an earlier helper may have died during a session
        log("Helper ready; allowed launcher uid=" + appUid);
    }
    /** The network the last WIFI_CONNECT added, or null when it was saved before. */
    private String addedSsid;
    /**
     * Wi-Fi for the launcher's own network list; an ordinary app may not switch networks, the shell user may.
     * WIFI_SAVED: "WIFI_OK" and the saved SSIDs. WIFI_CONNECT ssid [passphrase]: starts connecting; without a
     * passphrase it uses the saved network, or an open one. WIFI_UNDO [ssid]: forgets a network that WIFI_CONNECT
     * added and goes back to ssid. SSIDs and passphrases are hex. Never log the arguments: one is a password.
     */
    @SuppressWarnings("deprecation")
    private String wifi(String[] args) {
        try {
            Object wifi = context.getSystemService("wifi");
            java.util.Map<String, Integer> saved = new java.util.LinkedHashMap<>();
            for (Object item : (java.util.List<?>) call(wifi, "getConfiguredNetworks")) {
                android.net.wifi.WifiConfiguration network = (android.net.wifi.WifiConfiguration) item;
                if (network.SSID != null && network.SSID.startsWith("\"") && network.SSID.length() > 2)
                    saved.put(network.SSID.substring(1, network.SSID.length() - 1), network.networkId);
            }
            Class<?> listener = Class.forName("android.net.wifi.WifiManager$ActionListener");
            if (args[0].equals("WIFI_SAVED")) {
                StringBuilder reply = new StringBuilder("WIFI_OK");
                for (String ssid : saved.keySet()) reply.append(' ').append(hex(ssid));
                return reply.toString();
            }
            if (args[0].equals("WIFI_CONNECT")) {
                String ssid = unhex(args[1]);
                routerNetwork = -1; // chosen by hand during a session: do not go back to the old one after it
                Integer id = saved.get(ssid);
                addedSsid = id == null ? ssid : null;
                if (id != null && args.length < 3) {
                    call(wifi, "connect", new Class<?>[]{int.class, listener}, id, null);
                    return "WIFI_OK";
                }
                android.net.wifi.WifiConfiguration network = new android.net.wifi.WifiConfiguration();
                network.SSID = "\"" + ssid + "\"";
                if (args.length < 3) {
                    network.allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.NONE);
                } else {
                    network.allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.WPA_PSK);
                    network.preSharedKey = "\"" + unhex(args[2]) + "\"";
                }
                call(wifi, "connect", new Class<?>[]{android.net.wifi.WifiConfiguration.class, listener}, network, null);
                return "WIFI_OK";
            }
            if (args[0].equals("WIFI_UNDO")) {
                Integer added = addedSsid == null ? null : saved.get(addedSsid);
                addedSsid = null;
                if (added != null) call(wifi, "forget", new Class<?>[]{int.class, listener}, added, null);
                Integer back = args.length > 1 ? saved.get(unhex(args[1])) : null;
                if (back != null) call(wifi, "connect", new Class<?>[]{int.class, listener}, back, null);
                return "WIFI_OK";
            }
            return "WIFI_ERROR";
        } catch (Exception error) {
            Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
            log("Wi-Fi " + args[0] + ": " + cause.getClass().getName());
            return "WIFI_ERROR";
        }
    }
    /** The network to go back to after a session, or -1. */
    private volatile int routerNetwork = -1;
    private int routerGeneration;
    private void allowAutojoin(boolean allow) {
        try { call(context.getSystemService("wifi"), "allowAutojoinGlobal", new Class<?>[]{boolean.class}, allow); }
        catch (Exception error) { log("Autojoin " + allow + ": " + error); }
    }
    private android.net.wifi.WifiInfo router() throws Exception {
        return (android.net.wifi.WifiInfo) call(context.getSystemService("wifi"), "getConnectionInfo");
    }
    private void leaveRouter() {
        routerGeneration++;
        try {
            routerNetwork = router().getNetworkId();
            allowAutojoin(false);
            log("Router left for the session: " + call(context.getSystemService("wifi"), "disconnect"));
        } catch (Exception error) { log("Leave router: " + error); }
    }
    private void joinRouter() {
        allowAutojoin(true);
        joinRouter(++routerGeneration, 0);
    }
    /** Android may be slow to come back by itself, so ask again until the TV is on a network. */
    private void joinRouter(int generation, int attempt) {
        if (generation != routerGeneration) return;
        try {
            boolean joined = router().getSupplicantState() == android.net.wifi.SupplicantState.COMPLETED;
            // At first this may still be the link that is on its way out, so look once more before believing it.
            if (joined && attempt > 0) { log("Router joined"); return; }
            Object wifi = context.getSystemService("wifi");
            int network = routerNetwork;
            if (joined) log("Router still there");
            else if (network >= 0) call(wifi, "connect", new Class<?>[]{int.class,
                    Class.forName("android.net.wifi.WifiManager$ActionListener")}, network, null);
            else call(wifi, "reconnect");
        } catch (Exception error) { log("Join router: " + error); }
        if (attempt < 8) main.postDelayed(() -> joinRouter(generation, attempt + 1), 15_000);
    }
    private static String hex(String text) throws IOException {
        StringBuilder out = new StringBuilder();
        for (byte b : text.getBytes("UTF-8")) out.append(String.format("%02x", b));
        return out.toString();
    }
    private static String unhex(String hex) throws IOException {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return new String(out, "UTF-8");
    }
    private void start() throws Exception {
        if (session.enabled()) return;
        call(p2p, "setWfdSupport", new Class<?>[]{boolean.class}, true);
        call(context.getSystemService("wifi"), "setWfdSupport", new Class<?>[]{boolean.class}, true);
        session.start();
        setName(0);
    }
    /**
     * Android 11 keeps the Wi-Fi Direct name in the Wi-Fi service's own store and does not read the global setting
     * wifi_p2p_device_name any more. Only this call changes it. It fails until Wi-Fi Direct is up, so try again.
     */
    private void setName(int attempt) {
        try {
            call(p2p, "setDeviceName", new Class<?>[]{WifiP2pManager.Channel.class, String.class, WifiP2pManager.ActionListener.class},
                    channel, TV_NAME, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { log("Wi-Fi Direct name=" + TV_NAME); }
                @Override public void onFailure(int reason) {
                    log("Wi-Fi Direct name failed=" + reason);
                    if (attempt < 4) main.postDelayed(() -> { if (session.enabled()) setName(attempt + 1); }, 2000);
                }
            });
        } catch (Exception error) { log("Wi-Fi Direct name: " + error); }
    }
    /**
     * The TV has one radio: listening for senders takes it off the router's channel. Listen 0.8 s in every 3 s,
     * and always end a listen explicitly, or the driver stays there and the TV's Wi-Fi answers seconds late.
     */
    private void listen() {
        int generation = ++listenGeneration;
        if (session.enabled()) pulse(generation);
    }
    /** Runs for as long as reception is on, so a failed session can never leave the TV invisible to senders. */
    private void pulse(int generation) {
        if (!session.enabled() || generation != listenGeneration) return;
        main.postDelayed(() -> pulse(generation), 3000);
        if (!session.canListen()) return;
        try { call(p2pVendor, "setP2pListen"); }
        catch (Exception error) { log(error.toString()); }
        main.postDelayed(() -> {
            if (generation != listenGeneration) return;
            // A sender is joining or has joined: leave discovery alone.
            p2p.requestConnectionInfo(channel, info -> {
                if (generation == listenGeneration && !info.groupFormed) endListen();
            });
        }, 800);
    }
    private void endListen() {
        p2p.stopPeerDiscovery(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() {}
            @Override public void onFailure(int reason) { log("Listen end failed=" + reason); }
        });
    }
    private void findPeer(int attempt) {
        if (!session.wantsPeer()) return;
        p2p.requestConnectionInfo(channel, info -> {
            if (!session.wantsPeer() || !info.groupFormed) return;
            if (!info.isGroupOwner && info.groupOwnerAddress != null) {
                session.connect(info.groupOwnerAddress.getHostAddress());
            } else {
                // GO: the source is a P2P client, not the LAN router. Read only P2P neighbours.
                new Thread(() -> {
                    String address = null;
                    try {
                        java.lang.Process process = new ProcessBuilder("ip", "neigh", "show").start();
                        BufferedReader input = new BufferedReader(new InputStreamReader(process.getInputStream()));
                        String line;
                        while ((line = input.readLine()) != null) {
                            String[] fields = line.split("\\s+");
                            if (line.contains(" dev p2p") && line.contains("lladdr") && fields[0].matches("[0-9.]+")) {
                                address = fields[0]; break;
                            }
                        }
                        process.destroy();
                    } catch (Exception error) { log(error.toString()); }
                    final String peer = address;
                    main.post(() -> {
                        if (!session.wantsPeer()) return;
                        if (peer != null) session.connect(peer);
                        else if (attempt < 30) main.postDelayed(() -> findPeer(attempt + 1), 1000);
                        else session.fail("ERROR:PEER_IP");
                    });
                }, "NeoMiracastPeer").start();
            }
        });
    }
    private void stop() throws Exception {
        listenGeneration++;
        endListen();
        main.postDelayed(() -> { if (!session.enabled()) endListen(); }, 1500);
        session.stop();
        p2p.removeGroup(channel, null);
        call(p2p, "setWfdSupport", new Class<?>[]{boolean.class}, false);
        call(context.getSystemService("wifi"), "setWfdSupport", new Class<?>[]{boolean.class}, false);
    }
    /** The calls a session makes on this TV. */
    private final class TvCalls implements MiracastSession.Tv {
        @Override public void rtspStart(String address, java.util.function.Consumer<Boolean> done) {
            createAudioRoute();
            log("RTSP requested on port " + port);
            new Thread(() -> {
                boolean playing = false;
                try {
                    playing = Integer.valueOf(0).equals(call(wfd, "wfdClientRtspStart",
                            new Class<?>[]{String.class, int.class, int.class}, address, port, 0));
                } catch (Exception error) { log(error.toString()); }
                final boolean result = playing;
                main.post(() -> done.accept(result));
            }, "NeoMiracastRtsp").start();
        }
        @Override public void rtspStop() {
            try { call(wfd, "wfdClientRtspStop"); } catch (Exception error) { log(error.toString()); }
            try { releaseAudioRoute(); } catch (Exception error) { log(error.toString()); }
        }
        @Override public void clientStart() throws Exception {
            Object started = call(wfd, "wfdClientStart");
            if (!Integer.valueOf(0).equals(started)) throw new IOException("WFD start failed: " + started);
        }
        @Override public void clientStop() {
            try { call(wfd, "wfdClientStop"); } catch (Exception error) { log(error.toString()); }
        }
        @Override public void dropGroup() { p2p.removeGroup(channel, null); }
        @Override public void listen() { NeoMiracast.this.listen(); }
        @Override public void leaveRouter() { NeoMiracast.this.leaveRouter(); }
        @Override public void joinRouter() { NeoMiracast.this.joinRouter(); }
        @Override public void later(Runnable action, long delayMs) { main.postDelayed(action, delayMs); }
        @Override public void log(String text) { NeoMiracast.this.log(text); }
    }
    private void createAudioRoute() {
        try {
            Class<?> manager = android.media.AudioManager.class;
            java.util.ArrayList<Object> ports = new java.util.ArrayList<>();
            manager.getMethod("listAudioDevicePorts", java.util.ArrayList.class).invoke(null, ports);
            Object audio = context.getSystemService("audio");
            int outputs = (Integer) manager.getMethod("getDevicesForStream", int.class).invoke(audio, 3);
            Object source = null, sink = null;
            for (Object device : ports) {
                int type = (Integer) call(device, "type");
                if (type == 0x80040000) source = device;
                else if (type > 0 && (type & outputs) != 0) sink = device;
            }
            if (source == null || sink == null) { log("Audio ports unavailable"); return; }
            Class<?> config = Class.forName("android.media.AudioPortConfig");
            Object sources = Array.newInstance(config, 1), sinks = Array.newInstance(config, 1);
            Class<?> gain = Class.forName("android.media.AudioGainConfig");
            Class<?>[] configTypes = {int.class, int.class, int.class, gain};
            // The idle activeConfig may contain no sample rate/format. Build concrete PCM configs.
            Array.set(sources, 0, call(source, "buildConfig", configTypes, 48000, 12, 1, null));
            Array.set(sinks, 0, call(sink, "buildConfig", configTypes, 48000, 12, 1, null));
            Object patches = Array.newInstance(Class.forName("android.media.AudioPatch"), 1);
            Object status = manager.getMethod("createAudioPatch", patches.getClass(), sources.getClass(), sinks.getClass())
                    .invoke(null, patches, sources, sinks);
            audioPatch = Array.get(patches, 0);
            log("Audio patch status=" + status);
        } catch (Exception error) { log("Audio route: " + error); }
    }
    private void releaseAudioRoute() throws Exception {
        if (audioPatch != null) {
            android.media.AudioManager.class.getMethod("releaseAudioPatch", audioPatch.getClass()).invoke(null, audioPatch);
            audioPatch = null;
        }
    }
}
