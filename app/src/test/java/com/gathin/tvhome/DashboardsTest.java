package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DashboardsTest {
    private static Dashboards.Item item(String name) {
        return new Dashboards.Item(name, "https://example.com/" + name);
    }

    private static Dashboards list(String... names) {
        Dashboards list = new Dashboards();
        for (String name : names) list.add(item(name));
        return list;
    }

    @Test public void leftAndRightGoRound() {
        Dashboards list = list("a", "b", "c");
        assertEquals("c", list.current().name);
        list.step(1);
        assertEquals("a", list.current().name);
        list.step(-1);
        assertEquals("c", list.current().name);
        Dashboards empty = new Dashboards();
        empty.step(1);
        assertNull(empty.current());
    }

    @Test public void savedListComesBackWithItsSelection() {
        Dashboards list = list("a", "b", "c");
        list.add(new Dashboards.Item("Сату пульсі", "https://example.com/x?y=1#z"));
        list.select(1);
        Dashboards back = Dashboards.decode(list.encode());
        assertEquals(4, back.items().size());
        assertEquals("b", back.current().name);
        assertEquals("Сату пульсі", back.items().get(3).name);
        assertEquals("https://example.com/x?y=1#z", back.items().get(3).url);
    }

    @Test public void damagedFilesDoNotBreakTheList() {
        assertNull(Dashboards.decode(""));
        assertNull(Dashboards.decode("something else\nselected 0\n"));
        Dashboards back = Dashboards.decode("vibetv-dashboards 1\nselected 9\nno tab\nhttp://plain.example\tx\nhttps://ok.example\tok\n");
        assertEquals(1, back.items().size());
        assertEquals("ok", back.current().name);
    }

    @Test public void theSameLinkIsKeptOnce() {
        Dashboards list = list("a", "b");
        list.add(new Dashboards.Item("renamed", "https://example.com/a"));
        assertEquals(2, list.items().size());
        assertEquals("renamed", list.current().name);
    }

    @Test public void changingKeepsThePlace() {
        Dashboards list = list("a", "b", "c");
        list.replace("https://example.com/b", new Dashboards.Item("new", "https://example.com/new"));
        assertEquals("new", list.items().get(1).name);
        assertEquals("new", list.current().name);
        // Its new link is one that is already there: one of the two goes.
        list.replace("https://example.com/new", new Dashboards.Item("A", "https://example.com/a"));
        assertEquals(2, list.items().size());
        assertEquals("A", list.current().name);
        assertEquals("c", list.items().get(1).name);
    }

    @Test public void removingKeepsThePageShown() {
        Dashboards list = list("a", "b", "c");
        list.select(1);
        list.remove(0);
        assertEquals("b", list.current().name);
        list.remove(0);
        assertEquals("c", list.current().name);
        list.remove(0);
        assertNull(list.current());
    }

    @Test public void theListHasAnEnd() {
        Dashboards list = new Dashboards();
        for (int i = 0; i < Dashboards.MAX; i++) assertTrue(list.add(item("n" + i)));
        assertFalse(list.add(item("more")));
        assertEquals(Dashboards.MAX, list.items().size());
    }

    @Test public void findsTheLinkInWhatWasPasted() {
        assertEquals("https://claude.ai/artifact/Ab1", Dashboards.link("  https://claude.ai/artifact/Ab1 \n"));
        assertEquals("https://claude.ai/artifact/Ab1", Dashboards.link("Міне: https://claude.ai/artifact/Ab1."));
        assertEquals("https://claude.ai/artifact/Ab1", Dashboards.link("claude.ai/artifact/Ab1"));
        assertEquals("https://example.com:8443/a?b=c#d", Dashboards.link("https://example.com:8443/a?b=c#d"));
    }

    @Test public void refusesWhatIsNotASafePage() {
        for (String bad : new String[]{null, "", "сату", "http://example.com", "javascript:alert(1)", "file:///data/x",
                "https://user:pass@example.com/", "https://localhost/", "https://", "two words"})
            assertNull(bad, Dashboards.link(bad));
        StringBuilder huge = new StringBuilder("https://example.com/");
        for (int i = 0; i < 2100; i++) huge.append('a');
        assertNull(Dashboards.link(huge.toString()));
    }

    @Test public void namesAreOneShortLine() {
        assertEquals("a b", Dashboards.name(" a\n\tb ", "https://example.com/x"));
        assertEquals("example.com", Dashboards.name(" ", "https://example.com/x"));
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 70; i++) longName.append("😀");
        assertEquals(60, Dashboards.name(longName.toString(), "").codePoints().count());
    }
}
