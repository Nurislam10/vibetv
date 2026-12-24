package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WifiConnectorTest {
    @Test public void securityFromCapabilities() {
        assertEquals(WifiConnector.Security.PASSWORD, WifiConnector.security("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]"));
        assertEquals(WifiConnector.Security.PASSWORD, WifiConnector.security("[RSN-PSK+SAE-CCMP][ESS]"));
        assertEquals(WifiConnector.Security.OPEN, WifiConnector.security("[ESS][WPS]"));
        assertEquals(WifiConnector.Security.OTHER, WifiConnector.security("[RSN-SAE-CCMP][ESS]"));
        assertEquals(WifiConnector.Security.OTHER, WifiConnector.security("[WPA2-EAP-CCMP][ESS]"));
        assertEquals(WifiConnector.Security.OTHER, WifiConnector.security("[WEP][ESS]"));
        assertEquals(WifiConnector.Security.OTHER, WifiConnector.security(null));
    }

    @Test public void passwordLength() {
        assertFalse(WifiConnector.validPassword("1234567"));
        assertTrue(WifiConnector.validPassword("12345678"));
        assertTrue(WifiConnector.validPassword("with space & \"quote\""));
        assertFalse(WifiConnector.validPassword("құпиясөз"));
    }

    /** SSIDs with spaces or Cyrillic must survive the space-separated command. */
    @Test public void hexIsUtf8() {
        assertEquals("4120d0af", WifiConnector.hex("A Я"));
    }
}
