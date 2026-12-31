package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.webkit.JavaScriptReplyProxy;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * A browser for the remote. A press of an arrow takes the pointer to the next link that way, or scrolls when there is
 * none; a held arrow moves it freely. Holding OK, or Up at the top of a page, opens the bar with the address. A film
 * goes to full screen when it starts, and there OK pauses it, Left and Right wind it, Down gives the pointer back for
 * the site's own buttons. Where the page gives a film's own address, FilmPlayer shows it. assets/browser.js does the part inside the page.
 */
public final class BrowserActivity extends Activity {
    private static final String TAG = "TvHome.Browser";
    private static final String BOOKMARKS = "bookmarks.txt";
    private static final String PREFS = "browser";
    private static final String TEXT_ZOOM = "text_zoom";
    private static final String FILM_URL = "film_url", FILM_TITLE = "film_title", FILM_AT = "film_at", FILM_LENGTH = "film_length";
    private static final int PHONE_REQUEST = 1;
    private static final int COLUMNS = 4;
    private static final int[] TEXT_ZOOMS = {100, 125, 150, 175};
    /** Repeats of a held arrow before the pointer starts to move freely. */
    private static final int GLIDE_AFTER = 2;
    private static final long ANSWER_MS = 250;
    private static final long NOTE_MS = 2_500;
    private static final long FILM_BAR_MS = 4_000;
    private static final long SITE_BUTTONS_MS = 6_000;
    private static final long SEEK_MS = 450;
    private static final long SEEK_REPEAT_MS = 150;
    private static final int FILM_SECONDS = 600;   // shorter ones are clips: nothing to go on with later

    private final Handler handler = new Handler(Looper.getMainLooper());
    private float density;
    private FrameLayout root;
    private TextView message;
    private WebView web;
    private FrameLayout screen;
    private PointerView pointer;
    private ProgressBar progress;
    private FilmBar filmBar;
    private LinearLayout bar;
    /** A window of its own: the page keeps its focus meanwhile. Getting it back would scroll it to its first link. */
    private PopupWindow barWindow;
    private EditText barAddress;
    private LinearLayout barButtons;
    private TextView barLabel;
    private ScrollView start;
    private TextView note;
    private Dashboards bookmarks;
    private boolean resumed;
    private boolean failed;
    private String wanted;
    private long upgradedAt;

    // the page's script
    private JavaScriptReplyProxy page;
    private JavaScriptReplyProxy player;
    private String question;
    private int questionDirection;
    private int asked;

    // the pointer
    private int held;
    private boolean gliding;
    private long glideAt, glideFrom, wheelAt;
    private boolean okOpenedBar;

    // the film
    private View custom;
    private WebChromeClient.CustomViewCallback customCallback;
    private boolean siteButtons;
    private boolean playing;
    private double at, length;
    private long told;
    private double seekTo = -1;
    private long seekPressed;
    private long remembered;
    private double resumeAt = -1, resumeLength;
    private double wentTo;
    private long wentToAt;
    /** The film outside its page; the page's own player waits, paused. */
    private FilmPlayer direct;
    private boolean buttonsNext;

    private final Runnable hideNote = () -> note.setVisibility(View.GONE);
    private final Runnable hideFilmBar = () -> filmBar.setVisibility(View.GONE);
    private final Runnable noAnswer = () -> {
        question = null;
        step(questionDirection);
    };
    private final Runnable endSiteButtons = () -> {
        siteButtons = false;
        showPointer();
    };
    private final Runnable seek = () -> {
        tell("to " + seekTo);
        at = seekTo;
        told = SystemClock.elapsedRealtime();
        seekTo = -1;
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        density = getResources().getDisplayMetrics().density;
        hideSystemBars();
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);
        root.setDefaultFocusHighlightEnabled(false);
        message = text(22, Color.WHITE);
        message.setSingleLine(false);
        message.setGravity(Gravity.CENTER);
        root.addView(message, new FrameLayout.LayoutParams(-1, -1));
        screen = new FrameLayout(this);
        screen.setBackgroundColor(Color.BLACK);
        screen.setVisibility(View.GONE);
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        pointer = new PointerView(this);
        pointer.setVisibility(View.GONE);
        root.addView(pointer, new FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setVisibility(View.GONE);
        root.addView(progress, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));
        filmBar = new FilmBar(this);
        filmBar.setVisibility(View.GONE);
        root.addView(filmBar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        createBar();
        start = new ScrollView(this);
        start.setBackgroundColor(0xFF0B1020);
        start.setVerticalScrollBarEnabled(false);
        start.setFocusable(false);
        start.setVisibility(View.GONE);
        root.addView(start, new FrameLayout.LayoutParams(-1, -1));
        note = text(17, Color.WHITE);
        note.setBackground(plate(0xE6202633, 0xE6202633, 12));
        note.setSingleLine(false);
        note.setGravity(Gravity.CENTER);
        note.setMaxWidth(dp(720));
        note.setPadding(dp(18), dp(10), dp(18), dp(10));
        note.setVisibility(View.GONE);
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        low.bottomMargin = dp(28);
        root.addView(note, low);
        setContentView(root);
        LightRoom.keep(this);
        File kept = bookmarkFile();
        bookmarks = Dashboards.load(kept);
        if (!kept.exists()) firstBookmarks();
        String url = state == null ? null : state.getString("url");
        if (url == null) showStart();
        else open(url);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) out.putString("url", web.getUrl() != null ? web.getUrl() : wanted);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        hideSystemBars();
        if (web != null) web.onResume();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        stopGlide();
        if (web == null) return;
        remember(true);
        tell("pause");   // a shared screen or the TV's own menu is in front: the film waits
        web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        closeBar();
        dropWeb();
        handler.removeCallbacksAndMessages(null);
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int dp(float n) {
        return Math.round(n * density);
    }

    private void note(String text) {
        note.setText(text);
        note.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideNote);
        handler.postDelayed(hideNote, NOTE_MS);
    }

    // ---- the page ---------------------------------------------------------------------------------------

    private void openTyped(CharSequence typed) {
        String url = WebAddress.resolve(typed.toString());
        if (url != null) open(url);
    }

    private void open(String url) {
        hideKeyboard();
        closeBar();
        start.setVisibility(View.GONE);
        wanted = url;
        if (web == null && !createWeb()) {
            fail(getString(R.string.dashboard_no_webview));
            return;
        }
        failed = false;
        message.setText(R.string.dashboard_opening);
        web.setAlpha(1f);
        web.loadUrl(url);
        web.requestFocus();
        showPointer();
        if (!prefs().getBoolean("hinted", false)) {
            prefs().edit().putBoolean("hinted", true).apply();
            note(getString(R.string.browser_hint));
            handler.removeCallbacks(hideNote);
            handler.postDelayed(hideNote, 3 * NOTE_MS);
        }
    }

    private void fail(String text) {
        failed = true;
        message.setText(text);
        if (web != null) web.setAlpha(0f);
        progress.setVisibility(View.GONE);
        leaveFullScreen();
        showPointer();
    }

    private void reload() {
        if (web == null || web.getUrl() == null) {
            open(wanted);
            return;
        }
        failed = false;
        message.setText(R.string.dashboard_opening);
        web.setAlpha(1f);
        web.reload();
        showPointer();
    }

    @SuppressLint("SetJavaScriptEnabled") // It is a browser. Pages get no way into the app but the script's messages.
    private boolean createWeb() {
        try {
            web = new WebView(this);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "no WebView", unavailable);
            return false;
        }
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(true);   // no advert starts to shout by itself
        settings.setSupportMultipleWindows(true);             // and no window opens: onCreateWindow is not answered
        settings.setTextZoom(prefs().getInt(TEXT_ZOOM, 100));
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);   // film sites play inside another site's frame
        web.setBackgroundColor(Color.WHITE);
        web.setDefaultFocusHighlightEnabled(false);   // Android would lay a light veil over the whole page
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, agent, disposition, type, size) -> note(getString(R.string.browser_download)));
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
                && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try (InputStream in = getAssets().open("browser.js")) {
                ByteArrayOutputStream script = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) != -1; ) script.write(buffer, 0, n);
                WebViewCompat.addWebMessageListener(web, "vibetvPort", Collections.singleton("*"),
                        (view, sent, origin, main, frame) -> {
                            if (view == web && sent.getData() != null) heard(sent.getData(), main, frame, origin);
                        });
                WebViewCompat.addDocumentStartJavaScript(web, new String(script.toByteArray(), StandardCharsets.UTF_8),
                        Collections.singleton("*"));
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "no page script: the pointer only moves freely", e);
            }
        }
        root.addView(web, 1, new FrameLayout.LayoutParams(-1, -1));   // above the message
        if (resumed) web.onResume();
        return true;
    }

    private void dropWeb() {
        if (web == null) return;
        remember(true);
        leaveFullScreen();
        WebView old = web;
        web = null;
        forgetPage();
        root.removeView(old);
        old.destroy();
        progress.setVisibility(View.GONE);
    }

    private void forgetPage() {
        page = null;
        player = null;
        question = null;
        handler.removeCallbacks(noAnswer);
        handler.removeCallbacks(seek);
        seekTo = -1;
        at = length = 0;
        setPlaying(false);
        pointer.unmark();
    }

    private void back() {
        if (web != null && web.canGoBack()) {
            failed = false;
            web.setAlpha(1f);
            web.goBack();
            showPointer();
        } else showStart();
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(java.util.Locale.ROOT);
            if (scheme.equals("https") || scheme.equals("about")) return false;
            if (!request.isForMainFrame()) return !(scheme.equals("blob") || scheme.equals("data"));
            if (scheme.equals("http")) {
                // This app does not load unencrypted pages; nearly every site answers on https too.
                long now = SystemClock.elapsedRealtime();
                String secure = "https" + url.toString().substring(4);
                if (secure.equals(wanted) && now - upgradedAt < 5_000) {
                    fail(getString(R.string.browser_failed, "http"));   // it only sends us back to http
                } else {
                    upgradedAt = now;
                    wanted = secure;
                    view.loadUrl(secure);
                }
                return true;
            }
            if (scheme.equals("intent")) {   // "open in the app": the page's own web address instead
                try {
                    String instead = Intent.parseUri(url.toString(), 0).getStringExtra("browser_fallback_url");
                    if (instead != null && instead.startsWith("https://")) view.loadUrl(instead);
                } catch (java.net.URISyntaxException ignored) {
                    // Not a link this TV can follow.
                }
            }
            return true;
        }

        @Override public void doUpdateVisitedHistory(WebView view, String url, boolean again) {
            pointer.unmark();
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view != web || !request.isForMainFrame()) return;
            wanted = request.getUrl().toString();
            fail(getString(R.string.browser_failed, String.valueOf(error.getDescription())));
        }

        @Override public void onReceivedSslError(WebView view, SslErrorHandler ssl, SslError error) {
            ssl.cancel();
            // Reported for frames too, and a cancelled page may give no onReceivedError.
            if (view == web && error.getUrl() != null && error.getUrl().equals(view.getUrl()))
                fail(getString(R.string.browser_failed, "SSL"));
        }

        /** The page ran out of memory or crashed. Without this answer Android would close the launcher with it. */
        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == web) {
                String url = view.getUrl();
                if (url != null) wanted = url;
                double left = at, whole = length;
                dropWeb();
                if (left >= 30) {   // opened again, the film goes on from here
                    resumeAt = left;
                    resumeLength = whole;
                }
                fail(getString(R.string.browser_crashed));
            }
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView view, int percent) {
            progress.setProgress(percent);
            progress.setVisibility(percent < 100 && custom == null && !failed ? View.VISIBLE : View.GONE);
        }

        @Override public void onShowCustomView(View view, CustomViewCallback callback) {
            if (custom != null) {
                callback.onCustomViewHidden();
                return;
            }
            custom = view;
            pointer.unmark();
            customCallback = callback;
            siteButtons = false;
            closeBar();
            progress.setVisibility(View.GONE);
            view.setDefaultFocusHighlightEnabled(false);
            // The page already has the screen's size, and it only turns to full screen when its size changes.
            FrameLayout.LayoutParams whole = new FrameLayout.LayoutParams(-1, -1);
            whole.bottomMargin = 2;
            screen.addView(view, whole);
            handler.postDelayed(() -> {
                whole.bottomMargin = 0;
                view.setLayoutParams(whole);
            }, 120);
            screen.setVisibility(View.VISIBLE);
            showPointer();
            showFilmBar();
            if (buttonsNext) handler.postDelayed(BrowserActivity.this::useSiteButtons, 300);
            buttonsNext = false;
        }

        @Override public void onHideCustomView() {
            leaveFullScreen();
        }

        @Override public void onPermissionRequest(PermissionRequest request) {
            // Only the key for protected films. Never the camera or the microphone.
            for (String what : request.getResources())
                if (what.equals(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
                        && "https".equals(request.getOrigin().getScheme())) {
                    request.grant(new String[]{what});
                    return;
                }
            request.deny();
        }
    }

    private void leaveFullScreen() {
        if (custom == null) return;
        WebChromeClient.CustomViewCallback callback = customCallback;
        custom = null;
        customCallback = null;
        siteButtons = false;
        handler.removeCallbacks(endSiteButtons);
        screen.removeAllViews();
        screen.setVisibility(View.GONE);
        filmBar.setVisibility(View.GONE);
        if (direct != null) closeDirect();
        callback.onCustomViewHidden();
        pointer.unmark();
        showPointer();
    }

    // ---- the page's script -------------------------------------------------------------------------------

    /** Any page can send these, so they only move the pointer and show the film's place. */
    private void heard(String text, boolean main, JavaScriptReplyProxy frame, Uri origin) {
        JSONObject said;
        try {
            said = new JSONObject(text);
        } catch (JSONException notOurs) {
            return;
        }
        switch (said.optString("t")) {
            case "hello":
                if (main) {
                    if (direct != null) leaveFullScreen();
                    forgetPage();
                    page = frame;
                }
                break;
            case "ad":
                note(getString(R.string.browser_ad));
                break;
            case "type":
                handler.postDelayed(this::showKeyboard, 200);
                break;
            case "frame":
                if (page != null) page.postMessage("frame");
                break;
            case "v":
                if (direct == null) film(said, frame);
                break;
            case "direct":
                playDirect(said, frame, origin);
                break;
            case "at": case "none":
                answered(said);   // from the frame the pointer is in
                break;
            default:
        }
    }

    private void tell(String what) {
        if (direct != null) direct.tell(what);
        else if (player != null) player.postMessage(what);
    }

    private void playDirect(JSONObject said, JavaScriptReplyProxy frame, Uri origin) {
        if (direct != null || web == null || failed || !resumed) return;
        String url = said.optString("u");
        double from = finite(said.optDouble("c", 0));
        if (SystemClock.elapsedRealtime() - wentToAt < 10_000) from = Math.max(from, wentTo);   // the page has not got there yet
        player = frame;
        if (!url.startsWith("https://")) {
            frame.postMessage("stay " + from);
            handler.postDelayed(this::fullScreen, 200);
            return;
        }
        leaveFullScreen();
        closeBar();
        at = from;
        length = finite(said.optDouble("d", 0));
        told = SystemClock.elapsedRealtime();
        direct = new FilmPlayer(this, url, web.getSettings().getUserAgentString(), String.valueOf(origin), from,
                new FilmPlayer.Listener() {
                    @Override public void state(boolean plays, double now, double whole, boolean ended) {
                        if (direct == null) return;
                        at = now;
                        if (whole > 0) length = whole;
                        report(plays, ended);
                        if (ended) leaveFullScreen();
                    }

                    @Override public void failed() {
                        if (direct != null) backToPage();
                    }
                });
        custom = direct;
        customCallback = () -> { };
        buttonsNext = false;
        siteButtons = false;
        progress.setVisibility(View.GONE);
        screen.addView(direct, new FrameLayout.LayoutParams(-1, -1));
        screen.setVisibility(View.VISIBLE);
        showPointer();
        showFilmBar();
    }

    /** The page's own player goes on in full screen, from the same place. */
    private void backToPage() {
        leaveFullScreen();
        if (player == null) return;
        player.postMessage("stay " + at);
        handler.postDelayed(this::fullScreen, 200);
    }

    private void closeDirect() {
        FilmPlayer old = direct;
        double left = seekTo >= 0 ? seekTo : position();
        handler.removeCallbacks(seek);
        seekTo = -1;
        direct = null;
        old.release();
        setPlaying(false);
        at = left;
        remember(true);
        if (player != null) player.postMessage("to " + left);
    }

    private void film(JSONObject said, JavaScriptReplyProxy frame) {
        boolean plays = said.optBoolean("p");
        if (!plays && player != null && player != frame) return;   // another frame's film
        player = frame;
        at = finite(said.optDouble("c", 0));
        length = finite(said.optDouble("d", 0));
        report(plays, said.optBoolean("e"));
    }

    private void report(boolean plays, boolean ended) {
        told = SystemClock.elapsedRealtime();
        boolean changed = plays != playing;
        setPlaying(plays);
        if (resumeAt >= 0 && plays && length > 0) {
            if (Math.abs(length - resumeLength) < 3) {
                if (at < resumeAt - 20) {
                    tell("to " + resumeAt);
                    wentTo = resumeAt;
                    wentToAt = told;
                }
                resumeAt = -1;
            }
        } else remember(changed);
        if (ended && length >= FILM_SECONDS) forgetFilm();
        if (custom != null && (changed || filmBar.getVisibility() == View.VISIBLE)) {
            if (changed) showFilmBar();
            else drawFilmBar();
        }
    }

    private static double finite(double n) {
        return Double.isNaN(n) || Double.isInfinite(n) || n < 0 ? 0 : n;
    }

    private void setPlaying(boolean now) {
        playing = now;
        if (now) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Where a long film was left, for the start page. */
    private void remember(boolean now) {
        if (web == null || resumeAt >= 0 || length < FILM_SECONDS || at < 30) return;
        long time = SystemClock.elapsedRealtime();
        if (!now && time - remembered < 10_000) return;
        remembered = time;
        String url = web.getUrl();
        if (url == null || !url.startsWith("https://")) return;
        if (at > length - 120) {
            forgetFilm();
            return;
        }
        prefs().edit().putString(FILM_URL, url).putString(FILM_TITLE, Dashboards.name(web.getTitle(), url))
                .putFloat(FILM_AT, (float) at).putFloat(FILM_LENGTH, (float) length).apply();
    }

    private void forgetFilm() {
        prefs().edit().remove(FILM_URL).apply();
    }

    // ---- the pointer ------------------------------------------------------------------------------------

    private boolean pointing() {
        return web != null && !failed && start.getVisibility() != View.VISIBLE && !barWindow.isShowing()
                && (custom == null || siteButtons);
    }

    private void showPointer() {
        pointer.setVisibility(pointing() ? View.VISIBLE : View.GONE);
    }

    /** One press: ask the page what lies that way. */
    private void ask(int direction) {
        if (custom != null) siteButtonsAgain();
        if (page == null || pointer.getWidth() == 0) {
            step(direction);
            return;
        }
        String[] names = {"left", "right", "up", "down"};
        question = "jump " + names[direction] + " " + pointer.x / pointer.getWidth() + " " + pointer.y / pointer.getHeight()
                + " " + ++asked;
        questionDirection = direction;
        handler.removeCallbacks(noAnswer);
        handler.postDelayed(noAnswer, ANSWER_MS);
        page.postMessage(question);
    }

    private void answered(JSONObject said) {
        if (question == null || !question.equals(said.optString("n"))) return;   // too late, or the page made it up
        question = null;
        handler.removeCallbacks(noAnswer);
        if (!pointing() || gliding) return;
        int w = pointer.getWidth(), h = pointer.getHeight();
        switch (said.optString("t")) {
            case "at":
                pointer.mark(place(said, "x") * w, place(said, "y") * h, place(said, "l") * w, place(said, "u") * h,
                        place(said, "r") * w, place(said, "b") * h);
                hover();
                break;
            default:
                if (questionDirection < 2) step(questionDirection);
                else if (questionDirection == 2 && said.optBoolean("top") && custom == null) openBar();
                else wheel(questionDirection == 2 ? 3 : -3);
        }
    }

    private static float place(JSONObject said, String key) {
        return (float) Math.min(1, finite(said.optDouble(key, 0.5)));
    }

    /** A small step on its own, where the page has nothing to press or does not answer; at the edge the page moves instead. */
    private void step(int direction) {
        move(direction, dp(44));
        hover();
    }

    /** @return false at the edge of the screen */
    private boolean move(int direction, float by) {
        float x = pointer.x, y = pointer.y;
        if (direction < 2) pointer.moveTo(x + (direction == 0 ? -by : by), y);
        else pointer.moveTo(x, y + (direction == 2 ? -by : by));
        if (pointer.x != x || pointer.y != y) return true;
        long now = SystemClock.uptimeMillis();
        if (direction >= 2 && now - wheelAt > 60) {
            wheelAt = now;
            wheel(direction == 2 ? 1 : -1);
        }
        return false;
    }

    private final Choreographer.FrameCallback glide = new Choreographer.FrameCallback() {
        @Override public void doFrame(long time) {
            if (!gliding || !pointing()) {
                gliding = false;
                return;
            }
            float seconds = Math.min(0.05f, (time - glideAt) / 1e9f);
            glideAt = time;
            float held = (time - glideFrom) / 1e9f;
            move(BrowserActivity.this.held, density * Math.min(900, 220 + 520 * held) * Math.max(0, seconds));
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void startGlide(int direction) {
        question = null;
        handler.removeCallbacks(noAnswer);
        held = direction;
        if (gliding) return;
        gliding = true;
        glideAt = glideFrom = System.nanoTime();
        Choreographer.getInstance().postFrameCallback(glide);
    }

    private void stopGlide() {
        if (!gliding) return;
        gliding = false;
        Choreographer.getInstance().removeFrameCallback(glide);
        hover();
        if (custom != null) siteButtonsAgain();
    }

    private View under() {
        return custom != null ? custom : web;
    }

    /** A mouse over the page: menus and a player's buttons show themselves. */
    private void hover() {
        generic(MotionEvent.ACTION_HOVER_MOVE, 0);
    }

    private void wheel(float notches) {
        pointer.unmark();
        generic(MotionEvent.ACTION_SCROLL, notches);
    }

    private void generic(int action, float scroll) {
        View view = under();
        if (view == null) return;
        MotionEvent.PointerProperties mouse = new MotionEvent.PointerProperties();
        mouse.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords place = new MotionEvent.PointerCoords();
        place.x = pointer.x;
        place.y = pointer.y;
        place.setAxisValue(MotionEvent.AXIS_VSCROLL, scroll);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, 1, new MotionEvent.PointerProperties[]{mouse},
                new MotionEvent.PointerCoords[]{place}, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        view.dispatchGenericMotionEvent(event);
        event.recycle();
    }

    private void press(float x, float y) {
        View view = under();
        if (view == null) return;
        long now = SystemClock.uptimeMillis();
        touch(view, now, now, MotionEvent.ACTION_DOWN, x, y);
        handler.postDelayed(() -> {
            if (view == under()) touch(view, now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y);
        }, 50);
    }

    private static void touch(View view, long down, long now, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        view.dispatchTouchEvent(event);
        event.recycle();
    }

    private void showKeyboard() {
        if (web == null || !pointing()) return;
        if (!web.isFocused()) web.requestFocus();
        getSystemService(InputMethodManager.class).showSoftInput(web, 0);
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
    }

    // ---- the remote -------------------------------------------------------------------------------------

    private static int direction(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return 0;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 1;
            case KeyEvent.KEYCODE_DPAD_UP: return 2;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 3;
            default: return -1;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean ok = key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                || key == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (ok && okOpenedBar) {   // the same press still: it must not reach the bar's first button
            boolean another = down && event.getRepeatCount() == 0;
            if (!down || another) okOpenedBar = false;
            if (!another) return true;
        }
        if (start.getVisibility() == View.VISIBLE) {
            if (key != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            if (!down && !event.isCanceled()) finish();
            return true;
        }
        if (filmKey(event, down)) return true;
        if (failed) {
            if (!ok && key != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
            if (!down && !event.isCanceled()) {
                if (ok) reload();
                else back();
            }
            return true;
        }
        if (custom != null && !siteButtons) return fullScreenKey(event, down, ok);
        int direction = direction(key);
        if (direction >= 0) {
            if (!down) {
                stopGlide();
            } else if (event.getRepeatCount() == 0) {
                stopGlide();
                ask(direction);
            } else if (event.getRepeatCount() >= GLIDE_AFTER) startGlide(direction);
            return true;
        }
        if (ok) {
            if (down && (event.isLongPress() || event.getRepeatCount() == 10) && custom == null) {
                okOpenedBar = true;
                openBar();
            } else if (!down && !event.isCanceled()) {
                if (custom != null) siteButtonsAgain();
                press(pointer.x, pointer.y);
            }
            return true;
        }
        if (key == KeyEvent.KEYCODE_MENU) {
            if (!down && custom == null) openBar();
            return true;
        }
        if (key == KeyEvent.KEYCODE_BACK) {
            if (!down && !event.isCanceled()) {
                if (custom != null) {
                    handler.removeCallbacks(endSiteButtons);
                    endSiteButtons.run();
                } else back();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /** The keys with a film's signs on them, wherever the film is on the page. */
    private boolean filmKey(KeyEvent event, boolean down) {
        if (player == null) return false;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                if (down && event.getRepeatCount() == 0) toggle();
                return true;
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down) wind(-1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down) wind(1, event.getRepeatCount());
                return true;
            default:
                return false;
        }
    }

    private boolean fullScreenKey(KeyEvent event, boolean down, boolean ok) {
        boolean first = down && event.getRepeatCount() == 0;
        if (ok) {
            if (first) toggle();
            return true;
        }
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) wind(-1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) wind(1, event.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (first) showFilmBar();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MENU:
                if (first && direct != null) {
                    buttonsNext = true;
                    backToPage();
                } else if (first) useSiteButtons();
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!down && !event.isCanceled()) leaveFullScreen();
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    private void useSiteButtons() {
        if (custom == null || direct != null) return;
        siteButtons = true;
        filmBar.setVisibility(View.GONE);
        showPointer();
        siteButtonsAgain();
        hover();
    }

    /** The site's buttons stay in use for a while; then the arrows wind the film again. */
    private void siteButtonsAgain() {
        handler.removeCallbacks(endSiteButtons);
        handler.postDelayed(endSiteButtons, SITE_BUTTONS_MS);
    }

    private void toggle() {
        if (player == null) press(root.getWidth() / 2f, root.getHeight() / 2f);   // a player the script does not see
        else tell("toggle");
    }

    private void wind(int direction, int repeats) {
        if (length <= 0) return;   // live, or not known
        long now = SystemClock.elapsedRealtime();
        if (repeats > 0 && now - seekPressed < SEEK_REPEAT_MS) return;
        seekPressed = now;
        seekTo = Seek.target(seekTo >= 0 ? seekTo : position(), direction, repeats, length);
        handler.removeCallbacks(seek);
        handler.postDelayed(seek, SEEK_MS);   // once, where the key was let go
        showFilmBar();
    }

    private double position() {
        return playing ? Math.min(length > 0 ? length : Double.MAX_VALUE, at + (SystemClock.elapsedRealtime() - told) / 1000.0) : at;
    }

    private void showFilmBar() {
        drawFilmBar();
        if (siteButtons || player == null) return;
        filmBar.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideFilmBar);
        handler.postDelayed(hideFilmBar, FILM_BAR_MS);
    }

    private void drawFilmBar() {
        filmBar.show(playing, seekTo >= 0 ? seekTo : position(), length);
    }

    // ---- the bar ----------------------------------------------------------------------------------------

    private void createBar() {
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(18), dp(16), dp(18), dp(14));
        bar.setBackground(plate(0xF21A2136, 0xF210151F, 20));
        barAddress = field();
        bar.addView(barAddress, new LinearLayout.LayoutParams(-1, dp(46)));
        barButtons = new LinearLayout(this);
        barButtons.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, dp(42));
        under.topMargin = dp(14);
        bar.addView(barButtons, under);
        barLabel = text(15, 0xE6FFFFFF);
        barLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(-1, -2);
        label.topMargin = dp(8);
        bar.addView(barLabel, label);
        barWindow = new PopupWindow(bar, dp(640), FrameLayout.LayoutParams.WRAP_CONTENT, true);
        barWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        barWindow.setOnDismissListener(this::showPointer);
    }

    private void openBar() {
        if (web == null || barWindow.isShowing() || isFinishing()) return;
        stopGlide();
        String url = web.getUrl() == null ? wanted : web.getUrl();
        barAddress.setText(url);
        barButtons.removeAllViews();
        barButton(R.drawable.ic_home, getString(R.string.browser_home), this::showStart);
        if (web.canGoForward()) barButton(R.drawable.ic_forward, getString(R.string.browser_forward), () -> {
            closeBar();
            web.goForward();
        });
        barButton(R.drawable.ic_refresh, getString(R.string.browser_reload), () -> {
            closeBar();
            reload();
        });
        View film = barButton(R.drawable.ic_fullscreen, getString(R.string.browser_film), () -> {
            closeBar();
            handler.postDelayed(this::fullScreen, 200);   // once the page's window has the keys again
        });
        int kept = bookmark(url);
        barButton(kept >= 0 ? R.drawable.ic_delete : R.drawable.ic_star,
                getString(kept >= 0 ? R.string.browser_unkeep : R.string.browser_keep), () -> {
            if (kept >= 0) bookmarks.remove(kept);
            else if (Dashboards.link(url) == null || !bookmarks.add(new Dashboards.Item(Dashboards.name(web.getTitle(), url), url))) {
                note(getString(R.string.dashboard_full));
                return;
            }
            saveBookmarks();
            note(getString(kept >= 0 ? R.string.browser_unkept : R.string.browser_kept));
            closeBar();
        });
        TextView[] zoom = new TextView[1];
        zoom[0] = barButton(R.drawable.ic_text_size, getString(R.string.browser_text, web.getSettings().getTextZoom()), () -> {
            int now = web.getSettings().getTextZoom(), next = TEXT_ZOOMS[0];
            for (int i = TEXT_ZOOMS.length - 1; i >= 0; i--) if (TEXT_ZOOMS[i] > now) next = TEXT_ZOOMS[i];
            web.getSettings().setTextZoom(next);
            prefs().edit().putInt(TEXT_ZOOM, next).apply();
            zoom[0].setContentDescription(getString(R.string.browser_text, next));
            barLabel.setText(zoom[0].getContentDescription());
        });
        barButton(R.drawable.ic_phone, getString(R.string.browser_phone), this::openPhone);
        barButton(R.drawable.ic_close, getString(R.string.browser_exit), () -> {
            closeBar();
            finish();
        });
        barWindow.showAtLocation(root, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, dp(20) + LightRoom.side());
        showPointer();
        View focus = player != null ? film : barButtons.getChildAt(0);
        bar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {   // before it has a size it cannot take the focus
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                bar.removeOnLayoutChangeListener(this);
                bar.post(focus::requestFocus);
            }
        });
        bar.requestLayout();
    }

    private TextView barButton(int icon, String name, Runnable action) {
        TextView button = new TextView(this, null, 0, R.style.TopButtonIcon);
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        button.setContentDescription(name);
        button.setFocusableInTouchMode(true);   // a new window may start in touch mode, even with a remote
        button.setOnClickListener(v -> action.run());
        button.setOnFocusChangeListener((v, focused) -> {
            if (focused) barLabel.setText(v.getContentDescription());
            else barLabel.setText(" ");
        });
        button.setOnKeyListener((v, key, event) -> {
            if (key != KeyEvent.KEYCODE_DPAD_DOWN || event.getAction() != KeyEvent.ACTION_DOWN) return false;
            closeBar();
            return true;
        });
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(dp(42), dp(42));
        place.setMargins(dp(7), 0, dp(7), 0);
        barButtons.addView(button, place);
        return button;
    }

    private void closeBar() {
        if (!barWindow.isShowing()) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(bar.getWindowToken(), 0);
        barWindow.dismiss();
    }

    /** A page may take the whole screen only after a key it has seen itself: browser.js waits for this one. */
    private void fullScreen() {
        if (web == null) return;
        if (!web.isFocused()) web.requestFocus();
        long now = SystemClock.uptimeMillis();
        web.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_F9, 0));
        web.dispatchKeyEvent(new KeyEvent(now, now + 20, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_F9, 0));
    }

    // ---- the start page ---------------------------------------------------------------------------------

    private void showStart() {
        closeBar();
        dropWeb();   // and with it the memory: this TV has little
        failed = false;
        resumeAt = -1;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(56), dp(38), dp(56), dp(36));
        column.setClipChildren(false);
        column.setClipToPadding(false);
        TextView title = text(32, Color.WHITE);
        title.setText(R.string.tool_browser);
        column.addView(title);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        EditText address = field();
        address.setHint(R.string.browser_search);
        row.addView(address, new LinearLayout.LayoutParams(0, dp(50), 1));
        TextView phone = pill(R.drawable.ic_phone, getString(R.string.browser_phone), this::openPhone);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2, dp(50));
        right.setMarginStart(dp(14));
        row.addView(phone, right);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-1, -2);
        below.topMargin = dp(18);
        column.addView(row, below);
        View focus = address;
        SharedPreferences saved = prefs();
        String filmUrl = saved.getString(FILM_URL, null);
        if (filmUrl != null) {
            float left = saved.getFloat(FILM_AT, 0), whole = saved.getFloat(FILM_LENGTH, 0);
            TextView film = pill(R.drawable.ic_play, getString(R.string.browser_continue,
                    saved.getString(FILM_TITLE, "") + " · " + Seek.time(left)), () -> {
                resumeAt = left;
                resumeLength = whole;
                open(filmUrl);
            });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, dp(50));
            place.topMargin = dp(16);
            column.addView(film, place);
            focus = film;
        }
        GridLayout cards = new GridLayout(this);
        cards.setColumnCount(COLUMNS);
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        for (int i = 0; i < bookmarks.items().size(); i++) card(cards, i);
        LinearLayout.LayoutParams grid = new LinearLayout.LayoutParams(-1, -2);
        grid.topMargin = dp(16);
        column.addView(cards, grid);
        TextView hint = text(14, 0x99FFFFFF);
        hint.setText(R.string.browser_start_hint);
        hint.setPadding(dp(8), dp(10), 0, 0);
        hint.setVisibility(bookmarks.items().isEmpty() ? View.GONE : View.VISIBLE);
        column.addView(hint);
        start.removeAllViews();
        start.addView(column, new FrameLayout.LayoutParams(-1, -2));
        start.scrollTo(0, 0);
        start.setVisibility(View.VISIBLE);
        showPointer();
        focus.requestFocus();
    }

    private void card(GridLayout cards, int index) {
        Dashboards.Item item = bookmarks.items().get(index);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        ColorStateList ink = new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF111111, Color.WHITE});
        TextView name = text(18, Color.WHITE);
        name.setText(item.name);
        name.setTextColor(ink);
        name.setSingleLine(false);
        name.setMaxLines(2);
        name.setDuplicateParentStateEnabled(true);
        card.addView(name, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView host = text(13, Color.WHITE);
        host.setText(Uri.parse(item.url).getHost());
        host.setTextColor(ink);
        host.setAlpha(0.65f);
        host.setDuplicateParentStateEnabled(true);
        card.addView(host);
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, plate(Color.WHITE, Color.WHITE, 16));
        background.addState(new int[0], plate(0xFF1D2A4D, 0xFF1D2A4D, 16));
        card.setBackground(background);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setContentDescription(item.name);
        card.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.06f : 1f)
                .scaleY(focused ? 1.06f : 1f).setDuration(140).start());
        boolean[] asked = new boolean[1];
        card.setOnClickListener(v -> {
            if (!asked[0]) {
                open(item.url);
                return;
            }
            bookmarks.remove(index);
            saveBookmarks();
            showStart();
        });
        card.setOnLongClickListener(v -> {
            asked[0] = !asked[0];
            name.setText(asked[0] ? getString(R.string.dashboard_delete_confirm) : item.name);
            return true;
        });
        GridLayout.LayoutParams place = new GridLayout.LayoutParams();
        place.width = (getResources().getDisplayMetrics().widthPixels - 2 * LightRoom.side() - dp(112) - COLUMNS * dp(16)) / COLUMNS;
        place.height = dp(100);
        place.setMargins(dp(8), dp(8), dp(8), dp(8));
        cards.addView(card, place);
    }

    private File bookmarkFile() {
        return new File(getFilesDir(), BOOKMARKS);
    }

    private void firstBookmarks() {
        bookmarks.add(new Dashboards.Item("Google", "https://www.google.com/"));
        bookmarks.add(new Dashboards.Item("YouTube", "https://www.youtube.com/"));
        bookmarks.add(new Dashboards.Item("ivi", "https://www.ivi.ru/"));
        bookmarks.add(new Dashboards.Item("Уикипедия", "https://kk.wikipedia.org/"));
        saveBookmarks();
    }

    private int bookmark(String url) {
        for (int i = 0; i < bookmarks.items().size(); i++) if (bookmarks.items().get(i).url.equals(url)) return i;
        return -1;
    }

    private void saveBookmarks() {
        if (!bookmarks.save(bookmarkFile())) note(getString(R.string.dashboard_not_saved));
    }

    private void openPhone() {
        closeBar();
        startActivityForResult(new Intent(this, AddDashboardActivity.class)
                .putExtra(AddDashboardActivity.EXTRA_BROWSER, true), PHONE_REQUEST);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        String url = data == null ? null : data.getStringExtra(AddDashboardActivity.EXTRA_URL);
        if (request == PHONE_REQUEST && result == RESULT_OK && url != null && url.startsWith("https://")) open(url);
    }

    // ---- views ------------------------------------------------------------------------------------------

    private EditText field() {
        EditText field = new EditText(this);
        field.setBackgroundResource(R.drawable.text_field_bg);
        field.setTextColor(Color.WHITE);
        field.setHintTextColor(0x99FFFFFF);
        field.setTextSize(18);
        field.setPadding(dp(18), 0, dp(18), 0);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setSelectAllOnFocus(true);
        field.setOnEditorActionListener((v, action, key) -> {
            if (action != EditorInfo.IME_ACTION_GO && (key == null || key.getAction() != KeyEvent.ACTION_DOWN)) return false;
            openTyped(v.getText());
            return true;
        });
        return field;
    }

    private TextView pill(int icon, String label, Runnable action) {
        TextView pill = new TextView(this, null, 0, R.style.TopButton);
        pill.setText(label);
        pill.setFocusableInTouchMode(true);
        pill.setSingleLine(true);
        pill.setEllipsize(TextUtils.TruncateAt.END);
        pill.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        pill.setOnClickListener(v -> action.run());
        return pill;
    }

    private TextView text(int size, int color) {
        TextView text = new TextView(this);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    private GradientDrawable plate(int top, int bottom, float corner) {
        GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        plate.setCornerRadius(corner * density);
        return plate;
    }
}
