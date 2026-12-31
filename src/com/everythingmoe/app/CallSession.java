package com.everythingmoe.app;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pInfo;
import android.os.Handler;
import android.os.Looper;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * One Wi-Fi Direct link to another phone: the encrypted socket, the handshake, chat
 * history, pending files and profile/block storage. No internet is used: the two phones
 * form a Wi-Fi Direct group and talk over its local TCP link.
 */
final class CallSession {

    static final int PORT = 8988;
    static final byte EVENT = 0;
    static final byte FILE = 70;
    static final byte PHOTO = 80;
    static final byte TEXT = 84;
    static final byte VOICE = 86;

    interface Listener {
        void onStatus(String text);
        void onConnectionChanged();
        void onVerify(String code);
        void onProfileChanged();
        void onChatChanged();
        void onIncoming(byte kind, byte[] payload);
        void onFrame(byte[] jpeg);
        void onCall(byte[] payload);
        void onScreenSent();
        void onClosed();
    }

    static final class Entry {
        long time;
        boolean out;
        byte kind;
        String text = "";
        String path = "";
        String name = "";
        String react = "";
    }

    static final class Pending {
        File file;
        byte kind;
        String name;
    }

    static final String CHAT_KEY_ALIAS = "em_call_history";
    private static final int MAX_FRAME = 1048576;
    private static final int CHUNK = 262144;

    private final Context app;
    /** The screen that shows this link, or the keep service when no screen is open. */
    private volatile Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final File dir;
    private final File voiceDir;
    private final File recvDir;
    private final File pendingDir;
    private final File sentDir;
    private final File recDir;
    private final Object wlock = new Object();
    private final Object logLock = new Object();
    private final LinkedBlockingQueue<Runnable> sendQueue = new LinkedBlockingQueue<Runnable>();
    private final LinkedBlockingQueue<Runnable> streamQueue = new LinkedBlockingQueue<Runnable>();
    private final Object videoLock = new Object();
    private byte[] pendingVideo;
    private final SecureRandom random = new SecureRandom();
    private final SimpleDateFormat shortDate = new SimpleDateFormat("d MMM", Locale.US);

    private volatile boolean running;
    private volatile boolean ok;
    private volatile boolean peerReady;
    private volatile boolean host;
    private volatile boolean creator;
    private volatile boolean screenInFlight;
    private volatile boolean verifyShown;
    private volatile boolean pairProofSent;
    private volatile boolean profileSent;
    private volatile boolean manualClose;
    private String verifyCode = "";
    private volatile long lastActive = System.currentTimeMillis();
    private volatile SecretKeySpec key;
    private volatile Socket sock;
    private volatile ServerSocket server;
    private DataOutputStream os;
    private long sent;
    private long got;
    private byte[] sid;
    private String connAddr = "";
    private byte[] avatarCache;
    private long avatarStamp = -1L;

    private String peerId = "";
    private String peerName = "Friend";
    private String peerBio = "";
    private byte[] peerPhoto;

    private byte inKind;
    private String inName = "";
    private File part;
    private OutputStream sink;
    private MessageDigest hash;
    private long got2;
    private long receiveBegan;
    private long tick;

    CallSession(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        this.prefs = app.getSharedPreferences("call_prefs", Context.MODE_PRIVATE);
        String legacyName = prefs.getString("name", "");
        if (legacyName != null && legacyName.trim().length() > 0
                && Profiles.DEFAULT_NAME.equals(Profiles.name(app))
                && !Profiles.customName(app) && !Profiles.googleConnected(app)) {
            Profiles.setName(app, legacyName);
            prefs.edit().remove("name").apply();
        }
        dir = new File(app.getFilesDir(), "call");
        voiceDir = new File(dir, "voice");
        recvDir = new File(dir, "recv");
        pendingDir = new File(dir, "pending");
        sentDir = new File(dir, "sent");
        recDir = new File(dir, "recordings");
        voiceDir.mkdirs();
        recvDir.mkdirs();
        pendingDir.mkdirs();
        sentDir.mkdirs();
        recDir.mkdirs();
        Bg.thread(new Runnable() {
            @Override
            public void run() {
                drain(sendQueue);
            }
        }, "call-send").start();
        Bg.thread(new Runnable() {
            @Override
            public void run() {
                drain(streamQueue);
            }
        }, "call-file").start();
        Bg.thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    byte[] next;
                    synchronized (videoLock) {
                        while (pendingVideo == null) {
                            try {
                                videoLock.wait();
                            } catch (InterruptedException stop) {
                                return;
                            }
                        }
                        next = pendingVideo;
                        pendingVideo = null;
                    }
                    if (!ok) {
                        continue;
                    }
                    try {
                        put((byte) 75, next, next.length);
                    } catch (Exception e) {
                        status("Send failed. Reconnect and try again.");
                    }
                }
            }
        }, "call-video").start();
    }

    private void drain(LinkedBlockingQueue<Runnable> queue) {
        while (true) {
            try {
                Runnable task = queue.take();
                try {
                    task.run();
                } catch (Throwable bad) {
                    status("Task failed. Reconnect and try again.");
                }
            } catch (InterruptedException stop) {
                return;
            }
        }
    }

    /** Moves the events to the new owner without touching the socket or the chat. */
    void setListener(Listener listener) {
        if (listener != null) {
            this.listener = listener;
        }
    }

    boolean manualClose() {
        return manualClose;
    }

    /** Disconnect asked by the user or by the timer: no auto reconnect after this. */
    void closeManually() {
        manualClose = true;
        close();
    }

    boolean running() {
        return running;
    }

    boolean connected() {
        return ok;
    }

    boolean ready() {
        return ok && peerReady;
    }

    boolean isHost() {
        return host;
    }

    boolean creator() {
        return creator;
    }

    String peerId() {
        return peerId;
    }

    String peerName() {
        return peerName;
    }

    String peerBio() {
        return peerBio;
    }

    byte[] peerPhoto() {
        return peerPhoto;
    }

    void setConnAddr(String address) {
        connAddr = address == null ? "" : address;
        if (connAddr.length() > 0) {
            prefs.edit().putString("last_addr", connAddr).apply();
        }
    }

    String lastPeerId() {
        return prefs.getString("last_peer", "");
    }

    String lastPeerAddress() {
        String value = prefs.getString("last_addr", "");
        if (value == null || value.length() == 0) {
            String id = lastPeerId();
            if (id.length() > 0) {
                value = savedAddress(id);
            }
        }
        return value == null ? "" : value;
    }

    String myId() {
        String id = prefs.getString("my_id", "");
        if (id == null || id.length() == 0) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString("my_id", id).apply();
        }
        return id;
    }

    boolean autoReconnect() {
        return prefs.getBoolean("auto_reconnect", true);
    }

    void setAutoReconnect(boolean on) {
        prefs.edit().putBoolean("auto_reconnect", on).apply();
        backupSoon();
    }

    int timeoutMinutes() {
        return prefs.getInt("idle_timeout", 0);
    }

    String timeoutLabel() {
        int minutes = timeoutMinutes();
        if (minutes <= 0) {
            return "Off";
        }
        return minutes + " min";
    }

    void setTimeoutMinutes(int minutes) {
        prefs.edit().putInt("idle_timeout", Math.max(0, minutes)).apply();
        backupSoon();
    }

    boolean chatHead() {
        return prefs.getBoolean("chat_head", true);
    }

    void setChatHead(boolean on) {
        prefs.edit().putBoolean("chat_head", on).apply();
        backupSoon();
    }

    /** Short text for a message notification. */
    static String preview(byte kind, byte[] payload) {
        if (payload == null) {
            return "New message";
        }
        if (kind == TEXT) {
            String value = str(payload).replace('\n', ' ').trim();
            if (value.length() > 80) {
                value = value.substring(0, 80) + "\u2026";
            }
            return value.length() == 0 ? "New message" : value;
        }
        if (kind == PHOTO) {
            return "Photo";
        }
        if (kind == VOICE) {
            return "Voice message";
        }
        String value = str(payload);
        int cut = value.indexOf('\n');
        String name = cut >= 0 ? value.substring(cut + 1) : new File(value).getName();
        if (name.length() == 0) {
            name = "file";
        }
        return "File: " + name;
    }

    String connAddr() {
        return connAddr;
    }

    File dir() {
        return dir;
    }

    File voiceDir() {
        return voiceDir;
    }

    File recordingsDir() {
        return recDir;
    }

    SharedPreferences prefs() {
        return prefs;
    }

    String pref(String key, String fallback) {
        return prefs.getString(key, fallback);
    }

    /** Starts the socket and handshake for a formed Wi-Fi Direct group. */
    void start(final WifiP2pInfo info) {
        synchronized (this) {
            if (running) {
                return;
            }
            running = true;
            host = info.isGroupOwner;
            ok = false;
            peerReady = false;
            creator = false;
            screenInFlight = false;
            verifyShown = false;
            pairProofSent = false;
            profileSent = false;
            manualClose = false;
            verifyCode = "";
            lastActive = System.currentTimeMillis();
            key = null;
            sent = 0;
            got = 0;
            peerId = "";
            peerName = "Friend";
            peerBio = "";
            peerPhoto = null;
            synchronized (videoLock) {
                pendingVideo = null;
            }
            closeSockets();
            status("Securing connection...");
            Bg.start(new Runnable() {
                @Override
                public void run() {
                    network(info);
                }
            });
        }
    }

    private void closeSockets() {
        Socket s = sock;
        sock = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException e) {
                // Already closed.
            }
        }
        ServerSocket ss = server;
        server = null;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException e) {
                // Already closed.
            }
        }
        synchronized (wlock) {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException e) {
                    // Already closed.
                }
                os = null;
            }
        }
    }

    private void network(WifiP2pInfo info) {
        try {
            if (!host) {
                IOException last = null;
                for (int attempt = 0; attempt < 16 && running; attempt++) {
                    Socket attemptSocket = new Socket();
                    try {
                        attemptSocket.connect(new InetSocketAddress(info.groupOwnerAddress, PORT), 2000);
                        attemptSocket.setTcpNoDelay(true);
                        attemptSocket.setSendBufferSize(1048576);
                        attemptSocket.setReceiveBufferSize(1048576);
                        sock = attemptSocket;
                        last = null;
                        break;
                    } catch (IOException e) {
                        last = e;
                        try {
                            attemptSocket.close();
                        } catch (IOException closeError) {
                            // The connection attempt has already failed.
                        }
                        if (attempt >= 15) {
                            throw e;
                        }
                        try {
                            Thread.sleep(1000L);
                        } catch (InterruptedException waited) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Stopped");
                        }
                    }
                }
                if (sock == null) {
                    throw last == null ? new IOException("Could not connect") : last;
                }
            } else {
                ServerSocket listen = new ServerSocket();
                listen.setReuseAddress(true);
                listen.setReceiveBufferSize(1048576);
                listen.bind(new InetSocketAddress(PORT));
                server = listen;
                Socket accepted = listen.accept();
                server = null;
                try {
                    listen.close();
                } catch (IOException e) {
                    // The listening socket is done.
                }
                accepted.setTcpNoDelay(true);
                accepted.setSendBufferSize(1048576);
                accepted.setReceiveBufferSize(1048576);
                sock = accepted;
            }

            DataOutputStream outStream = new DataOutputStream(
                    new BufferedOutputStream(sock.getOutputStream(), 262144));
            DataInputStream inStream = new DataInputStream(
                    new BufferedInputStream(sock.getInputStream(), 262144));
            synchronized (wlock) {
                os = outStream;
            }

            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair pair = generator.generateKeyPair();
            byte[] mine = pair.getPublic().getEncoded();
            outStream.writeInt(mine.length);
            outStream.write(mine);
            outStream.flush();
            int length = inStream.readInt();
            if (length < 1 || length > 200) {
                throw new IOException("bad key");
            }
            byte[] theirs = new byte[length];
            inStream.readFully(theirs);
            KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
            agreement.init(pair.getPrivate());
            agreement.doPhase(KeyFactory.getInstance("EC").generatePublic(
                    new X509EncodedKeySpec(theirs)), true);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            key = new SecretKeySpec(digest.digest(agreement.generateSecret()), "AES");
            digest.reset();
            digest.update(host ? mine : theirs);
            digest.update(host ? theirs : mine);
            byte[] session = digest.digest();
            sid = session;
            verifyCode = String.format(Locale.US, "%02X%02X %02X%02X %02X%02X",
                    session[0], session[1], session[2], session[3], session[4], session[5]);
            verifyShown = false;
            pairProofSent = false;
            profileSent = false;
            lastActive = System.currentTimeMillis();
            sendProfile();
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!ok) {
                        showVerifyIfNeeded();
                    }
                }
            }, 2500L);

            while (running) {
                int total = inStream.readInt();
                if (total < 28 || total > MAX_FRAME) {
                    throw new IOException("bad size");
                }
                byte[] iv = new byte[12];
                inStream.readFully(iv);
                byte[] body = new byte[total - 12];
                inStream.readFully(body);
                long seq = got++;
                byte[] plain = crypt(Cipher.DECRYPT_MODE, iv, body, !host, seq);
                byte type = plain[0];
                byte[] data = Arrays.copyOfRange(plain, 1, plain.length);
                handle(type, data);
            }
        } catch (Exception e) {
            if (running) {
                status("Connection lost. Tap Disconnect, then Find.");
                close();
            }
        }
    }

    private void handle(byte type, byte[] data) throws Exception {
        if (type == 87 && sid != null) {
            byte[] proofData = Arrays.copyOf(sid, sid.length + 1);
            proofData[sid.length] = (byte) (host ? 0 : 1);
            creator = CallOwner.check(proofData, data);
            main.post(new Runnable() {
                @Override
                public void run() {
                    listener.onConnectionChanged();
                }
            });
        } else if (type == 73) {
            peerProfile(data);
        } else if (type == 88) {
            if (!ok && sid != null && peerId.length() > 0) {
                String secret = pairSecret(peerId);
                String token = str(data);
                if (secret.length() > 0 && token.length() > 0) {
                    try {
                        String expected = pairToken(secret, sid);
                        if (MessageDigest.isEqual(utf(expected), utf(token))) {
                            autoVerify();
                        }
                    } catch (Exception e) {
                        // A damaged proof leaves the code check as the fallback.
                    }
                }
            }
        } else if (type == 82) {
            peerReady = true;
            main.post(new Runnable() {
                @Override
                public void run() {
                    listener.onConnectionChanged();
                }
            });
        } else if (type == 75) {
            if (ok) {
                lastActive = System.currentTimeMillis();
                listener.onCall(data);
            }
        } else if (type == 83) {
            if (ok) {
                final byte[] frame = data;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onFrame(frame);
                    }
                });
            }
        } else if (ok) {
            if (type == 66 || type == 67 || type == 69) {
                receiveFile(type, data);
            } else if (type == TEXT) {
                appendLog(TEXT, data, false);
            }
        }
    }

    private byte[] crypt(int mode, byte[] iv, byte[] input, boolean senderHost, long seq)
            throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(utf(senderHost + ":" + seq));
        return cipher.doFinal(input);
    }

    private void put(byte type, byte[] data, int length) throws Exception {
        synchronized (wlock) {
            DataOutputStream out = os;
            if (out == null || key == null) {
                throw new IOException("closed");
            }
            byte[] plain = new byte[length + 1];
            plain[0] = type;
            System.arraycopy(data, 0, plain, 1, length);
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            long seq = sent++;
            byte[] cipherBytes = crypt(Cipher.ENCRYPT_MODE, iv, plain, host, seq);
            out.writeInt(cipherBytes.length + 12);
            out.write(iv);
            out.write(cipherBytes);
            out.flush();
        }
    }

    private void sendSmall(final byte type, final byte[] data, final Runnable after) {
        if (!running || key == null) {
            return;
        }
        sendQueue.offer(new Runnable() {
            @Override
            public void run() {
                try {
                    put(type, data, data.length);
                    if (after != null) {
                        after.run();
                    }
                } catch (Exception e) {
                    if (type == 83) {
                        screenInFlight = false;
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onScreenSent();
                            }
                        });
                    }
                    status("Send failed. Reconnect and try again.");
                }
            }
        });
    }

    /** The other phone could not prove a saved pairing key: show the code check. */
    private void showVerifyIfNeeded() {
        if (!running || ok || verifyShown || verifyCode.length() == 0) {
            return;
        }
        verifyShown = true;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (running && !ok) {
                    listener.onVerify(verifyCode);
                }
            }
        });
    }

    private String pairSecret(String rawId) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0) {
            return "";
        }
        String sealed = prefs.getString("pk_" + id, "");
        if (sealed == null || sealed.length() == 0) {
            return "";
        }
        try {
            return CallBackup.unsealText(app, sealed);
        } catch (Exception e) {
            return "";
        }
    }

    private void storePairSecret(String rawId, String secret) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0 || secret == null || secret.length() == 0) {
            return;
        }
        try {
            prefs.edit().putString("pk_" + id, CallBackup.sealText(app, secret)).apply();
            backupSoon();
        } catch (Exception e) {
            // Without a stored key the six-byte code check keeps working.
        }
    }

    private static String pairToken(String secret, byte[] sessionId) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(utf(secret), "HmacSHA256"));
        return Base64.encodeToString(mac.doFinal(
                utf("pair:" + Base64.encodeToString(sessionId, Base64.NO_WRAP))), Base64.NO_WRAP);
    }

    private String newPairSecret() {
        if (sid == null) {
            return "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.encodeToString(digest.digest(
                    utf("EverythingMoePair:" + Base64.encodeToString(sid, Base64.NO_WRAP))),
                    Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private void sendPairProof() {
        if (pairProofSent || sid == null || peerId.length() == 0) {
            return;
        }
        String secret = pairSecret(peerId);
        if (secret.length() == 0) {
            return;
        }
        try {
            pairProofSent = true;
            sendSmall((byte) 88, utf(pairToken(secret, sid)), null);
        } catch (Exception e) {
            pairProofSent = false;
        }
    }

    /** A trusted phone proved its saved key for this session: finish without the code popup. */
    private void autoVerify() {
        if (ok || !running || key == null) {
            return;
        }
        ok = true;
        lastActive = System.currentTimeMillis();
        if (!profileSent) {
            sendProfile();
        }
        proveOwner();
        sendSmall((byte) 82, new byte[0], null);
        status("Reconnected securely. No internet is used.");
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onConnectionChanged();
            }
        });
    }

    /** Sends the answer to the six-byte code check. */
    void verify(boolean same) {
        if (!same || key == null) {
            close();
            return;
        }
        ok = true;
        lastActive = System.currentTimeMillis();
        if (peerId.length() > 0) {
            String fresh = newPairSecret();
            if (fresh.length() > 0) {
                storePairSecret(peerId, fresh);
                pairProofSent = false;
            }
        }
        if (!profileSent) {
            sendProfile();
        }
        sendPairProof();
        proveOwner();
        sendSmall((byte) 82, new byte[0], null);
        status("Connected and encrypted. No internet is used.");
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onConnectionChanged();
            }
        });
    }

    private void proveOwner() {
        if (sid == null) {
            return;
        }
        byte[] proofData = Arrays.copyOf(sid, sid.length + 1);
        proofData[sid.length] = (byte) (host ? 1 : 0);
        byte[] proof = CallOwner.prove(proofData);
        if (proof != null) {
            sendSmall((byte) 87, proof, null);
        }
    }

    /** Sends a text message; the peer must be connected and ready. */
    void sendText(final String text) {
        if (!ready()) {
            status("Not connected yet.");
            return;
        }
        lastActive = System.currentTimeMillis();
        final byte[] data = utf(text);
        sendQueue.offer(new Runnable() {
            @Override
            public void run() {
                try {
                    put(TEXT, data, data.length);
                    appendLog(TEXT, data, true);
                } catch (Exception e) {
                    status("Send failed. Reconnect and try again.");
                }
            }
        });
    }

    /** Sends a call signal or media frame inside the call channel (type 75). */
    void sendCall(byte control, byte[] data) {
        byte[] payload = new byte[data.length + 1];
        payload[0] = control;
        System.arraycopy(data, 0, payload, 1, data.length);
        lastActive = System.currentTimeMillis();
        sendSmall((byte) 75, payload, null);
    }

    /**
     * Sends one camera frame. The newest frame replaces any frame still waiting, and the
     * sender thread never waits for a frame callback, so video cannot stop on a lost flag.
     * A frame that would not fit the receiver limit is dropped instead of closing the link.
     */
    void sendVideo(byte[] jpeg) {
        if (!ok || jpeg == null || jpeg.length == 0 || jpeg.length > MAX_FRAME - 64) {
            return;
        }
        lastActive = System.currentTimeMillis();
        byte[] payload = new byte[jpeg.length + 1];
        payload[0] = 'V';
        System.arraycopy(jpeg, 0, payload, 1, jpeg.length);
        synchronized (videoLock) {
            pendingVideo = payload;
            videoLock.notifyAll();
        }
    }

    /** Queues one screen frame. An empty array tells the other phone to close the viewer. */
    boolean sendScreen(byte[] jpeg) {
        if (!ok) {
            return false;
        }
        if (jpeg.length == 0) {
            screenInFlight = false;
        } else {
            if (screenInFlight) {
                return false;
            }
            screenInFlight = true;
        }
        sendSmall((byte) 83, jpeg, new Runnable() {
            @Override
            public void run() {
                screenInFlight = false;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onScreenSent();
                    }
                });
            }
        });
        return true;
    }

    void sendProfile() {
        try {
            String id = prefs.getString("my_id", null);
            if (id == null || id.length() == 0) {
                id = UUID.randomUUID().toString();
                prefs.edit().putString("my_id", id).apply();
            }
            JSONObject json = new JSONObject();
            json.put("id", id);
            json.put("name", myName());
            json.put("bio", myBio());
            byte[] photo = myPhoto();
            if (photo != null && photo.length > 0) {
                json.put("photo", Base64.encodeToString(photo, Base64.NO_WRAP));
            }
            profileSent = true;
            sendSmall((byte) 73, utf(json.toString()), null);
        } catch (Exception e) {
            // A profile that cannot be built is sent again after the next save.
        }
    }

    private void peerProfile(byte[] data) {
        try {
            if (data.length > 60000) {
                return;
            }
            JSONObject json = new JSONObject(str(data));
            final String id = CallUtil.safeId(json.optString("id", ""));
            if (id.length() == 0) {
                return;
            }
            peerId = id;
            if (ok && pairSecret(peerId).length() == 0) {
                String fresh = newPairSecret();
                if (fresh.length() > 0) {
                    storePairSecret(peerId, fresh);
                    pairProofSent = false;
                    sendPairProof();
                }
            }
            peerName = json.optString("name", "Friend");
            if (peerName.length() == 0) {
                peerName = "Friend";
            }
            peerBio = json.optString("bio", "");
            String encoded = json.optString("photo", "");
            peerPhoto = encoded.length() > 0 ? Base64.decode(encoded, Base64.DEFAULT) : null;
            SharedPreferences.Editor editor = prefs.edit();
            if (connAddr != null && connAddr.length() > 0) {
                String keyName = CallUtil.addressKey(connAddr);
                editor.putString("p_" + keyName, peerName);
            }
            editor.putString("hn_" + id, peerName);
            editor.putString("last_peer", id);
            if (connAddr != null && connAddr.length() > 0) {
                editor.putString("ha_" + id, connAddr);
                editor.putString("last_addr", connAddr);
            }
            editor.apply();
            File peerPicture = new File(dir, "hp_" + id);
            if (peerPhoto != null && peerPhoto.length > 0) {
                writeFile(peerPicture, peerPhoto);
            } else if (peerPicture.exists()) {
                peerPicture.delete();
            }
            if (blocked().contains(id)) {
                status("This person is blocked.");
                close();
                return;
            }
            main.post(new Runnable() {
                @Override
                public void run() {
                    listener.onProfileChanged();
                    if (!ok && running) {
                        final String pairId = id;
                        if (pairSecret(pairId).length() > 0) {
                            sendPairProof();
                            main.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (!ok) {
                                        showVerifyIfNeeded();
                                    }
                                }
                            }, 2500L);
                        } else {
                            showVerifyIfNeeded();
                        }
                    }
                }
            });
        } catch (Exception e) {
            // A damaged profile does not break the connection.
        }
    }

    String myName() {
        String value = Profiles.name(app);
        return value == null || value.length() == 0 ? Profiles.DEFAULT_NAME : value;
    }

    String myBio() {
        String value = prefs.getString("bio", "");
        return value == null ? "" : value;
    }

    void setProfile(String name, String bio) {
        String cleanName = name == null ? "" : name.trim();
        String cleanBio = bio == null ? "" : bio.trim();
        if (cleanName.length() > 40) {
            cleanName = cleanName.substring(0, 40);
        }
        if (cleanBio.length() > 120) {
            cleanBio = cleanBio.substring(0, 120);
        }
        String current = Profiles.name(app);
        if (cleanName.length() == 0) {
            if (Profiles.customName(app)) {
                Profiles.setName(app, "");
            }
        } else if (!cleanName.equals(current)) {
            Profiles.setName(app, cleanName);
        }
        prefs.edit().putString("bio", cleanBio).remove("name").apply();
        backupSoon();
        if (connected()) {
            sendProfile();
        }
    }

    /** The app profile picture, scaled to the small square the offline profile sends. */
    byte[] myPhoto() {
        File file = Profiles.photoFile(app);
        if (!file.isFile() || file.length() <= 0) {
            avatarCache = null;
            avatarStamp = -1L;
            return null;
        }
        long stamp = file.lastModified() ^ (file.length() << 1);
        byte[] cached = avatarCache;
        if (cached != null && avatarStamp == stamp) {
            return cached;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            int shortest = Math.min(bounds.outWidth, bounds.outHeight);
            while (shortest / sample > 320) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) {
                return null;
            }
            int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
            if (side <= 0) {
                return null;
            }
            Bitmap square = Bitmap.createBitmap(bitmap,
                    (bitmap.getWidth() - side) / 2, (bitmap.getHeight() - side) / 2, side, side);
            Bitmap small = Bitmap.createScaledBitmap(square, 160, 160, true);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            small.compress(Bitmap.CompressFormat.JPEG, 80, out);
            byte[] data = out.toByteArray();
            avatarCache = data;
            avatarStamp = stamp;
            return data;
        } catch (Exception e) {
            return null;
        }
    }

    /** The app profile changed while this screen was open: tell the connected phone. */
    void syncProfileFromApp() {
        avatarCache = null;
        avatarStamp = -1L;
        if (connected()) {
            sendProfile();
        }
    }

    private void backupSoon() {
        Sync.autosave(app);
        DriveSync.autosave(app);
    }

    /** Saves a chat attachment: local copy first when ready, otherwise the pending queue. */
    void deliver(final byte kind, final String rawName, final Uri uri) {
        final String name = CallUtil.safeName(rawName, kind == PHOTO ? "photo.jpg" : "file");
        if (!ready()) {
            Bg.start(new Runnable() {
                @Override
                public void run() {
                    File target = new File(pendingDir, System.currentTimeMillis() + "_" + (char) kind + "_" + name);
                    try {
                        copyUri(uri, target);
                        status("Saved offline. It sends when both phones connect.");
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onChatChanged();
                            }
                        });
                    } catch (Exception e) {
                        target.delete();
                        status("Could not save it. Check free storage.");
                    }
                }
            });
            return;
        }
        streamQueue.offer(new Runnable() {
            @Override
            public void run() {
                File local = null;
                try {
                    if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                        File file = new File(uri.getPath());
                        if (isInside(dir, file)) {
                            local = file;
                        }
                    }
                    if (local == null) {
                        local = CallUtil.unique(sentDir, name);
                        copyUri(uri, local);
                    }
                    stream(kind, name, local);
                } catch (Exception e) {
                    status("Could not send that file.");
                }
            }
        });
    }

    private void stream(byte kind, String name, File source) {
        long total = source.length();
        long done = 0;
        long start = System.currentTimeMillis();
        try {
            byte[] nameBytes = utf(name);
            byte[] header = new byte[1 + nameBytes.length];
            header[0] = kind;
            System.arraycopy(nameBytes, 0, header, 1, nameBytes.length);
            put((byte) 66, header, header.length);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[CHUNK];
            InputStream input = new FileInputStream(source);
            while (true) {
                int read = input.read(buffer);
                if (read <= 0) {
                    break;
                }
                put((byte) 67, buffer, read);
                digest.update(buffer, 0, read);
                done += read;
                progress("Sending", done, total, start, false);
            }
            input.close();
            byte[] hashBytes = digest.digest();
            put((byte) 69, hashBytes, hashBytes.length);
            progress("Sent", done, total, start, true);
            appendLog(kind, utf(source.getAbsolutePath() + "\n" + name), true);
        } catch (Exception e) {
            status("Send failed. Reconnect and try again.");
        }
    }

    private void progress(String label, long done, long total, long start, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - tick < 150L) {
            return;
        }
        tick = now;
        StringBuilder text = new StringBuilder(label).append(' ');
        if (total > 0) {
            text.append((100 * done) / total).append("% \u00b7 ");
        }
        text.append(String.format(Locale.US, "%.1f", done / 1048576.0)).append(" MB");
        if (total > 0) {
            text.append(String.format(Locale.US, " / %.1f", total / 1048576.0));
        }
        text.append(String.format(Locale.US, " \u00b7 %.1f MB/s",
                (done / 1048.576) / Math.max(1L, now - start)));
        status(text.toString());
    }

    private synchronized void receiveFile(byte type, byte[] data) throws Exception {
        if (type == 66) {
            dropPartial();
            if (data.length < 2) {
                return;
            }
            inKind = data[0];
            inName = CallUtil.safeName(str(Arrays.copyOfRange(data, 1, data.length)), "file");
            part = new File(recvDir, System.currentTimeMillis() + ".part");
            sink = new FileOutputStream(part);
            hash = MessageDigest.getInstance("SHA-256");
            got2 = 0;
            receiveBegan = System.currentTimeMillis();
        } else if (sink != null) {
            if (type == 67) {
                sink.write(data);
                hash.update(data);
                got2 += data.length;
                progress("Receiving", got2, 0, receiveBegan, false);
            } else {
                sink.close();
                sink = null;
                if (MessageDigest.isEqual(hash.digest(), data)) {
                    progress("Received", got2, 0, receiveBegan, true);
                    File target = new File(recvDir, System.currentTimeMillis() + "_" + inName);
                    if (part.renameTo(target)) {
                        appendLog(inKind, utf(target.getAbsolutePath() + "\n" + inName), false);
                    }
                    part = null;
                } else {
                    part.delete();
                    part = null;
                    status("File was damaged. Send it again.");
                }
            }
        }
    }

    private void dropPartial() {
        if (sink != null) {
            try {
                sink.close();
            } catch (IOException e) {
                // The partial file is deleted below.
            }
            sink = null;
        }
        if (part != null) {
            part.delete();
            part = null;
        }
    }

    private String seal(String text) throws Exception {
        return CallBackup.sealText(app, text);
    }

    private String unseal(String text) throws Exception {
        return CallBackup.unsealText(app, text);
    }

    private void appendLog(byte kind, byte[] payload, boolean out) {
        String id = CallUtil.safeId(peerId);
        if (id.length() == 0) {
            return;
        }
        String content;
        if (kind == EVENT || kind == TEXT) {
            content = Base64.encodeToString(utf(str(payload)), Base64.NO_WRAP);
        } else {
            String[] split = str(payload).split("\n", 2);
            String path = split[0];
            String name = split.length > 1 ? split[1] : new File(path).getName();
            content = Base64.encodeToString(utf(path + "\n" + name), Base64.NO_WRAP);
        }
        long time = System.currentTimeMillis();
        lastActive = time;
        synchronized (logLock) {
            try {
                FileWriter writer = new FileWriter(new File(dir, "chat_" + id), true);
                writer.write(seal(time + "\t" + (out ? "1" : "0") + "\t" + kind + "\t" + content) + "\n");
                writer.close();
            } catch (Exception e) {
                status("Could not save chat history.");
            }
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putString("hn_" + id, peerName.length() > 0 ? peerName : "Friend");
        if (connAddr != null && connAddr.length() > 0) {
            editor.putString("ha_" + id, connAddr);
        }
        editor.apply();
        if (peerPhoto != null && peerPhoto.length > 0) {
            writeFile(new File(dir, "hp_" + id), peerPhoto);
        }
        backupSoon();
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!out && kind != EVENT) {
                    listener.onIncoming(kind, payload);
                }
                listener.onChatChanged();
            }
        });
    }

    void addCallEvent(String text) {
        if (CallUtil.safeId(peerId).length() == 0) {
            return;
        }
        appendLog(EVENT, utf(text), false);
    }

    List<Entry> entries(String rawId) {
        String id = CallUtil.safeId(rawId);
        List<Entry> result = new ArrayList<Entry>();
        if (id.length() == 0) {
            return result;
        }
        synchronized (logLock) {
            File file = new File(dir, "chat_" + id);
            if (!file.exists()) {
                return result;
            }
            try {
                java.io.BufferedReader reader = new java.io.BufferedReader(new FileReader(file));
                String line;
                while ((line = reader.readLine()) != null) {
                    try {
                        String[] parts = unseal(line).split("\t", 4);
                        if (parts.length != 4) {
                            continue;
                        }
                        Entry entry = new Entry();
                        entry.time = Long.parseLong(parts[0]);
                        entry.out = "1".equals(parts[1]);
                        entry.kind = Byte.parseByte(parts[2]);
                        byte[] body = Base64.decode(parts[3], Base64.NO_WRAP);
                        if (entry.kind == EVENT || entry.kind == TEXT) {
                            entry.text = str(body);
                        } else {
                            String[] split = str(body).split("\n", 2);
                            entry.path = split[0];
                            entry.name = split.length > 1 ? split[1] : new File(entry.path).getName();
                        }
                        entry.react = reactions(id).get(entry.time);
                        if (entry.react == null) {
                            entry.react = "";
                        }
                        result.add(entry);
                    } catch (Exception e) {
                        // One damaged history line is skipped.
                    }
                }
                reader.close();
            } catch (Exception e) {
                // No readable history for this peer.
            }
        }
        return result;
    }

    /** Reactions of one chat: message time to emoji. */
    private java.util.Map<Long, String> reactions(String id) {
        java.util.Map<Long, String> map = new java.util.HashMap<Long, String>();
        String raw = prefs.getString("rx_" + id, "");
        if (raw == null || raw.length() == 0) {
            return map;
        }
        for (String part : raw.split("\n")) {
            int dot = part.indexOf(':');
            if (dot <= 0 || dot + 1 >= part.length()) {
                continue;
            }
            try {
                map.put(Long.parseLong(part.substring(0, dot)), part.substring(dot + 1));
            } catch (NumberFormatException e) {
                // One damaged reaction is skipped.
            }
        }
        return map;
    }

    /** Sets or clears an emoji reaction on one message of a chat. */
    void reactEntry(String rawId, int index, String emoji) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0) {
            return;
        }
        List<Entry> list = entries(id);
        if (index < 0 || index >= list.size()) {
            return;
        }
        long time = list.get(index).time;
        java.util.Map<Long, String> map = reactions(id);
        if (emoji == null || emoji.length() == 0) {
            map.remove(time);
        } else {
            map.put(time, emoji);
        }
        StringBuilder out = new StringBuilder();
        for (java.util.Map.Entry<Long, String> item : map.entrySet()) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(item.getKey()).append(':').append(item.getValue());
        }
        prefs.edit().putString("rx_" + id, out.toString()).apply();
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onChatChanged();
            }
        });
    }

    /** Deletes one message (not an event line) from the chat file of rawId. */
    void deleteEntry(String rawId, int index) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0) {
            return;
        }
        long removedAt = -1L;
        synchronized (logLock) {
            File file = new File(dir, "chat_" + id);
            if (!file.exists()) {
                return;
            }
            List<String> keep = new ArrayList<String>();
            int at = 0;
            try {
                java.io.BufferedReader reader = new java.io.BufferedReader(new FileReader(file));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (at == index) {
                        try {
                            String[] parts = unseal(line).split("\t", 4);
                            if (parts.length == 4) {
                                removedAt = Long.parseLong(parts[0]);
                            }
                        } catch (Exception e) {
                            removedAt = -1L;
                        }
                    }
                    if (at != index) {
                        keep.add(line);
                    }
                    at++;
                }
                reader.close();
                FileWriter writer = new FileWriter(file, false);
                try {
                    for (String kept : keep) {
                        writer.write(kept);
                        writer.write("\n");
                    }
                } finally {
                    writer.close();
                }
            } catch (Exception e) {
                status("Could not change chat history.");
                return;
            }
        }
        if (removedAt > 0) {
            java.util.Map<Long, String> map = reactions(id);
            if (map.remove(removedAt) != null) {
                StringBuilder out = new StringBuilder();
                for (java.util.Map.Entry<Long, String> item : map.entrySet()) {
                    if (out.length() > 0) {
                        out.append('\n');
                    }
                    out.append(item.getKey()).append(':').append(item.getValue());
                }
                prefs.edit().putString("rx_" + id, out.toString()).apply();
            }
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onChatChanged();
            }
        });
    }

    /** Id of the chat file that changed last, for the chat head when no chat is open. */
    String recentChatId() {
        String best = "";
        long stamp = -1L;
        for (String id : chatIds()) {
            long time = new File(dir, "chat_" + id).lastModified();
            if (time > stamp) {
                stamp = time;
                best = id;
            }
        }
        return best;
    }

    Set<String> chatIds() {
        Set<String> ids = new HashSet<String>();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith("hn_")) {
                ids.add(key.substring(3));
            }
        }
        return ids;
    }

    String displayName(String rawId) {
        String id = CallUtil.safeId(rawId);
        String name = prefs.getString("hn_" + id, "");
        return name == null || name.length() == 0 ? "Float User" : name;
    }

    String savedAddress(String rawId) {
        String id = CallUtil.safeId(rawId);
        String address = prefs.getString("ha_" + id, "");
        return address == null || address.length() == 0 ? null : address;
    }

    String knownByAddress(String address) {
        String key = CallUtil.addressKey(address);
        for (String id : chatIds()) {
            String saved = savedAddress(id);
            if (saved != null && CallUtil.addressKey(saved).equals(key)) {
                return id;
            }
        }
        return null;
    }

    byte[] storedPhoto(String rawId) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0) {
            return null;
        }
        if (id.equals(peerId) && peerPhoto != null) {
            return peerPhoto;
        }
        return readBytes(new File(dir, "hp_" + id));
    }

    List<Pending> pending() {
        List<Pending> list = new ArrayList<Pending>();
        File[] files = pendingDir.listFiles();
        if (files == null) {
            return list;
        }
        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        for (File file : files) {
            String[] split = file.getName().split("_", 3);
            if (split.length != 3 || split[1].length() == 0) {
                continue;
            }
            Pending item = new Pending();
            item.file = file;
            item.kind = (byte) split[1].charAt(0);
            item.name = split[2];
            list.add(item);
        }
        return list;
    }

    void sendPending(final Pending item) {
        if (!ready()) {
            status("Not connected yet.");
            return;
        }
        streamQueue.offer(new Runnable() {
            @Override
            public void run() {
                File target = CallUtil.unique(sentDir, item.name);
                if (!item.file.renameTo(target)) {
                    try {
                        copyFile(item.file, target);
                        item.file.delete();
                    } catch (Exception e) {
                        status("Could not send the saved file.");
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                listener.onChatChanged();
                            }
                        });
                        return;
                    }
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onChatChanged();
                    }
                });
                stream(item.kind, item.name, target);
            }
        });
    }

    /** Deletes the chat history, peer picture and saved chat attachments for one phone. */
    void deleteChat(String rawId) {
        final String id = CallUtil.safeId(rawId);
        if (id.length() == 0) {
            return;
        }
        List<Entry> list = entries(id);
        for (Entry entry : list) {
            if (entry.kind == EVENT || entry.kind == TEXT || entry.path.length() == 0) {
                continue;
            }
            File file = new File(entry.path);
            if (isInside(dir, file) && !isInside(recDir, file)) {
                file.delete();
            }
        }
        new File(dir, "chat_" + id).delete();
        new File(dir, "hp_" + id).delete();
        String address = savedAddress(id);
        SharedPreferences.Editor editor = prefs.edit().remove("hn_" + id).remove("ha_" + id);
        if (address != null) {
            editor.remove("p_" + CallUtil.addressKey(address));
            if (address.equals(prefs.getString("last_addr", ""))) {
                editor.remove("last_addr");
            }
        }
        if (id.equals(prefs.getString("last_peer", ""))) {
            editor.remove("last_peer");
        }
        editor.apply();
        backupSoon();
        if (peerId.equals(id)) {
            peerId = "";
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onChatChanged();
            }
        });
    }

    Set<String> blocked() {
        return new HashSet<String>(prefs.getStringSet("blocked", new HashSet<String>()));
    }

    String blockedName(String id) {
        return prefs.getString("bn_" + id, "Float User");
    }

    void setBlocked(String id, String name, boolean block) {
        Set<String> set = blocked();
        if (block) {
            set.add(id);
        } else {
            set.remove(id);
        }
        prefs.edit().putStringSet("blocked", set)
                .putString("bn_" + id, name == null ? "Float User" : name).apply();
        backupSoon();
        if (block && id.equals(peerId)) {
            status("You blocked " + name + ".");
            close();
        }
    }

    /** Closes the socket and resets the connection state, telling the screen once. */
    void close() {
        boolean had;
        synchronized (this) {
            had = running || ok || sock != null || server != null;
            running = false;
            ok = false;
            creator = false;
            peerReady = false;
            screenInFlight = false;
            dropPartial();
            closeSockets();
            key = null;
            sent = 0;
            got = 0;
            sid = null;
            synchronized (videoLock) {
                pendingVideo = null;
            }
            peerPhoto = null;
            peerBio = "";
            peerId = "";
            verifyShown = false;
            pairProofSent = false;
            profileSent = false;
            verifyCode = "";
        }
        if (had) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    listener.onClosed();
                    listener.onConnectionChanged();
                }
            });
        }
    }

    private void status(final String text) {
        main.post(new Runnable() {
            @Override
            public void run() {
                listener.onStatus(text);
            }
        });
    }

    private void copyUri(Uri uri, File target) throws IOException {
        InputStream input = app.getContentResolver().openInputStream(uri);
        if (input == null) {
            throw new IOException("No input");
        }
        copyAndClose(input, target);
    }

    private void copyFile(File source, File target) throws IOException {
        copyAndClose(new FileInputStream(source), target);
    }

    private void copyAndClose(InputStream input, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        OutputStream output = new FileOutputStream(target);
        byte[] buffer = new byte[CHUNK];
        try {
            while (true) {
                int read = input.read(buffer);
                if (read <= 0) {
                    break;
                }
                output.write(buffer, 0, read);
            }
        } finally {
            try {
                input.close();
            } catch (IOException e) {
                // Input already spent.
            }
            output.close();
        }
    }

    private static boolean isInside(File folder, File file) {
        try {
            String base = folder.getCanonicalPath();
            String path = file.getCanonicalPath();
            return path.startsWith(base + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    private static void writeFile(File file, byte[] data) {
        if (data == null) {
            return;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            FileOutputStream output = new FileOutputStream(file);
            output.write(data);
            output.close();
        } catch (Exception e) {
            // The avatar or chat copy is fetched again when it is needed.
        }
    }

    private static byte[] readBytes(File file) {
        if (file == null || !file.exists() || file.length() <= 0) {
            return null;
        }
        try {
            byte[] data = new byte[(int) file.length()];
            DataInputStream input = new DataInputStream(new FileInputStream(file));
            input.readFully(data);
            input.close();
            return data;
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] utf(String value) {
        try {
            return value.getBytes("UTF-8");
        } catch (Exception e) {
            return new byte[0];
        }
    }

    static String str(byte[] data) {
        try {
            return new String(data, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** A day label used by the chat bubbles. */
    static String dayLabel(long time) {
        long now = System.currentTimeMillis();
        SimpleDateFormat format = new SimpleDateFormat(
                now - time < 86400000L ? "h:mm a" : "d MMM, h:mm a", Locale.US);
        return format.format(new Date(time));
    }

    /** The newest entry of a chat, used for the history preview row. */
    Entry lastEntry(String id) {
        List<Entry> list = entries(id);
        return list.isEmpty() ? null : list.get(list.size() - 1);
    }
}
