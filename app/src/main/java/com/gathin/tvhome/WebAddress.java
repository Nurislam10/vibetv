package com.gathin.tvhome;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Pattern;

/** What was typed into the browser's field: a site's address, or words to search for. */
final class WebAddress {
    static final String SEARCH = "https://www.google.com/search?q=";
    private static final int MAX_SEARCH = 500;
    /** "kino.kz", "kino.kz/film?id=1", "192.168.1.1:80": no spaces, and a dot inside the host. */
    private static final Pattern HOST = Pattern.compile("[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+(:\\d{1,5})?([/?#]\\S*)?");
    private static final Pattern NUMBER = Pattern.compile("[\\d.,]+");

    private WebAddress() {
    }

    /** The https page to open, or null for an empty field. Only https: this app does not load unencrypted pages. */
    static String resolve(String typed) {
        String text = typed == null ? "" : typed.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        if (text.isEmpty()) return null;
        String bare = text.toLowerCase(Locale.ROOT).startsWith("http://") ? text.substring(7) : text;
        if (bare.contains("://")) {
            String link = Dashboards.link(bare);   // also finds the link in a whole pasted message
            if (link != null) return link;
        } else if (HOST.matcher(bare).matches() && !NUMBER.matcher(bare).matches()) {
            String link = Dashboards.link(bare);
            if (link != null) return link;
        }
        if (text.length() > MAX_SEARCH) text = text.substring(0, text.offsetByCodePoints(0, text.codePointCount(0, MAX_SEARCH)));
        try {
            return SEARCH + URLEncoder.encode(text, "UTF-8");
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
