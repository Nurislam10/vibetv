/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.gathin.tvhome.miracast;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * A minimal ADB client for the TV's own adbd on 127.0.0.1 (network debugging, classic TCP mode).
 * It runs one shell command as the shell user, exactly as `adb shell` from a computer would.
 * The first connection makes the TV ask "Allow debugging?" once; with "Always allow" ticked,
 * later connections need nobody. Plain Java (no Android classes), so it is tested on the JVM.
 */
public final class SelfAdb {
    static final int A_CNXN = 0x4e584e43, A_AUTH = 0x48545541, A_OPEN = 0x4e45504f,
            A_OKAY = 0x59414b4f, A_CLSE = 0x45534c43, A_WRTE = 0x45545257, A_STLS = 0x534c5453;
    static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    static final int VERSION = 0x01000000, MAX_PAYLOAD = 4096;
    private static final byte[] SHA1_DIGEST_INFO = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02,
            0x1a, 0x05, 0x00, 0x04, 0x14};

    /** Why a run failed, so the caller can tell "adbd not up yet" from "the TV said no". */
    public static final class Failure extends IOException {
        public final boolean refused, rejected;
        Failure(String message, boolean refused, boolean rejected) {
            super(message);
            this.refused = refused;
            this.rejected = rejected;
        }
    }

    private final KeyPair keys;
    private final String name;

    public SelfAdb(KeyPair keys, String name) { this.keys = keys; this.name = name; }

    /** Loads this app's key from {@code dir}, or makes and saves one (RSA 2048, as adb's own). */
    public static KeyPair loadOrCreateKey(File dir) throws IOException {
        File privateFile = new File(dir, "adbkey"), publicFile = new File(dir, "adbkey.x509");
        try {
            KeyFactory factory = KeyFactory.getInstance("RSA");
            if (privateFile.isFile() && publicFile.isFile()) {
                return new KeyPair(
                        factory.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(publicFile.toPath()))),
                        factory.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privateFile.toPath()))));
            }
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
            write(privateFile, pair.getPrivate().getEncoded());
            write(publicFile, pair.getPublic().getEncoded());
            return pair;
        } catch (GeneralSecurityException error) { throw new IOException("RSA key", error); }
    }
    private static void write(File file, byte[] data) throws IOException {
        File temporary = new File(file.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(temporary)) { out.write(data); }
        if (!temporary.renameTo(file)) throw new IOException("Cannot save " + file);
    }

    /**
     * Connects to adbd on {@code port}, runs {@code command} through the "shell:" service and returns its output.
     * {@code approvalMs} is how long to wait for someone to press Allow on the TV when the key is new;
     * 0 never offers the key, so a background check cannot make the TV ask.
     */
    public String shell(String host, int port, String command, int approvalMs) throws IOException {
        try (Socket socket = new Socket()) {
            try { socket.connect(new InetSocketAddress(host, port), 3000); }
            catch (IOException error) { throw new Failure("adbd not reachable on port " + port + ": " + error, true, false); }
            socket.setSoTimeout(10_000);
            socket.setTcpNoDelay(true);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            send(out, A_CNXN, VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false, offeredKey = false;
            while (true) {
                Message message;
                try { message = read(in); }
                catch (SocketTimeoutException | EOFException closed) {
                    throw new Failure(offeredKey ? "Debugging was not allowed on the TV" : "adbd did not answer",
                            false, offeredKey);
                }
                if (message.command == A_CNXN) break;
                if (message.command == A_STLS) throw new Failure("adbd wants TLS (wireless debugging port)", false, false);
                if (message.command != A_AUTH || message.arg0 != AUTH_TOKEN) continue;
                if (!signed) {
                    signed = true;
                    send(out, A_AUTH, AUTH_SIGNATURE, 0, sign(message.data));
                } else if (approvalMs <= 0) {
                    throw new Failure("This key is not allowed on the TV", false, true);
                } else if (!offeredKey) {
                    offeredKey = true;
                    send(out, A_AUTH, AUTH_RSAPUBLICKEY, 0,
                            (publicKeyString() + "\0").getBytes(StandardCharsets.UTF_8));
                    socket.setSoTimeout(approvalMs);
                } else {
                    throw new Failure("The TV refused this key", false, true);
                }
            }
            socket.setSoTimeout(15_000);
            int local = 1, remote = 0;
            send(out, A_OPEN, local, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            while (true) {
                Message message = read(in);
                if (message.command == A_OKAY) remote = message.arg0;
                else if (message.command == A_WRTE) {
                    output.write(message.data);
                    remote = message.arg0;
                    send(out, A_OKAY, local, remote, new byte[0]);
                } else if (message.command == A_CLSE) {
                    if (remote != 0) send(out, A_CLSE, local, remote, new byte[0]);
                    return new String(output.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
    }

    /** adbd checks RSA_verify(NID_sha1, token): PKCS#1 v1.5 over the token as if it were a SHA-1 digest. */
    byte[] sign(byte[] token) {
        RSAPrivateKey key = (RSAPrivateKey) keys.getPrivate();
        int size = (key.getModulus().bitLength() + 7) / 8;
        byte[] block = new byte[size];
        int digest = size - token.length, info = digest - SHA1_DIGEST_INFO.length;
        block[1] = 0x01;
        for (int i = 2; i < info - 1; i++) block[i] = (byte) 0xff;
        System.arraycopy(SHA1_DIGEST_INFO, 0, block, info, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, block, digest, token.length);
        return unsigned(new BigInteger(1, block).modPow(key.getPrivateExponent(), key.getModulus()), size);
    }

    /** Android's adb public key: a little-endian mincrypt RSAPublicKey struct, base64, then a name. */
    String publicKeyString() {
        RSAPublicKey key = (RSAPublicKey) keys.getPublic();
        BigInteger n = key.getModulus();
        int words = n.bitLength() / 32;
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32)).mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(words * 32 * 2).mod(n);
        ByteBuffer buffer = ByteBuffer.allocate(4 + 4 + words * 4 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(words).putInt(n0inv.intValue());
        buffer.put(littleEndian(n, words * 4)).put(littleEndian(rr, words * 4));
        buffer.putInt(key.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(buffer.array()) + " " + name;
    }
    private static byte[] unsigned(BigInteger value, int size) {
        byte[] raw = value.toByteArray(), result = new byte[size];
        int copy = Math.min(raw.length, size);
        System.arraycopy(raw, raw.length - copy, result, size - copy, copy);
        return result;
    }
    private static byte[] littleEndian(BigInteger value, int size) {
        byte[] big = unsigned(value, size), little = new byte[size];
        for (int i = 0; i < size; i++) little[i] = big[size - 1 - i];
        return little;
    }

    static final class Message {
        int command, arg0, arg1;
        byte[] data;
    }
    static void send(OutputStream out, int command, int arg0, int arg1, byte[] data) throws IOException {
        int checksum = 0;
        for (byte b : data) checksum += b & 0xff;
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(checksum).putInt(~command);
        out.write(header.array());
        out.write(data);
        out.flush();
    }
    static Message read(InputStream in) throws IOException {
        byte[] raw = new byte[24];
        new DataInputStream(in).readFully(raw);
        ByteBuffer header = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        Message message = new Message();
        message.command = header.getInt();
        message.arg0 = header.getInt();
        message.arg1 = header.getInt();
        int length = header.getInt();
        header.getInt(); // checksum: not checked, as adbd itself skips it from protocol 0x01000001
        if (header.getInt() != ~message.command) throw new IOException("Bad ADB header");
        if (length < 0 || length > 1024 * 1024) throw new IOException("Bad ADB length " + length);
        message.data = new byte[length];
        new DataInputStream(in).readFully(message.data);
        return message;
    }
}
