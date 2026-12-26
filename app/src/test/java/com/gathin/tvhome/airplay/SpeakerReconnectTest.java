/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.airplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothProfile;
import org.junit.Test;

public class SpeakerReconnectTest {
    @Test public void triesOftenAtFirstThenBacksOffButNeverStops() {
        long elapsed = 0;
        int tries = 0;
        while (elapsed + SpeakerReconnect.delayMs(tries) <= 120_000) elapsed += SpeakerReconnect.delayMs(tries++);
        assertEquals(12, tries);
        while (elapsed + SpeakerReconnect.delayMs(tries) <= 600_000) elapsed += SpeakerReconnect.delayMs(tries++);
        assertEquals(28, tries);
        assertEquals(120_000, SpeakerReconnect.delayMs(100_000));
    }
    @Test public void aFailedTryIsNotALostSpeaker() {
        assertTrue(SpeakerReconnect.lost(BluetoothProfile.STATE_CONNECTED));
        assertTrue(SpeakerReconnect.lost(BluetoothProfile.STATE_DISCONNECTING));
        assertFalse(SpeakerReconnect.lost(BluetoothProfile.STATE_CONNECTING));
        assertFalse(SpeakerReconnect.lost(BluetoothProfile.STATE_DISCONNECTED));
    }
    @Test public void onlyAPauseCausedByTheLossIsUndone() {
        assertTrue(SpeakerReconnect.pausedByLoss(false, 100_090, 100_000));
        assertTrue(SpeakerReconnect.pausedByLoss(false, 99_500, 100_000));
        assertFalse(SpeakerReconnect.pausedByLoss(false, 60_000, 100_000)); // paused by hand earlier
        assertFalse(SpeakerReconnect.pausedByLoss(true, 100_090, 100_000)); // something plays on
        assertFalse(SpeakerReconnect.pausedByLoss(false, 0, 1_000)); // nothing has played since the start
    }
    @Test public void headphonesAreLeftAlone() {
        assertTrue(SpeakerReconnect.personal(BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES));
        assertTrue(SpeakerReconnect.personal(BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET));
        assertFalse(SpeakerReconnect.personal(BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER));
        assertFalse(SpeakerReconnect.personal(BluetoothClass.Device.AUDIO_VIDEO_UNCATEGORIZED));
    }
}
