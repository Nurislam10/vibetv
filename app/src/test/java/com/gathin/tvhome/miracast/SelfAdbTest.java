/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

/** Checks the client against a fake adbd that verifies keys and signatures the way adbd does. */
public class SelfAdbTest {
    private static KeyPair key() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    /** Decodes the mincrypt struct and returns {modulus, exponent}, checking n0inv and rr. */
    private static BigInteger[] decode(String publicKey) {
        String base64 = publicKey.substring(0, publicKey.indexOf(' '));
        ByteBuffer buffer = ByteBuffer.wrap(Base64.getDecoder().decode(base64)).order(ByteOrder.LITTLE_ENDIAN);
        int words = buffer.getInt();
        assertEquals(64, words);
        long n0inv = buffer.getInt() & 0xffffffffL;
        byte[] n = new byte[words * 4], rr = new byte[words * 4];
        buffer.get(n).get(rr);
        int e = buffer.getInt();
        assertEquals(0, buffer.remaining());
        BigInteger modulus = fromLittle(n), r32 = BigInteger.ONE.shiftLeft(32);
        assertEquals(r32.subtract(BigInteger.ONE),
                modulus.mod(r32).multiply(BigInteger.valueOf(n0inv)).mod(r32)); // n0 * n0inv == -1
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(modulus), fromLittle(rr));
        return new BigInteger[]{modulus, BigInteger.valueOf(e)};
    }
    private static BigInteger fromLittle(byte[] little) {
        byte[] big = new byte[little.length];
        for (int i = 0; i < little.length; i++) big[i] = little[little.length - 1 - i];
        return new BigInteger(1, big);
    }
    private static boolean verify(BigInteger[] key, byte[] token, byte[] signature) {
        byte[] block = new BigInteger(1, signature).modPow(key[1], key[0]).toByteArray(); // leading 0x00 dropped
        byte[] info = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        if (block.length != 255 || block[0] != 1) return false;
        int at = 1;
        while (block[at] == (byte) 0xff) at++;
        if (at < 9 || block[at++] != 0) return false;
        for (byte b : info) if (block[at++] != b) return false;
        for (byte b : token) if (block[at++] != b) return false;
        return at == block.length;
    }

    @Test public void publicKeyMatchesKey() throws Exception {
        KeyPair pair = key();
        SelfAdb adb = new SelfAdb(pair, "314tv@vibetv");
        String text = adb.publicKeyString();
        assertTrue(text.endsWith(" 314tv@vibetv"));
        BigInteger[] decoded = decode(text);
        assertEquals(((java.security.interfaces.RSAPublicKey) pair.getPublic()).getModulus(), decoded[0]);
        assertEquals(BigInteger.valueOf(65537), decoded[1]);
    }

    @Test public void signatureIsPkcs1Sha1OverToken() throws Exception {
        KeyPair pair = key();
        SelfAdb adb = new SelfAdb(pair, "x");
        byte[] token = new byte[20];
        new java.util.Random(7).nextBytes(token);
        byte[] signature = adb.sign(token);
        assertEquals(256, signature.length);
        assertTrue(verify(decode(adb.publicKeyString()), token, signature));
        // Same bytes as a standard NONEwithRSA signature over DigestInfo(SHA-1) || token.
        java.security.Signature standard = java.security.Signature.getInstance("NONEwithRSA");
        standard.initSign(pair.getPrivate());
        byte[] info = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        standard.update(info);
        standard.update(token);
        assertArrayEquals(standard.sign(), signature);
    }

    @Test public void keyIsSavedAndReloaded() throws Exception {
        java.io.File dir = Files.createTempDirectory("selfadb").toFile();
        KeyPair first = SelfAdb.loadOrCreateKey(new java.io.File(dir, "keys"));
        KeyPair second = SelfAdb.loadOrCreateKey(new java.io.File(dir, "keys"));
        assertArrayEquals(first.getPublic().getEncoded(), second.getPublic().getEncoded());
        assertArrayEquals(first.getPrivate().getEncoded(), second.getPrivate().getEncoded());
    }

    /** Fake adbd: unknown key first (so the client offers its public key), then "Allow" and a shell stream. */
    private static Thread fakeAdbd(ServerSocket server, boolean knowsKey, boolean allow,
                                   AtomicReference<String> command, AtomicReference<Throwable> problem) {
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                SelfAdb.Message hello = SelfAdb.read(in);
                assertEquals(SelfAdb.A_CNXN, hello.command);
                byte[] token = new byte[20];
                new java.util.Random(3).nextBytes(token);
                SelfAdb.send(out, SelfAdb.A_AUTH, SelfAdb.AUTH_TOKEN, 0, token);
                SelfAdb.Message signature = SelfAdb.read(in);
                assertEquals(SelfAdb.A_AUTH, signature.command);
                assertEquals(SelfAdb.AUTH_SIGNATURE, signature.arg0);
                if (!knowsKey) {
                    SelfAdb.send(out, SelfAdb.A_AUTH, SelfAdb.AUTH_TOKEN, 0, token);
                    SelfAdb.Message offered = SelfAdb.read(in);
                    assertEquals(SelfAdb.AUTH_RSAPUBLICKEY, offered.arg0);
                    String text = new String(offered.data, StandardCharsets.UTF_8);
                    assertTrue(text.endsWith("\0"));
                    BigInteger[] key = decode(text.substring(0, text.length() - 1));
                    assertTrue("signature must verify with the offered key", verify(key, token, signature.data));
                    if (!allow) return; // the TV's dialog: Deny closes the connection
                }
                SelfAdb.send(out, SelfAdb.A_CNXN, 0x01000001, 256 * 1024, "device::\0".getBytes(StandardCharsets.UTF_8));
                SelfAdb.Message open = SelfAdb.read(in);
                assertEquals(SelfAdb.A_OPEN, open.command);
                command.set(new String(open.data, StandardCharsets.UTF_8));
                SelfAdb.send(out, SelfAdb.A_OKAY, 77, open.arg0, new byte[0]);
                SelfAdb.send(out, SelfAdb.A_WRTE, 77, open.arg0, "started\n".getBytes(StandardCharsets.UTF_8));
                assertEquals(SelfAdb.A_OKAY, SelfAdb.read(in).command);
                SelfAdb.send(out, SelfAdb.A_CLSE, 77, open.arg0, new byte[0]);
                assertEquals(SelfAdb.A_CLSE, SelfAdb.read(in).command);
            } catch (Throwable error) { problem.set(error); }
        });
        thread.start();
        return thread;
    }

    @Test public void newKeyIsOfferedThenShellRuns() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> command = new AtomicReference<>();
            AtomicReference<Throwable> problem = new AtomicReference<>();
            Thread adbd = fakeAdbd(server, false, true, command, problem);
            String output = new SelfAdb(key(), "x").shell("127.0.0.1", server.getLocalPort(), "echo hi", 5000);
            adbd.join(5000);
            if (problem.get() != null) throw new AssertionError(problem.get());
            assertEquals("started\n", output);
            assertEquals("shell:echo hi\0", command.get());
        }
    }

    @Test public void knownKeyNeedsNoPrompt() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<String> command = new AtomicReference<>();
            AtomicReference<Throwable> problem = new AtomicReference<>();
            Thread adbd = fakeAdbd(server, true, true, command, problem);
            assertEquals("started\n", new SelfAdb(key(), "x").shell("127.0.0.1", server.getLocalPort(), "true", 5000));
            adbd.join(5000);
            if (problem.get() != null) throw new AssertionError(problem.get());
        }
    }

    @Test public void deniedPromptIsReportedAsRejected() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            AtomicReference<Throwable> problem = new AtomicReference<>();
            Thread adbd = fakeAdbd(server, false, false, new AtomicReference<>(), problem);
            try {
                new SelfAdb(key(), "x").shell("127.0.0.1", server.getLocalPort(), "true", 5000);
                fail("expected a failure");
            } catch (SelfAdb.Failure failure) {
                assertTrue(failure.rejected);
            }
            adbd.join(5000);
            if (problem.get() != null) throw new AssertionError(problem.get());
        }
    }

    /** The daily keep-alive passes 0: an unknown key must fail quietly, never open the TV's prompt. */
    @Test public void keepAliveNeverOffersTheKey() throws Exception {
        try (ServerSocket server = new ServerSocket(0)) {
            Thread adbd = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    SelfAdb.read(socket.getInputStream());
                    byte[] token = new byte[20];
                    SelfAdb.send(socket.getOutputStream(), SelfAdb.A_AUTH, SelfAdb.AUTH_TOKEN, 0, token);
                    SelfAdb.read(socket.getInputStream());
                    SelfAdb.send(socket.getOutputStream(), SelfAdb.A_AUTH, SelfAdb.AUTH_TOKEN, 0, token);
                    socket.setSoTimeout(2000);
                    try { SelfAdb.read(socket.getInputStream()); fail("the key was offered"); }
                    catch (java.io.IOException closed) { /* expected: the client gave up */ }
                } catch (java.io.IOException ignored) {}
            });
            adbd.start();
            try {
                new SelfAdb(key(), "x").shell("127.0.0.1", server.getLocalPort(), "true", 0);
                fail("expected a failure");
            } catch (SelfAdb.Failure failure) {
                assertTrue(failure.rejected);
            }
            adbd.join(5000);
        }
    }

    @Test public void closedPortIsReportedAsRefused() throws Exception {
        int port;
        try (ServerSocket server = new ServerSocket(0)) { port = server.getLocalPort(); }
        try {
            new SelfAdb(key(), "x").shell("127.0.0.1", port, "true", 1000);
            fail("expected a failure");
        } catch (SelfAdb.Failure failure) {
            assertTrue(failure.refused);
        }
    }
}
