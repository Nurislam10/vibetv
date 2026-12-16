/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

/** Meaning of the Miracast helper's replies: OFF, STARTING, READY, CONNECTING, PLAYING, ERROR:x, UNAVAILABLE. */
final class MiracastState {
    /** Reception costs the TV's Wi-Fi speed, so an unused receiver switches itself off. */
    static final long IDLE_LIMIT_MS = 10 * 60_000;
    private MiracastState() {}
    /** An error counts as on: the helper keeps receiving until STOP clears it. */
    static boolean on(String state) { return !state.equals("OFF") && !state.equals("UNAVAILABLE"); }
    static boolean idle(String state) { return state.equals("READY") || state.startsWith("ERROR"); }
    static String hint(String state, String name) {
        switch (state) {
            case "OFF": case "UNAVAILABLE": return "Өшірулі";
            case "STARTING": return "Қосылуда…";
            case "READY": return "Құрылғыда: «" + name + "»";
            case "CONNECTING": return "Құрылғы қосылуда…";
            case "PLAYING": return "Экран көрсетіліп тұр";
            default: return "Қате: өшіріп, қайта қосыңыз";
        }
    }
}
