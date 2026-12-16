/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** Calls only our shell adapter, authenticated by the kernel's peer UID. */
public final class MiracastClient {
    private MiracastClient() {}
    public static String command(String command) {
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress("neo.miracast.v1"));
            socket.setSoTimeout(6500);
            socket.getOutputStream().write((command + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String state = new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine();
            return state == null ? "UNAVAILABLE" : state;
        } catch (java.io.IOException unavailable) { return "UNAVAILABLE"; }
    }
}
