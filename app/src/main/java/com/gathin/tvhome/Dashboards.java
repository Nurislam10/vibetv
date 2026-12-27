package com.gathin.tvhome;

import android.util.AtomicFile;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Work mode's dashboards: web pages with a name, in the order they were added, and the one shown last. Kept in the
 * launcher's private files (dashboards.txt). The list starts empty: this repository is public, so no owner's link
 * is built into the APK.
 *
 * Format, UTF-8 text: {@code vibetv-dashboards 1}, then {@code selected <index>}, then {@code <url><tab><name>} lines.
 */
final class Dashboards {
    private static final String TAG = "TvHome.Dashboards";
    static final String FILE_NAME = "dashboards.txt";
    private static final String MAGIC = "vibetv-dashboards 1";
    private static final String SELECTED = "selected ";
    static final int MAX = 30;
    private static final int MAX_NAME = 60;
    private static final int MAX_URL = 2000;
    private static final Pattern LINK = Pattern.compile("https://[^\\s<>\"'«»]+", Pattern.CASE_INSENSITIVE);
    /** A public-looking host name: no user info, and at least one dot. */
    private static final Pattern LINK_PARTS = Pattern.compile(
            "https://([\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+)(:\\d{1,5})?([/?#].*)?", Pattern.CASE_INSENSITIVE);

    static final class Item {
        final String name;
        final String url;

        Item(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private int selected;

    List<Item> items() {
        return Collections.unmodifiableList(items);
    }

    int selected() {
        return selected;
    }

    /** The dashboard to show, or null when there is none. */
    Item current() {
        return items.isEmpty() ? null : items.get(selected);
    }

    void select(int index) {
        if (index >= 0 && index < items.size()) selected = index;
    }

    /** Left (-1) and Right (+1) on the remote; past either end it goes round. */
    void step(int by) {
        if (!items.isEmpty()) selected = Math.floorMod(selected + by, items.size());
    }

    /** Adds the page and selects it. A link already in the list only gets the new name. False when the list is full. */
    boolean add(Item item) {
        int at = indexOf(item.url);
        if (at >= 0) items.set(at, item);
        else if (items.size() >= MAX) return false;
        else {
            items.add(item);
            at = items.size() - 1;
        }
        selected = at;
        return true;
    }

    /** Puts a new name or link on the page that had oldUrl, in its old place, and selects it. */
    boolean replace(String oldUrl, Item item) {
        int at = indexOf(oldUrl);
        if (at < 0) return add(item);
        int same = indexOf(item.url);
        items.set(at, item);
        selected = at;
        if (same >= 0 && same != at) remove(same);
        return true;
    }

    /** The page shown stays the same, or becomes the next one when it was the page removed. */
    void remove(int index) {
        if (index < 0 || index >= items.size()) return;
        items.remove(index);
        if (index < selected) selected--;
        if (selected >= items.size()) selected = 0;
    }

    private int indexOf(String url) {
        for (int i = 0; i < items.size(); i++) if (items.get(i).url.equals(url)) return i;
        return -1;
    }

    /** The first https link in what was pasted (people often paste a whole message), or null when there is none. */
    static String link(String text) {
        if (text == null) return null;
        String input = text.trim();
        Matcher found = LINK.matcher(input);
        String url;
        if (found.find()) url = found.group();
        else if (!input.contains("://") && input.matches("\\S+")) url = "https://" + input;   // "claude.ai/..."
        else return null;
        while (!url.isEmpty() && ".,;!".indexOf(url.charAt(url.length() - 1)) >= 0) url = url.substring(0, url.length() - 1);
        return url.length() <= MAX_URL && LINK_PARTS.matcher(url).matches() ? url : null;
    }

    /** A name for the list: one line, not too long, and the site's address when nothing was typed. */
    static String name(String text, String url) {
        String name = text == null ? "" : text.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (name.codePointCount(0, name.length()) > MAX_NAME)
            name = name.substring(0, name.offsetByCodePoints(0, MAX_NAME)).trim();
        if (!name.isEmpty()) return name;
        Matcher parts = LINK_PARTS.matcher(url);
        return parts.matches() ? parts.group(1) : url;
    }

    String encode() {
        StringBuilder out = new StringBuilder(MAGIC).append('\n').append(SELECTED).append(selected).append('\n');
        for (Item item : items) out.append(item.url).append('\t').append(item.name).append('\n');
        return out.toString();
    }

    /** The list in this text; a line that is not a dashboard is left out. Null when it is not such a file. */
    static Dashboards decode(String text) {
        String[] lines = text.split("\n");
        if (lines.length < 2 || !lines[0].equals(MAGIC) || !lines[1].startsWith(SELECTED)) return null;
        Dashboards list = new Dashboards();
        for (int i = 2; i < lines.length; i++) {
            int tab = lines[i].indexOf('\t');
            if (tab < 0) continue;
            String url = link(lines[i].substring(0, tab));
            if (url != null) list.add(new Item(name(lines[i].substring(tab + 1), url), url));
        }
        list.selected = 0;
        try {
            list.select(Integer.parseInt(lines[1].substring(SELECTED.length())));
        } catch (NumberFormatException firstOne) {
            // Nothing selected in the file: the first page is shown.
        }
        return list;
    }

    static Dashboards load(File file) {
        if (file.exists()) {
            try {
                Dashboards saved = decode(new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8));
                if (saved != null) return saved;
                Log.w(TAG, file.getName() + " is not valid; ignored");
            } catch (IOException e) {
                Log.w(TAG, "cannot read " + file.getName() + ": " + e);
            }
        }
        return new Dashboards();
    }

    boolean save(File file) {
        AtomicFile target = new AtomicFile(file);
        FileOutputStream out = null;
        try {
            out = target.startWrite();
            out.write(encode().getBytes(StandardCharsets.UTF_8));
            target.finishWrite(out);
            return true;
        } catch (IOException e) {
            Log.w(TAG, "cannot write " + file.getName() + ": " + e);
            if (out != null) target.failWrite(out);
            return false;
        }
    }
}
