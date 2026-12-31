package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * Work mode's dashboards. It opens with the list; the one chosen takes the whole screen. There Left and Right go to
 * the next one, Up and Down scroll, OK, Back and Menu return to the list. The page itself gets no keys, so nobody can
 * wander off into a site with the remote.
 */
public final class DashboardActivity extends Activity {
    private static final String TAG = "TvHome.Dashboards";
    private static final int ADD_REQUEST = 1;
    private static final int PICKER_COLUMNS = 3;
    private static final long RELOAD_MS = 30 * 60_000L;
    private static final long RETRY_MS = 30_000L;
    private static final long CRASH_RETRY_MS = 10_000L;
    private static final long NOTE_MS = 3_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private float density;
    private FrameLayout root;
    private WebView web;
    private TextView message;
    private TextView note;
    private PopupWindow popup;
    private Dashboards list;
    /** A page a phone just sent: on screen, but not in the list until someone presses Save. */
    private Dashboards.Item preview;
    /** The link being changed from the phone, or null while a new page is added. */
    private String editedUrl;
    private boolean resumed;
    private boolean failed;
    private long loadedAt;
    /** The list, over the page. */
    private ScrollView picker;
    private GridLayout cards;
    private boolean picking;
    /** The page in the WebView now, so that choosing it again does not load it again. */
    private String loadedUrl;

    private final Runnable reload = () -> show(false);
    private final Runnable hideNote = () -> note.setVisibility(View.GONE);

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        density = getResources().getDisplayMetrics().density;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusable(true);   // takes the keys; the page below never does
        message = new TextView(this);
        message.setTextColor(Color.WHITE);
        message.setTextSize(24);
        message.setLineSpacing(0, 1.3f);
        message.setGravity(Gravity.CENTER);
        root.addView(message, new FrameLayout.LayoutParams(-1, -1));
        note = new TextView(this);
        note.setTextColor(Color.WHITE);
        note.setTextSize(18);
        note.setSingleLine(true);
        note.setBackgroundColor(0xCC000000);
        note.setPadding(dp(18), dp(10), dp(18), dp(10));
        note.setVisibility(View.GONE);
        root.addView(note, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(root);
        LightRoom.keep(this);
        root.requestFocus();
        list = Dashboards.load(file());
        if (state != null) editedUrl = state.getString("edited");
        createPicker();
        showPicker();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("edited", editedUrl);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (!picking) wakePage();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        handler.removeCallbacks(reload);
        dismissPopup();
        if (web != null) web.onPause();   // the TV's decoder and memory belong to the shared screen now
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        dropWeb();
    }

    private File file() {
        return new File(getFilesDir(), Dashboards.FILE_NAME);
    }

    private void save() {
        if (!list.save(file())) Toast.makeText(this, R.string.dashboard_not_saved, Toast.LENGTH_LONG).show();
    }

    private int dp(float n) {
        return Math.round(n * density);
    }

    // ---- the page ---------------------------------------------------------------------------------

    /** Back in front: loads again only what failed or has got old meanwhile. */
    private void wakePage() {
        if (web != null) web.onResume();
        schedule(failed ? 0 : Math.max(0, loadedAt + RELOAD_MS - SystemClock.elapsedRealtime()));
    }

    /** @param fresh another page, rather than the same one loaded again: hide the old picture until the new one is there */
    private void show(boolean fresh) {
        handler.removeCallbacks(reload);
        Dashboards.Item item = preview != null ? preview : list.current();
        if (item == null) {
            showPicker();
            return;
        }
        if (web == null && !createWeb()) {
            message.setText(R.string.dashboard_no_webview);
            failed = true;
            schedule(RETRY_MS);
            return;
        }
        if (fresh) {
            web.setAlpha(0f);
            message.setText(R.string.dashboard_opening);
            int count = list.items().size();
            note(preview != null || count < 2 ? item.name : item.name + "   " + (list.selected() + 1) + " / " + count);
        }
        failed = false;
        loadedAt = SystemClock.elapsedRealtime();
        loadedUrl = item.url;
        web.loadUrl(item.url);
        schedule(RELOAD_MS);
    }

    private void schedule(long delay) {
        handler.removeCallbacks(reload);
        if (resumed && !picking) handler.postDelayed(reload, delay);
    }

    private void note(String text) {
        note.setText(text);
        note.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideNote);
        handler.postDelayed(hideNote, NOTE_MS);
    }

    private void loadFailed(String why) {
        Log.w(TAG, "page failed: " + why);
        failed = true;
        if (web != null) web.setAlpha(0f);
        message.setText(R.string.dashboard_failed);
        schedule(RETRY_MS);
    }

    @SuppressLint("SetJavaScriptEnabled") // Dashboards are scripts. The page gets no bridge into the app and no files.
    private boolean createWeb() {
        try {
            web = new WebView(this);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "no WebView", unavailable);   // missing, disabled, or being updated right now
            return false;
        }
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        // Many dashboards, Claude's among them, draw in a frame from another domain.
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setFocusable(false);
        web.setAlpha(0f);   // white until the page has drawn something
        web.setWebViewClient(new Client());
        root.addView(web, 1, new FrameLayout.LayoutParams(-1, -1));   // above the message, below the note
        if (resumed) web.onResume();
        return true;
    }

    private void dropWeb() {
        if (web == null) return;
        root.removeView(web);
        web.destroy();
        web = null;
        loadedUrl = null;
    }

    private final class Client extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            // Stay on web pages: no app links, and nothing unencrypted.
            return request.isForMainFrame() && !"https".equalsIgnoreCase(request.getUrl().getScheme());
        }

        @Override public void onPageCommitVisible(WebView view, String url) {
            if (view == web && !failed) web.setAlpha(1f);
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (view == web && request.isForMainFrame()) loadFailed(error.getErrorCode() + " " + error.getDescription());
        }

        @Override public void onReceivedSslError(WebView view, SslErrorHandler ssl, SslError error) {
            ssl.cancel();   // reported for frames too, and a cancelled main frame may give no onReceivedError
            if (view == web && error.getUrl() != null && error.getUrl().equals(view.getUrl())) loadFailed("certificate");
        }

        /** The page ran out of memory or crashed. Without this answer Android would close the launcher with it. */
        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == web) {
                dropWeb();
                failed = true;
                message.setText(R.string.dashboard_opening);
                schedule(CRASH_RETRY_MS);
            }
            return true;
        }
    }

    /** A turn of the mouse wheel in the middle of the screen: unlike scrollBy it also reaches a page inside a frame. */
    private void scroll(int direction) {
        if (web == null) return;
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords at = new MotionEvent.PointerCoords();
        at.x = web.getWidth() / 2f;
        at.y = web.getHeight() / 2f;
        at.setAxisValue(MotionEvent.AXIS_VSCROLL, direction * 2f);
        long now = SystemClock.uptimeMillis();
        MotionEvent wheel = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1,
                new MotionEvent.PointerProperties[]{pointer}, new MotionEvent.PointerCoords[]{at},
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0);
        web.dispatchGenericMotionEvent(wheel);
        wheel.recycle();
    }

    // ---- the remote -------------------------------------------------------------------------------

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (picking) return super.dispatchKeyEvent(event);   // the list is ordinary focus and clicks
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean first = down && event.getRepeatCount() == 0;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (first) step(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (first) step(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (down) scroll(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) scroll(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_BACK:
                // On release: a held key's repeats would press the first row of the list it has just opened.
                if (!down && !event.isCanceled() && popup == null) {
                    if (preview != null) askToSave();
                    else showPicker();
                }
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    private void step(int by) {
        if (preview != null || list.items().size() < 2) return;
        list.step(by);
        save();
        show(true);
    }

    // ---- the list ---------------------------------------------------------------------------------

    private void createPicker() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(60), dp(44), dp(60), dp(40));
        column.setClipToPadding(false);
        column.setClipChildren(false);
        TextView title = new TextView(this);
        title.setText(R.string.tool_dashboards);
        title.setTextColor(Color.WHITE);
        title.setTextSize(34);
        column.addView(title);
        TextView hint = new TextView(this);
        hint.setText(R.string.dashboard_hint);
        hint.setTextColor(0x99FFFFFF);
        hint.setTextSize(15);
        hint.setPadding(0, dp(4), 0, dp(20));
        column.addView(hint);
        cards = new GridLayout(this);
        cards.setColumnCount(PICKER_COLUMNS);
        cards.setClipChildren(false);
        cards.setClipToPadding(false);
        column.addView(cards);
        picker = new ScrollView(this);
        int w = getResources().getDisplayMetrics().widthPixels / 2, h = getResources().getDisplayMetrics().heightPixels / 2;
        BitmapDrawable backdrop = new BitmapDrawable(getResources(), Bitmap.createBitmap(
                SmoothGradient.linear(w, h, 0, 1, 0xFF131A33, 0xFF07090F), w, h, Bitmap.Config.ARGB_8888));
        backdrop.setGravity(Gravity.FILL);
        backdrop.setFilterBitmap(false);
        picker.setBackground(backdrop);
        picker.setVerticalScrollBarEnabled(false);
        picker.setFocusable(false);
        picker.setClipToPadding(false);
        picker.addView(column, new FrameLayout.LayoutParams(-1, -2));
        root.addView(picker, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showPicker() {
        picking = true;
        handler.removeCallbacks(reload);
        if (web != null) web.onPause();
        cards.removeAllViews();
        View focus = null;
        for (int i = 0; i < list.items().size(); i++) {
            int index = i;
            Dashboards.Item item = list.items().get(i);
            View card = card(item.name, R.drawable.ic_chart, () -> {
                list.select(index);
                save();
                openPage();
            });
            card.setOnLongClickListener(v -> {
                manage(index);
                return true;
            });
            if (i == list.selected()) focus = card;
        }
        View add = card(getString(R.string.dashboard_add), R.drawable.ic_add, () -> openForm(null));
        picker.setVisibility(View.VISIBLE);
        (focus == null ? add : focus).requestFocus();
    }

    /** A tile like Home's: it grows and turns white under the focus. */
    private View card(String name, int icon, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        ColorStateList ink = new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                new int[]{0xFF111111, Color.WHITE});
        ImageView mark = new ImageView(this);
        mark.setImageResource(icon);
        mark.setImageTintList(ink);
        mark.setDuplicateParentStateEnabled(true);
        card.addView(mark, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView label = new TextView(this);
        label.setText(name);
        label.setTextSize(19);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.BOTTOM | Gravity.START);
        label.setTextColor(ink);
        label.setDuplicateParentStateEnabled(true);
        card.addView(label, new LinearLayout.LayoutParams(-1, 0, 1));
        card.setContentDescription(name);
        int width = (getResources().getDisplayMetrics().widthPixels - 2 * LightRoom.side() - dp(120) - PICKER_COLUMNS * dp(16)) / PICKER_COLUMNS;
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, plate(0xFFFFFFFF, 0xFFE4E9F5));
        background.addState(new int[0], plate(0xFF2A3E80, 0xFF1B2750));
        card.setBackground(background);
        card.setFocusable(true);
        card.setClickable(true);
        card.setOnClickListener(v -> action.run());
        card.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.06f : 1f)
                .scaleY(focused ? 1.06f : 1f).setDuration(140).start());
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = width;
        lp.height = dp(118);
        lp.setMargins(dp(8), dp(8), dp(8), dp(8));
        cards.addView(card, lp);
        return card;
    }

    private GradientDrawable plate(int top, int bottom) {
        GradientDrawable plate = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        plate.setCornerRadius(16 * density);
        return plate;
    }

    /** From the list to the page. */
    private void openPage() {
        picking = false;
        picker.setVisibility(View.GONE);
        root.requestFocus();
        Dashboards.Item item = preview != null ? preview : list.current();
        if (web != null && item != null && item.url.equals(loadedUrl)) wakePage();
        else {
            if (web != null) web.onResume();
            show(true);
        }
    }

    private void manage(int index) {
        Dashboards.Item item = list.items().get(index);
        LinearLayout rows = newPanel();
        View change = row(rows, R.drawable.ic_settings, getString(R.string.dashboard_change), () -> openForm(item));
        View delete = row(rows, R.drawable.ic_delete, getString(R.string.dashboard_delete), () -> {});
        delete.setOnClickListener(v -> {
            TextView title = v.findViewById(R.id.title);
            String confirm = getString(R.string.dashboard_delete_confirm);
            if (!confirm.contentEquals(title.getText())) {
                title.setText(confirm);
                return;
            }
            dismissPopup();
            list.remove(index);
            save();
            showPicker();
        });
        openPanel(rows, change, Gravity.CENTER);
    }

    private void askToSave() {
        LinearLayout rows = newPanel();
        View yes = row(rows, R.drawable.ic_picture, getString(R.string.dashboard_save), () -> {
            boolean saved = editedUrl == null ? list.add(preview) : list.replace(editedUrl, preview);
            if (!saved) Toast.makeText(this, R.string.dashboard_full, Toast.LENGTH_LONG).show();
            endPreview(!saved);
        });
        row(rows, R.drawable.ic_close, getString(R.string.dashboard_discard), () -> endPreview(true));
        openPanel(rows, yes, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    }

    /** @param back the previewed page was not kept: to the list */
    private void endPreview(boolean back) {
        preview = null;
        editedUrl = null;
        if (back) showPicker();
        else save();
    }

    private void openForm(Dashboards.Item edited) {
        if (edited == null && list.items().size() >= Dashboards.MAX) {
            Toast.makeText(this, R.string.dashboard_full, Toast.LENGTH_LONG).show();
            return;
        }
        editedUrl = edited == null ? null : edited.url;
        Intent form = new Intent(this, AddDashboardActivity.class);
        if (edited != null) form.putExtra(AddDashboardActivity.EXTRA_NAME, edited.name)
                .putExtra(AddDashboardActivity.EXTRA_URL, edited.url);
        startActivityForResult(form, ADD_REQUEST);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != ADD_REQUEST) return;
        String url = data == null ? null : Dashboards.link(data.getStringExtra(AddDashboardActivity.EXTRA_URL));
        if (result != RESULT_OK || url == null) {
            editedUrl = null;
            return;
        }
        preview = new Dashboards.Item(Dashboards.name(data.getStringExtra(AddDashboardActivity.EXTRA_NAME), url), url);
        openPage();
        root.post(() -> {
            if (preview != null && popup == null && !isFinishing() && !isDestroyed()) askToSave();
        });
    }

    // ---- panels, in Home's glass style --------------------------------------------------------------

    private LinearLayout newPanel() {
        return getLayoutInflater().inflate(R.layout.popup_inputs, root, false).findViewById(R.id.rows);
    }

    private View row(LinearLayout rows, int icon, String title, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        row.findViewById(R.id.status).setVisibility(View.GONE);
        row.findViewById(R.id.dot).setVisibility(View.GONE);
        row.setOnClickListener(v -> {
            dismissPopup();
            action.run();
        });
        rows.addView(row);
        return row;
    }

    private void openPanel(LinearLayout rows, View focus, int gravity) {
        dismissPopup();
        View panel = (View) rows.getParent();
        ScrollView scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.addView(panel, new FrameLayout.LayoutParams(-1, -2));
        int width = dp(380);
        int highest = Math.max(dp(200), root.getHeight() - dp(64));
        scroller.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(highest, View.MeasureSpec.AT_MOST));
        PopupWindow opened = new PopupWindow(scroller, width, scroller.getMeasuredHeight(), true);
        opened.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        opened.setOnDismissListener(() -> {
            if (popup == opened) popup = null;
        });
        popup = opened;
        opened.showAtLocation(root, gravity, 0, gravity == Gravity.CENTER ? 0 : dp(24) + LightRoom.side());
        focus.requestFocus();
    }

    private void dismissPopup() {
        if (popup != null) popup.dismiss();
    }
}
