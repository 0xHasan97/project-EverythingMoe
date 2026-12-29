package com.everythingmoe.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Keeps the offline link alive while no call screen is open. The service owns the
 * CallSession after the screen closes or is swiped away, so new messages still show a
 * notification and a chat head. Tapping a head or notification opens that chat again.
 */
public class CallKeepService extends Service implements CallSession.Listener {

    static final String ACTION_CLOSE = "com.everythingmoe.app.call_link.CLOSE";
    private static final String CHANNEL = "call_keep";
    private static final int NOTIFY_ID = 13;
    private static final long RETRY_MS = 15000L;
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT
            | PendingIntent.FLAG_IMMUTABLE;

    private static CallKeepService current;
    private static CallSession pendingSession;
    private static CallActivity pendingActivity;
    private static Map<String, Integer> pendingHeads;

    private final Handler main = new Handler(Looper.getMainLooper());
    private CallSession session;
    private CallActivity activity;
    private CallHeads heads;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel channel;
    private boolean receiverOn;
    private boolean autoAttempting;
    private Runnable retry;
    private byte[] pendingCall;
    private long pendingCallAt;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (activity != null || session == null || session.manualClose()) {
                return;
            }
            if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
                requestInfo(session.lastPeerAddress());
            } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
                peersChanged();
            }
        }
    };

    // ------------------------------------------------------------ static entry points

    /** The session the service keeps, or null when nothing is kept. */
    static CallSession session() {
        if (current != null) {
            return current.session;
        }
        return pendingSession;
    }

    /**
     * The call screen takes the link back. If the service is not up yet, it starts
     * and binds the screen as soon as it runs.
     */
    static void attach(CallActivity screen, CallSession shared) {
        if (screen == null || shared == null) {
            return;
        }
        if (current != null) {
            current.bindActivity(screen, shared);
            return;
        }
        pendingActivity = screen;
        pendingSession = shared;
        launch(screen);
    }

    /** The call screen is closing; it no longer receives link events. */
    static void detach(CallActivity screen) {
        if (current != null && current.activity == screen) {
            current.activity = null;
        }
        if (pendingActivity == screen) {
            pendingActivity = null;
        }
    }

    /**
     * The call screen is gone (closed or swiped away). The service takes the session,
     * its chat heads and its reconnect loop so the link keeps working.
     */
    static void handoff(Context context, CallSession shared, Map<String, Integer> unreadByPeer) {
        if (shared == null) {
            return;
        }
        Map<String, Integer> copy = unreadByPeer == null ? null
                : new LinkedHashMap<String, Integer>(unreadByPeer);
        pendingSession = shared;
        pendingActivity = null;
        pendingHeads = copy;
        if (current != null) {
            current.takeOver(shared, copy);
        } else {
            launch(context);
        }
    }

    private static void launch(Context context) {
        Intent intent = new Intent(context, CallKeepService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException refused) {
            // The link still runs while the process stays alive.
            pendingActivity = null;
            pendingSession = null;
            pendingHeads = null;
        }
    }

    // ------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        current = this;
        heads = new CallHeads(this);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CLOSE.equals(intent.getAction())) {
            closeLink();
            return START_NOT_STICKY;
        }
        foreground();
        CallSession shared = pendingSession;
        CallActivity screen = pendingActivity;
        Map<String, Integer> unread = pendingHeads;
        pendingSession = null;
        pendingActivity = null;
        pendingHeads = null;
        if (shared != null) {
            if (screen != null && !screen.isDestroyed() && CallActivity.active == screen) {
                bindActivity(screen, shared);
            } else {
                takeOver(shared, unread);
            }
        }
        if (session == null) {
            stopForeground(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** Called when the task is swiped from recents: the foreground service stays up. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (session != null && !session.manualClose()) {
            foreground();
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        cancelRetry();
        if (receiverOn) {
            try {
                unregisterReceiver(receiver);
            } catch (IllegalArgumentException e) {
                // The receiver was already removed.
            }
            receiverOn = false;
        }
        if (heads != null) {
            heads.removeAll();
        }
        pendingCall = null;
        if (activity == null && session != null && session.running() && !session.manualClose()) {
            session.close();
        }
        if (pendingActivity != null && pendingActivity.isDestroyed()) {
            pendingActivity = null;
        }
        if (current == this) {
            current = null;
        }
        super.onDestroy();
    }

    private void bindActivity(CallActivity screen, CallSession shared) {
        session = shared;
        activity = screen;
        shared.setListener(screen);
        cancelRetry();
        if (heads != null) {
            heads.removeAll();
        }
        if (shared.manualClose()) {
            closeLink();
            return;
        }
        byte[] waiting = pendingCall;
        pendingCall = null;
        if (waiting != null && System.currentTimeMillis() - pendingCallAt < 60000L) {
            screen.onCall(waiting);
        }
        foreground();
    }

    private void takeOver(CallSession shared, Map<String, Integer> unread) {
        if (shared == null) {
            return;
        }
        session = shared;
        activity = null;
        pendingActivity = null;
        shared.setListener(this);
        if (shared.manualClose()) {
            closeLink();
            return;
        }
        if (heads != null && unread != null) {
            heads.restore(shared, unread);
        }
        foreground();
        if (shared.running()) {
            cancelRetry();
        } else {
            scheduleRetry(1800L);
        }
    }

    /** The notification Close action, or a manual close while the screen is open. */
    private void closeLink() {
        cancelRetry();
        pendingCall = null;
        CallNotify.cancelCall(this);
        if (heads != null) {
            heads.removeAll();
        }
        if (session != null && !session.manualClose()) {
            session.closeManually();
        }
        stopForeground(true);
        stopSelf();
    }

    // ------------------------------------------------------------ foreground notification

    private void foreground() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null && Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Offline call link", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 5, open, FLAGS);
        Intent close = new Intent(this, CallKeepService.class).setAction(ACTION_CLOSE);
        PendingIntent closePending = PendingIntent.getService(this, 6, close, FLAGS);
        String text;
        if (session != null && session.ready()) {
            text = "Messages and chat heads work in the background";
        } else if (session != null && session.running()) {
            text = "Reconnecting the offline link";
        } else {
            text = "Waiting for the saved phone";
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Offline chat link is on")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_chat)
                .setContentIntent(pending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close link", closePending)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFY_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIFY_ID, notification);
            }
        } catch (RuntimeException refused) {
            // The link still runs while the process stays alive.
        }
    }

    private void renew() {
        foreground();
    }

    // ------------------------------------------------------------ background reconnect

    private void cancelRetry() {
        if (retry != null) {
            main.removeCallbacks(retry);
            retry = null;
        }
    }

    private boolean detached() {
        return activity == null && session != null && !session.manualClose();
    }

    private void scheduleRetry(long delay) {
        cancelRetry();
        if (!detached() || session.running() || !session.autoReconnect()
                || session.lastPeerAddress().length() == 0) {
            return;
        }
        retry = new Runnable() {
            @Override
            public void run() {
                retry = null;
                if (!detached() || session.running() || !session.autoReconnect()) {
                    return;
                }
                autoAttempting = false;
                attemptReconnect();
                scheduleRetry(RETRY_MS);
            }
        };
        main.postDelayed(retry, delay);
    }

    private String nearbyPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
    }

    private boolean hasNearby() {
        return checkSelfPermission(nearbyPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureP2p() {
        if (p2p != null) {
            return;
        }
        p2p = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
        if (p2p == null) {
            return;
        }
        channel = p2p.initialize(this, getMainLooper(), null);
        if (!receiverOn) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
            filter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
            filter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
            registerReceiver(receiver, filter);
            receiverOn = true;
        }
    }

    private void connectTo(final String address, final boolean fromPeers) {
        if (p2p == null || channel == null || address == null || address.length() == 0) {
            return;
        }
        if (!detached() || session.running()) {
            return;
        }
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = address;
        p2p.connect(channel, config, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                renew();
            }

            @Override
            public void onFailure(int reason) {
                if (!detached() || p2p == null || channel == null) {
                    return;
                }
                if (fromPeers) {
                    p2p.discoverPeers(channel, new WifiP2pManager.ActionListener() {
                        @Override
                        public void onSuccess() {
                            // Discovery is running; the next tick tries again.
                        }

                        @Override
                        public void onFailure(int reason2) {
                            // The next tick tries again.
                        }
                    });
                }
            }
        });
    }

    private void peersChanged() {
        if (p2p == null || channel == null || !detached() || !autoAttempting) {
            return;
        }
        p2p.requestPeers(channel, new WifiP2pManager.PeerListListener() {
            @Override
            public void onPeersAvailable(WifiP2pDeviceList list) {
                if (!detached() || list == null || p2p == null || channel == null) {
                    return;
                }
                String saved = session.lastPeerAddress();
                for (WifiP2pDevice device : list.getDeviceList()) {
                    if (saved.equals(device.deviceAddress)) {
                        autoAttempting = false;
                        connectTo(saved, true);
                        break;
                    }
                }
            }
        });
    }

    private void requestInfo(final String address) {
        if (p2p == null || channel == null || !detached()) {
            return;
        }
        p2p.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override
            public void onConnectionInfoAvailable(WifiP2pInfo info) {
                if (!detached() || info == null) {
                    return;
                }
                if (info.groupFormed) {
                    if (!session.running()) {
                        session.setConnAddr(address);
                        session.start(info);
                        renew();
                    }
                } else if (session.running() || session.connected()) {
                    session.close();
                }
            }
        });
    }

    private void attemptReconnect() {
        if (!detached() || session.running() || !session.autoReconnect()) {
            return;
        }
        ensureP2p();
        if (p2p == null || channel == null || !hasNearby()) {
            return;
        }
        final String address = session.lastPeerAddress();
        final String peerId = session.lastPeerId();
        final String myId = session.myId();
        autoAttempting = true;
        renew();
        p2p.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override
            public void onConnectionInfoAvailable(WifiP2pInfo info) {
                if (!detached() || info == null) {
                    return;
                }
                if (info.groupFormed) {
                    if (!session.running()) {
                        session.setConnAddr(address);
                        session.start(info);
                        renew();
                    }
                    return;
                }
                boolean initiate = peerId.length() == 0 || myId.length() == 0
                        || myId.compareTo(peerId) < 0;
                if (initiate) {
                    connectTo(address, true);
                } else if (p2p != null && channel != null) {
                    p2p.discoverPeers(channel, new WifiP2pManager.ActionListener() {
                        @Override
                        public void onSuccess() {
                            // The other phone starts the group when it is ready.
                        }

                        @Override
                        public void onFailure(int reason) {
                            // The next tick tries again.
                        }
                    });
                }
            }
        });
    }

    // ------------------------------------------------------------ link events without a screen

    @Override
    public void onStatus(String text) {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onStatus(text);
        }
    }

    @Override
    public void onConnectionChanged() {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onConnectionChanged();
            return;
        }
        if (session == null) {
            return;
        }
        if (session.manualClose()) {
            closeLink();
            return;
        }
        if (session.running()) {
            cancelRetry();
            renew();
        }
    }

    @Override
    public void onVerify(String code) {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onVerify(code);
            return;
        }
        // No screen to show the code on: accept the same code on both phones at once.
        if (session != null && session.autoReconnect()) {
            session.verify(true);
        }
    }

    @Override
    public void onProfileChanged() {
        main.post(new Runnable() {
            @Override
            public void run() {
                CallActivity screen = activity;
                if (screen != null) {
                    screen.onProfileChanged();
                } else if (heads != null) {
                    heads.refresh(session);
                }
            }
        });
    }

    @Override
    public void onChatChanged() {
        main.post(new Runnable() {
            @Override
            public void run() {
                CallActivity screen = activity;
                if (screen != null) {
                    screen.onChatChanged();
                } else if (heads != null) {
                    heads.refresh(session);
                }
            }
        });
    }

    @Override
    public void onIncoming(final byte kind, final byte[] payload) {
        main.post(new Runnable() {
            @Override
            public void run() {
                CallActivity screen = activity;
                if (screen != null) {
                    screen.onIncoming(kind, payload);
                    return;
                }
                if (session == null) {
                    return;
                }
                String id = session.peerId();
                if (id.length() == 0) {
                    return;
                }
                CallNotify.message(CallKeepService.this, id, session.peerName(),
                        CallSession.preview(kind, payload));
                if (session.chatHead() && heads != null) {
                    heads.add(session, id, 1);
                }
            }
        });
    }

    @Override
    public void onFrame(byte[] jpeg) {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onFrame(jpeg);
        }
    }

    @Override
    public void onCall(final byte[] payload) {
        main.post(new Runnable() {
            @Override
            public void run() {
                CallActivity screen = activity;
                if (screen != null) {
                    screen.onCall(payload);
                    return;
                }
                if (payload == null || payload.length == 0) {
                    return;
                }
                if (payload[0] == 'O') {
                    pendingCall = payload;
                    pendingCallAt = System.currentTimeMillis();
                    boolean video = payload.length > 1 && payload[1] == 1;
                    CallNotify.incomingCall(CallKeepService.this,
                            session == null ? "Friend" : session.peerName(), video);
                } else if (payload[0] == 'D' || payload[0] == 'E') {
                    pendingCall = null;
                    CallNotify.clearIncoming(CallKeepService.this);
                }
            }
        });
    }

    @Override
    public void onScreenSent() {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onScreenSent();
        }
    }

    @Override
    public void onClosed() {
        CallActivity screen = activity;
        if (screen != null) {
            screen.onClosed();
            return;
        }
        if (session == null) {
            return;
        }
        pendingCall = null;
        CallNotify.cancelCall(this);
        if (session.manualClose()) {
            closeLink();
            return;
        }
        if (session.autoReconnect() && session.lastPeerAddress().length() > 0) {
            renew();
            scheduleRetry(1800L);
        } else {
            closeLink();
        }
    }
}
