/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HelperStarterTest {
    /** Without these the TV's adbd hangs up the terminal and kills the helper before it has detached. */
    @Test public void helperSurvivesTheShellExiting() {
        String command = HelperStarter.command("/data/app/base.apk");
        assertTrue(command, command.startsWith("trap '' HUP; "));
        assertTrue(command, command.endsWith("; sleep 1; echo started"));
        assertTrue(command, command.contains("CLASSPATH='/data/app/base.apk'"));
    }
}
