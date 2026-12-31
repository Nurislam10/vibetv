package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class WebAddressTest {
    @Test public void sitesOpenOverHttps() {
        assertEquals("https://kino.kz", WebAddress.resolve(" kino.kz "));
        assertEquals("https://kino.kz/film?id=1", WebAddress.resolve("http://kino.kz/film?id=1"));
        assertEquals("https://qaz.example/a#b", WebAddress.resolve("https://qaz.example/a#b"));
        assertEquals("https://example.com/x", WebAddress.resolve("Мынаны қара: https://example.com/x"));
        assertEquals("https://қазақ.қаз", WebAddress.resolve("қазақ.қаз"));
    }

    @Test public void anythingElseIsASearch() {
        assertEquals(WebAddress.SEARCH + "kino", WebAddress.resolve("kino"));
        assertEquals(WebAddress.SEARCH + "%D0%BA%D0%B8%D0%BD%D0%BE+2026", WebAddress.resolve("кино\n 2026"));
        assertEquals(WebAddress.SEARCH + "3.14", WebAddress.resolve("3.14"));
        assertEquals(WebAddress.SEARCH + "javascript%3Aalert%281%29", WebAddress.resolve("javascript:alert(1)"));
        assertEquals(WebAddress.SEARCH + "file%3A%2F%2F%2Fsdcard", WebAddress.resolve("file:///sdcard"));
    }

    @Test public void nothingTypedOpensNothing() {
        assertNull(WebAddress.resolve(null));
        assertNull(WebAddress.resolve("  \n"));
    }
}
