package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Collections;

/** The QR code for adding or changing a dashboard from a phone. Its form answers only while this is on screen. */
public final class AddDashboardActivity extends Activity {
    /** In: the dashboard to change. Out: what the phone sent. */
    static final String EXTRA_NAME = "name";
    static final String EXTRA_URL = "url";
    /** In: the phone's form is for the browser, so it takes a search as well as a link. */
    static final String EXTRA_BROWSER = "browser";
    private static final long OPEN_MS = 10 * 60_000L;

    private PairingServer server;
    private final Runnable timeUp = this::finish;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_add_dashboard);
    }

    @Override protected void onStart() {
        super.onStart();
        getWindow().getDecorView().postDelayed(timeUp, OPEN_MS);
        TextView address = findViewById(R.id.address);
        ImageView code = findViewById(R.id.code);
        String editedUrl = getIntent().getStringExtra(EXTRA_URL);
        Dashboards.Item edited = editedUrl == null ? null
                : new Dashboards.Item(getIntent().getStringExtra(EXTRA_NAME), editedUrl);
        boolean browser = getIntent().getBooleanExtra(EXTRA_BROWSER, false);
        ((TextView) findViewById(R.id.title)).setText(browser ? getString(R.string.browser_phone_title)
                : edited == null ? getString(R.string.dashboard_add) : edited.name);
        if (browser) ((TextView) findViewById(R.id.steps)).setText(R.string.browser_phone_steps);
        InetAddress own = ownAddress();
        if (own == null) {
            address.setText(R.string.dashboard_no_network);
            return;
        }
        // Binding a socket is network work, which Android refuses on the main thread for some addresses.
        new Thread(() -> {
            PairingServer opened = null;
            Bitmap picture = null;
            try {
                opened = new PairingServer(own, edited, browser, item -> runOnUiThread(() -> received(item)));
                picture = qr(opened.url());
            } catch (IOException | WriterException failed) {
                Log.w("TvHome.Dashboards", "cannot open the phone form", failed);
                if (opened != null) opened.close();
                opened = null;
            }
            PairingServer ready = opened;
            Bitmap shown = picture;
            runOnUiThread(() -> {
                if (ready != null && closed()) {
                    ready.close();
                    return;
                }
                server = ready;
                if (ready == null) {
                    address.setText(R.string.dashboard_no_network);
                    return;
                }
                code.setImageBitmap(shown);
                address.setText(ready.url());
            });
        }, "DashboardQr").start();
    }

    private boolean stopped;

    private boolean closed() {
        return stopped || isFinishing() || isDestroyed();
    }

    @Override protected void onStop() {
        stopped = true;
        getWindow().getDecorView().removeCallbacks(timeUp);
        if (server != null) server.close();
        server = null;
        super.onStop();
        finish();   // the code on screen is dead now; a later visit makes a new one
    }

    private void received(Dashboards.Item item) {
        if (closed()) return;
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_NAME, item.name).putExtra(EXTRA_URL, item.url));
        finish();
    }

    /** The TV's IPv4 address on the network it uses now: a phone on the same Wi-Fi can reach it. */
    private InetAddress ownAddress() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        LinkProperties link = manager == null ? null : manager.getLinkProperties(manager.getActiveNetwork());
        if (link == null) return null;
        for (LinkAddress candidate : link.getLinkAddresses())
            if (candidate.getAddress() instanceof Inet4Address && candidate.getAddress().isSiteLocalAddress())
                return candidate.getAddress();
        return null;
    }

    private static Bitmap qr(String text) throws WriterException {
        BitMatrix cells = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0,
                Collections.singletonMap(EncodeHintType.MARGIN, 4));
        int scale = Math.max(1, 600 / cells.getWidth());
        int size = cells.getWidth() * scale;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++)
                pixels[y * size + x] = cells.get(x / scale, y / scale) ? Color.BLACK : Color.WHITE;
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }
}
