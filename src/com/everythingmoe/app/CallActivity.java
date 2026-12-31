package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.location.LocationManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.MediaScannerConnection;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline calls, messages and file sharing over Wi-Fi Direct, ported from the Air app.
 * Nothing here needs the internet: the two phones make a local Wi-Fi Direct group and
 * the link, chat history and calls stay on the phones.
 */
public class CallActivity extends Activity implements CallSession.Listener {

    private static final int REQ_PERMISSION_FIND = 1;
    private static final int REQ_PICK_PHOTO = 2;
    private static final int REQ_PICK_VIDEO = 4;
    private static final int REQ_PICK_FILE = 5;
    private static final int REQ_CAPTURE = 6;
    private static final int REQ_CAST = 7;
    private static final int REQ_VOICE = 12;
    private static final int REQ_CAMERA = 13;
    private static final int REQ_AVATAR = 15;
    private static final int REQ_NOTIFY = 18;
    /** A background auto reconnect is tried again at this interval (10 to 20 seconds). */
    private static final long AUTO_RETRY_MS = 15000L;

    static volatile CallActivity active;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<WifiP2pDevice> nearby = new ArrayList<WifiP2pDevice>();
    private final List<View> searchRows = new ArrayList<View>();
    private final StringBuilder amps = new StringBuilder();
    private final List<CallSession.Entry> shownEntries = new ArrayList<CallSession.Entry>();

    private CallSession session;
    private CallManager calls;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel channel;
    private boolean receiverOn;
    private WindowManager wm;
    private FrameLayout shell;
    private FrameLayout content;
    private FrameLayout overlayBox;
    private WindowManager.LayoutParams overlayParams;
    private final List<ChatHead> heads = new ArrayList<ChatHead>();
    private boolean resumed;
    private int profilesSeen;
    private boolean floating;
    private boolean bubbling;
    private boolean profileOpen;
    private boolean queueOffered;
    private boolean frameBusy;
    private boolean casting;
    private boolean manualDisconnect;
    private boolean autoAttempting;
    private long lastAutoTry;
    private Runnable autoRetry;
    private Runnable backgroundStop;
    private volatile boolean castInFlight;
    private volatile boolean aliveFlag = true;

    private static final class ChatHead {
        String peerId = "";
        FrameLayout view;
        TextView badge;
        WindowManager.LayoutParams params;
        int unread;
    }

    private String shownId = "";
    private String status = "Turn Wi-Fi on and keep both phones on this screen. Tap Find phones on both.";
    private String query = "";
    private String chosenAddress = "";
    private String chosenName = "";
    private String focusSection = "";
    private int paintedTheme;

    private TextView statusView;
    private TextView chatStatusView;
    private TextView chatSubView;
    private TextView chatNameView;
    private ImageView chatAction;
    private LinearLayout chatList;
    private ScrollView chatScroll;
    private EditText chatInput;
    private TextView castStop;
    private TextView profileFaceSlot;
    private Pop verifyPop;

    private Dialog framePop;
    private ImageView frameView;
    private LinearLayout selBar;
    private android.widget.PopupWindow reactPopup;
    private android.widget.HorizontalScrollView selScroll;
    private final java.util.TreeSet<Integer> selSet = new java.util.TreeSet<Integer>();
    private final java.util.HashMap<Integer, View> bubbleViews = new java.util.HashMap<Integer, View>();
    private String selChatId = "";
    private int selEntry = -1;
    private String callReply = "";
    private Object netWatch;
    private boolean netOnline;
    private boolean autoFind;
    private long lastAutoPlay;
    private MediaProjection projection;
    private VirtualDisplay vd;
    private ImageReader frameReader;
    private HandlerThread castThread;
    private MediaRecorder rec;
    private long recStart;
    private Runnable sample;
    private MediaPlayer player;
    private Uri shotUri;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action)) {
                int state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1);
                if (state == WifiP2pManager.WIFI_P2P_STATE_DISABLED) {
                    say("Wi-Fi is off. Turn on Wi-Fi, then tap Find phones.");
                }
            } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
                requestPeers();
            } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
                requestConnectionInfo();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        profilesSeen = Profiles.version(this);
        active = this;
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        wm = (WindowManager) getApplicationContext().getSystemService(WINDOW_SERVICE);
        shell = new FrameLayout(this);
        shell.setBackgroundColor(Ui.BG);
        content = new FrameLayout(this);
        shell.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(shell);
        SystemBars.install(this, shell);
        CallSession shared = CallKeepService.session();
        if (shared != null && !shared.manualClose()) {
            // The keep service still has the link from before the screen was closed.
            session = shared;
            manualDisconnect = false;
            session.setListener(this);
        } else {
            session = new CallSession(this, this);
        }
        calls = new CallManager(this, session);
        p2p = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
        if (p2p == null) {
            say("This phone does not support Wi-Fi Direct.");
        } else {
            channel = p2p.initialize(this, getMainLooper(), null);
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        registerReceiver(receiver, filter);
        receiverOn = true;
        render();
        if (Build.VERSION.SDK_INT >= 33 && !Extras.notificationsAllowed(this)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (floating) {
            dock();
        }
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        aliveFlag = true;
        active = this;
        resumed = true;
        if (netWatch == null) {
            netWatch = CallNet.watch(this, new CallNet.Listener() {
                @Override
                public void onOnline(final boolean online) {
                    // Network callbacks arrive on a background thread; touch views on the UI thread.
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            netOnline = online;
                            if (alive() && chatSubView != null) {
                                refreshChat();
                            }
                        }
                    });
                }
            });
        }
        cancelBackgroundStop();
        if (paintedTheme != Themes.stamp(this)) {
            recreate();
            return;
        }
        if (floating) {
            dock();
        }
        shareLink();
        handleIntent(getIntent());
        int profileVersion = Profiles.version(this);
        if (profileVersion != profilesSeen) {
            profilesSeen = profileVersion;
            session.syncProfileFromApp();
            if (profileOpen) {
                renderProfile();
            }
        }
        GooglePhoto.refresh(this, new Runnable() {
            @Override
            public void run() {
                if (!alive()) {
                    return;
                }
                int version = Profiles.version(CallActivity.this);
                if (version != profilesSeen) {
                    profilesSeen = version;
                    session.syncProfileFromApp();
                    if (profileOpen) {
                        renderProfile();
                    }
                }
            }
        });
        if (!session.running() && !manualDisconnect && !session.manualClose()) {
            lastAutoTry = 0L;
            autoAttempting = false;
            autoReconnectIfNeeded();
            scheduleAutoRetry();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        CallNet.stop(this, netWatch);
        netWatch = null;
        super.onPause();
        if (session != null && session.running()) {
            startKeepService();
        }
    }

    @Override
    protected void onStop() {
        stopVoice(false);
        stopVoicePlay();
        hideKeyboard();
        scheduleBackgroundStop();
        super.onStop();
        Sync.autosave(this);
        DriveSync.autosave(this);
    }

    @Override
    protected void onDestroy() {
        aliveFlag = false;
        if (active == this) {
            active = null;
        }
        if (receiverOn) {
            try {
                unregisterReceiver(receiver);
            } catch (IllegalArgumentException e) {
                // The receiver was already removed.
            }
            receiverOn = false;
        }
        cancelBackgroundStop();
        cancelAutoRetry();
        stopVoice(false);
        stopVoicePlay();
        stopCast(false);
        dismissFrame();
        boolean keepLink = session != null && !manualDisconnect && !session.manualClose()
                && ((session.running() && (session.chatHead() || session.autoReconnect()))
                    || (session.autoReconnect() && session.lastPeerAddress().length() > 0));
        if (keepLink) {
            // Swiped away or closed: the keep service takes the link, heads and reconnect.
            Map<String, Integer> unread = new LinkedHashMap<String, Integer>();
            for (ChatHead head : heads) {
                unread.put(head.peerId, head.unread);
            }
            calls.end(true);
            removeFloat();
            CallKeepService.handoff(this, session, unread);
        } else {
            calls.end(false);
            removeFloat();
            stopKeepService();
            boolean dropGroup = manualDisconnect || !session.autoReconnect();
            session.close();
            if (p2p != null && channel != null) {
                p2p.cancelConnect(channel, new WifiP2pManager.ActionListener() {
                    @Override
                    public void onSuccess() {
                        // The pending request is gone.
                    }

                    @Override
                    public void onFailure(int reason) {
                        // Nothing was pending.
                    }
                });
                if (dropGroup) {
                    p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
                        @Override
                        public void onSuccess() {
                            // The local group is gone.
                        }

                        @Override
                        public void onFailure(int reason) {
                            // There was no group to remove.
                        }
                    });
                }
            }
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (getCurrentFocus() instanceof EditText && hideKeyboardAndWasTyping()) {
            return;
        }
        if (calls.active()) {
            calls.end(true);
            return;
        }
        if (floating) {
            dock();
            return;
        }
        if (profileOpen) {
            profileOpen = false;
            render();
            return;
        }
        if (shownId.length() > 0) {
            stopVoice(false);
            shownId = "";
            render();
            return;
        }
        if (session != null && (session.autoReconnect() || session.chatHead())
                && session.running()) {
            moveTaskToBack(true);
            return;
        }
        super.onBackPressed();
    }

    private boolean alive() {
        return aliveFlag && !isFinishing() && !isDestroyed();
    }

    // ------------------------------------------------------------ session events

    @Override
    public void onStatus(String text) {
        if (!alive()) {
            return;
        }
        status = text == null ? "" : text;
        if (statusView != null) {
            statusView.setText(status);
        }
        if (chatStatusView != null) {
            chatStatusView.setText(status);
        }
    }

    @Override
    public void onConnectionChanged() {
        if (!alive()) {
            return;
        }
        if (session.running()) {
            shareLink();
        }
        if (session.connected() && verifyPop != null) {
            verifyPop.dismiss();
            verifyPop = null;
        }
        if (session.ready()) {
            cancelAutoRetry();
            if (chosenAddress.length() == 0 && session.peerId().length() > 0) {
                String saved = session.savedAddress(session.peerId());
                if (saved != null && saved.length() > 0) {
                    chosenAddress = saved;
                }
            }
            if (chosenAddress.length() > 0) {
                String id = session.knownByAddress(chosenAddress);
                if (id == null) {
                    id = session.peerId();
                }
                if (id != null && id.length() > 0) {
                    shownId = id;
                    chosenAddress = "";
                    chosenName = "";
                }
            }
            profileOpen = false;
            if (!queueOffered) {
                queueOffered = true;
                offerQueue();
            }
            render();
        } else if (session.running() || session.connected()) {
            render();
        } else {
            if (casting) {
                stopCast(false);
            }
            if (shownId.length() > 0 && !session.chatIds().contains(shownId)) {
                shownId = "";
            }
            render();
        }
    }

    @Override
    public void onVerify(String code) {
        if (!alive() || session.connected()) {
            return;
        }
        // A reconnect in the background, or while the app is floating, accepts the
        // same code on both phones at once and never pops a sheet over another app.
        if (!resumed || floating || autoAttempting) {
            session.verify(true);
            return;
        }
        if (verifyPop != null) {
            return;
        }
        if (verifyPop != null) {
            verifyPop.dismiss();
            verifyPop = null;
        }
        TextView codeView = text(code, 22f, Ui.TEXT, true);
        codeView.setTypeface(android.graphics.Typeface.MONOSPACE);
        codeView.setGravity(Gravity.CENTER);
        codeView.setLetterSpacing(0.12f);
        codeView.setPadding(dp(12), dp(14), dp(12), dp(14));
        codeView.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 12f));
        final Pop sheet = Pop.of(this)
                .heading("Check this code on both phones")
                .body("Both phones must show the same six bytes. If they differ, tap No. "
                        + "This proves the Wi-Fi Direct link was not swapped.")
                .extra(codeView)
                .action("Yes, same", Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        session.verify(true);
                    }
                })
                .action("No, disconnect", Ui.RED, new Runnable() {
                    @Override
                    public void run() {
                        session.verify(false);
                    }
                });
        verifyPop = sheet;
        sheet.show();
    }

    @Override
    public void onProfileChanged() {
        if (!alive()) {
            return;
        }
        if (session.ready() && chosenAddress.length() > 0) {
            String id = session.knownByAddress(chosenAddress);
            if (id == null) {
                id = session.peerId();
            }
            if (id != null && id.length() > 0) {
                shownId = id;
                chosenAddress = "";
                chosenName = "";
            }
        }
        if (!profileOpen) {
            render();
        }
        refreshHeads();
    }

    @Override
    public void onChatChanged() {
        if (!alive()) {
            return;
        }
        if (shownId.length() > 0 && !bubbling && (resumed || floating)) {
            CallNotify.cancelMessage(this, shownId);
        }
        if (shownId.length() > 0 && chatList != null) {
            refreshChat();
        } else if (!profileOpen) {
            render();
        }
    }

    @Override
    public void onIncoming(byte kind, byte[] payload) {
        if (!alive()) {
            return;
        }
        String id = session.peerId();
        if (id.length() == 0) {
            return;
        }
        boolean overlayOn = floating && overlayBox != null && overlayBox.getParent() != null;
        boolean reading = (!floating && resumed && shownId.equals(id))
                || (overlayOn && shownId.equals(id));
        if (reading) {
            CallNotify.cancelMessage(this, id);
            return;
        }
        String name = session.peerName();
        String preview = CallSession.preview(kind, payload);
        CallNotify.message(this, id, name, preview);
        if (!resumed && session.chatHead() && Settings.canDrawOverlays(this) && wm != null) {
            if (!floating) {
                floatUp();
                if (!floating) {
                    return;
                }
                hideOverlayForHeads();
            }
            addChatHead(id, 1);
        } else if (floating) {
            addChatHead(id, 1);
        }
    }

    /** Redraws every chat head after a peer changes their name or picture. */
    private void refreshHeads() {
        for (ChatHead head : heads) {
            fillHead(head);
        }
    }

    @Override
    public void onFrame(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0) {
            dismissFrame();
            if (casting) {
                stopCast(false);
            }
            return;
        }
        showFrame(jpeg);
    }

    @Override
    public void onCall(byte[] payload) {
        calls.receive(payload);
    }

    @Override
    public void onScreenSent() {
        castInFlight = false;
    }

    @Override
    public void onClosed() {
        if (!alive()) {
            return;
        }
        calls.end(false);
        stopVoice(false);
        stopCast(false);
        dismissFrame();
        queueOffered = false;
        if (shownId.length() > 0 && !session.chatIds().contains(shownId)) {
            shownId = "";
        }
        if (!manualDisconnect && !session.manualClose() && session.autoReconnect()
                && session.lastPeerAddress().length() > 0) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (alive() && !manualDisconnect && !session.manualClose()
                            && !session.running()) {
                        autoReconnectIfNeeded();
                    }
                }
            }, 1800L);
            scheduleAutoRetry();
        }
    }

    // ------------------------------------------------------------ Wi-Fi Direct

    private String nearbyPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
    }

    private boolean hasNearby() {
        return checkSelfPermission(nearbyPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    private WifiP2pManager.ActionListener result(final String success) {
        return new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                say(success);
            }

            @Override
            public void onFailure(int reason) {
                say("Failed (" + reason + "). Check Wi-Fi is on, hotspot off"
                        + (Build.VERSION.SDK_INT < 33 ? ", Location on" : "") + ", then retry.");
            }
        };
    }

    private void find() {
        if (p2p == null || channel == null) {
            say("Wi-Fi Direct is not supported on this phone.");
            return;
        }
        if (!hasNearby()) {
            requestPermissions(new String[]{nearbyPermission()}, REQ_PERMISSION_FIND);
            return;
        }
        if (session.running()) {
            say("Already connected. Tap Disconnect first to find again.");
            return;
        }
        manualDisconnect = false;
        autoAttempting = false;
        autoFind = true;
        if (Build.VERSION.SDK_INT < 33) {
            LocationManager location = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (location != null && !location.isLocationEnabled()) {
                say("Turn on Location, then tap Find phones again.");
                return;
            }
        }
        p2p.discoverPeers(channel, result("Searching... it connects by itself when the other phone is found."));
    }

    private void connectDevice(final String address) {
        if (p2p == null || channel == null || address == null || address.length() == 0) {
            say("Select a phone first.");
            return;
        }
        if (!hasNearby()) {
            requestPermissions(new String[]{nearbyPermission()}, REQ_PERMISSION_FIND);
            return;
        }
        if (session.running()) {
            say(session.connected()
                    ? "Already connected. Open the chat to send." : "Connecting already. Wait for the code.");
            return;
        }
        manualDisconnect = false;
        autoAttempting = false;
        chosenAddress = address;
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = address;
        p2p.connect(channel, config, result("Request sent. Accept the Wi-Fi Direct prompt on the other phone."));
    }

    private void disconnect() {
        manualDisconnect = true;
        autoAttempting = false;
        cancelBackgroundStop();
        cancelAutoRetry();
        if (calls.active()) {
            calls.end(true);
        }
        if (casting) {
            stopCast(true);
        }
        session.closeManually();
        stopKeepService();
        if (p2p != null && channel != null) {
            p2p.cancelConnect(channel, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    // Nothing was pending.
                }

                @Override
                public void onFailure(int reason) {
                    // Nothing was pending.
                }
            });
            p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    afterDisconnect();
                }

                @Override
                public void onFailure(int reason) {
                    afterDisconnect();
                }
            });
        } else {
            afterDisconnect();
        }
    }

    private void afterDisconnect() {
        if (!alive()) {
            return;
        }
        nearby.clear();
        chosenAddress = "";
        chosenName = "";
        shownId = "";
        profileOpen = false;
        queueOffered = false;
        say("Disconnected.");
        render();
    }

    private void requestPeers() {
        if (p2p == null || channel == null || !hasNearby()) {
            return;
        }
        p2p.requestPeers(channel, new WifiP2pManager.PeerListListener() {
            @Override
            public void onPeersAvailable(WifiP2pDeviceList list) {
                if (!alive() || list == null) {
                    return;
                }
                nearby.clear();
                nearby.addAll(list.getDeviceList());
                if (autoAttempting && !manualDisconnect && !session.manualClose()
                        && !session.running() && session.lastPeerAddress().length() > 0) {
                    String saved = session.lastPeerAddress();
                    for (WifiP2pDevice device : nearby) {
                        if (saved.equals(device.deviceAddress)) {
                            autoAttempting = false;
                            chosenAddress = saved;
                            connectDevice(saved);
                            break;
                        }
                    }
                }
                if (autoFind && !manualDisconnect && !session.running()) {
                    WifiP2pDevice pick = null;
                    for (WifiP2pDevice device : nearby) {
                        if (device.status == WifiP2pDevice.AVAILABLE
                                || device.status == WifiP2pDevice.INVITED) {
                            pick = device;
                            break;
                        }
                    }
                    if (pick != null) {
                        autoFind = false;
                        chosenName = pick.deviceName;
                        connectDevice(pick.deviceAddress);
                        autoAttempting = true;
                        say("Found " + pick.deviceName + ". Connecting by itself; the code is accepted on both phones.");
                    }
                }
                if (shownId.length() == 0 && !profileOpen) {
                    render();
                }
            }
        });
    }

    private void requestConnectionInfo() {
        if (p2p == null || channel == null) {
            return;
        }
        p2p.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override
            public void onConnectionInfoAvailable(WifiP2pInfo info) {
                if (!alive() || info == null) {
                    return;
                }
                if (info.groupFormed) {
                    if (!session.running()) {
                        String address = chosenAddress.length() > 0
                                ? chosenAddress : session.lastPeerAddress();
                        session.setConnAddr(address);
                        session.start(info);
                    }
                } else if (session.running() || session.connected()) {
                    session.close();
                }
            }
        });
    }

    /** Gives the link to the foreground keep service so it survives this screen. */
    private void shareLink() {
        if (session != null && (session.running() || CallKeepService.session() == session)) {
            CallKeepService.attach(this, session);
        }
    }

    private void startKeepService() {
        shareLink();
    }

    private void stopKeepService() {
        CallKeepService.detach(this);
        stopService(new Intent(this, CallKeepService.class));
    }

    private void cancelBackgroundStop() {
        if (backgroundStop != null) {
            main.removeCallbacks(backgroundStop);
            backgroundStop = null;
        }
    }

    private void cancelAutoRetry() {
        if (autoRetry != null) {
            main.removeCallbacks(autoRetry);
            autoRetry = null;
        }
    }

    /** Keeps trying the saved phone every 15 seconds while the link is down. */
    private void scheduleAutoRetry() {
        cancelAutoRetry();
        if (!alive() || manualDisconnect || session == null || session.running()
                || session.manualClose() || !session.autoReconnect()
                || session.lastPeerAddress().length() == 0) {
            return;
        }
        autoRetry = new Runnable() {
            @Override
            public void run() {
                autoRetry = null;
                if (!alive() || manualDisconnect || session.manualClose()
                        || !session.autoReconnect() || session.running()) {
                    return;
                }
                autoAttempting = false;
                autoReconnectIfNeeded();
                scheduleAutoRetry();
            }
        };
        main.postDelayed(autoRetry, AUTO_RETRY_MS);
    }

    private void scheduleBackgroundStop() {
        cancelBackgroundStop();
        if (session == null || !session.running() || session.timeoutMinutes() <= 0) {
            return;
        }
        final int minutes = session.timeoutMinutes();
        backgroundStop = new Runnable() {
            @Override
            public void run() {
                backgroundStop = null;
                if (!alive() || !session.running()) {
                    return;
                }
                calls.end(true);
                if (casting) {
                    stopCast(true);
                }
                session.closeManually();
                stopKeepService();
                if (p2p != null && channel != null) {
                    p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
                        @Override
                        public void onSuccess() {
                            afterTimeoutStop(minutes);
                        }

                        @Override
                        public void onFailure(int reason) {
                            afterTimeoutStop(minutes);
                        }
                    });
                } else {
                    afterTimeoutStop(minutes);
                }
            }
        };
        main.postDelayed(backgroundStop, minutes * 60000L);
    }

    private void afterTimeoutStop(int minutes) {
        if (!alive()) {
            return;
        }
        nearby.clear();
        chosenAddress = "";
        chosenName = "";
        shownId = "";
        profileOpen = false;
        queueOffered = false;
        say("Disconnected after " + minutes + " min away.");
        render();
    }

    private void autoReconnectIfNeeded() {
        if (p2p == null || channel == null || session == null || session.running()
                || manualDisconnect || session.manualClose() || !session.autoReconnect()
                || !hasNearby()) {
            return;
        }
        final String address = session.lastPeerAddress();
        if (address.length() == 0) {
            return;
        }
        long now = System.currentTimeMillis();
        if (autoAttempting || now - lastAutoTry < 8000L) {
            return;
        }
        final String peerId = session.lastPeerId();
        final String myId = session.myId();
        lastAutoTry = now;
        autoAttempting = true;
        chosenAddress = address;
        say("Reconnecting to saved phone...");
        p2p.requestConnectionInfo(channel, new WifiP2pManager.ConnectionInfoListener() {
            @Override
            public void onConnectionInfoAvailable(WifiP2pInfo info) {
                if (!alive() || info == null) {
                    return;
                }
                if (info.groupFormed) {
                    if (!session.running()) {
                        session.setConnAddr(address);
                        session.start(info);
                        say("Securely reconnecting...");
                    }
                } else {
                    boolean initiate = peerId.length() == 0 || myId.length() == 0
                            || myId.compareTo(peerId) < 0;
                    if (initiate) {
                        WifiP2pConfig config = new WifiP2pConfig();
                        config.deviceAddress = address;
                        p2p.connect(channel, config, new WifiP2pManager.ActionListener() {
                            @Override
                            public void onSuccess() {
                                autoAttempting = false;
                                say("Reconnecting... Accept the prompt if it appears.");
                            }

                            @Override
                            public void onFailure(int reason) {
                                autoAttempting = true;
                                p2p.discoverPeers(channel,
                                        result("Searching for the saved phone..."));
                            }
                        });
                    } else {
                        autoAttempting = false;
                        p2p.discoverPeers(channel,
                                result("Waiting for the saved phone to connect..."));
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------ screens

    int dp(int value) {
        return Ui.dp(this, value);
    }

    private TextView text(String value, float sp, int color, boolean medium) {
        return Ui.label(this, value, sp, color, medium);
    }

    private TextView centered(String value, float sp, int color) {
        return Ui.centered(this, value, sp, color);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        return new LinearLayout(this);
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weight(float value) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, value);
    }

    private TextView pill(String label, int fill, int stroke, int color, final Runnable click) {
        TextView button = text(label, 13f, color, true);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setBackground(Ui.rounded(this, fill, stroke, 22f));
        button.setMinHeight(dp(44));
        button.setPadding(dp(4), dp(6), dp(4), dp(6));
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
        return button;
    }

    private void addPill(LinearLayout row, String label, int fill, int stroke, int color, Runnable click) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(44), 1f);
        params.setMargins(dp(4), dp(4), dp(4), dp(4));
        row.addView(pill(label, fill, stroke, color, click), params);
    }

    private ImageView iconButton(int res, String description, final Runnable click) {
        ImageView button = new ImageView(this);
        button.setImageResource(res);
        button.setColorFilter(Ui.TEXT);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setPadding(dp(9), dp(9), dp(9), dp(9));
        button.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 20f));
        button.setContentDescription(description);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
        return button;
    }

    private EditText editText(String hint, String value, int inputType, int maxLength) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setText(value == null ? "" : value);
        field.setTextColor(Ui.TEXT);
        field.setHintTextColor(Ui.HINT);
        field.setTextSize(15f);
        field.setInputType(inputType);
        field.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 14f));
        field.setPadding(dp(14), dp(11), dp(14), dp(11));
        if (maxLength > 0) {
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        }
        return field;
    }

    private void showPage(View page) {
        content.removeAllViews();
        content.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void clearRefs() {
        statusView = null;
        chatStatusView = null;
        chatSubView = null;
        chatNameView = null;
        chatAction = null;
        chatList = null;
        chatScroll = null;
        chatInput = null;
        searchRows.clear();
        shownEntries.clear();
    }

    private void render() {
        if (!alive()) {
            return;
        }
        clearRefs();
        String id = CallUtil.safeId(shownId);
        if (profileOpen) {
            renderProfile();
        } else if (id.length() > 0 && (session.chatIds().contains(id) || id.equals(session.peerId()))) {
            shownId = id;
            renderChat();
        } else {
            shownId = "";
            renderHome();
        }
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        String action = intent.getStringExtra(CallNotify.EXTRA_ACTION);
        if (action != null) {
            intent.removeExtra(CallNotify.EXTRA_ACTION);
            if (floating) {
                front();
                dock();
            }
            if ("accept".equals(action)) {
                calls.accept();
            } else if ("decline".equals(action)) {
                calls.decline();
                CallNotify.clearIncoming(this);
            }
        }
        String peer = intent.getStringExtra(CallNotify.EXTRA_PEER);
        if (peer != null && peer.length() > 0) {
            intent.removeExtra(CallNotify.EXTRA_PEER);
            if (floating) {
                front();
                dock();
            }
            shownId = CallUtil.safeId(peer);
            profileOpen = false;
            CallNotify.cancelMessage(this, shownId);
            if (alive()) {
                render();
            }
        }
    }

    private void linkOptions() {
        Pop sheet = Pop.of(this).heading("Background & auto connect");
        sheet.body("Auto reconnect opens the link again to the last saved phone every 15 "
                + "seconds in the background and skips the six-byte code with its encrypted "
                + "key. When the app is not on screen, a trusted code is accepted at once. The "
                + "timer closes the link after you leave this screen. Messages and calls show "
                + "on notifications. Float opens the floating chat window and adds a chat head "
                + "for that chat. Each chat has its own chat head.");
        sheet.action("Auto reconnect: " + (session.autoReconnect() ? "On" : "Off"),
                Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        session.setAutoReconnect(!session.autoReconnect());
                        if (session.autoReconnect() && !session.running()) {
                            lastAutoTry = 0L;
                            autoAttempting = false;
                            scheduleAutoRetry();
                        } else {
                            cancelAutoRetry();
                        }
                        say(session.autoReconnect()
                                ? "Auto reconnect is on." : "Auto reconnect is off.");
                        render();
                    }
                });
        sheet.action("Chat head on new message: " + (session.chatHead() ? "On" : "Off"),
                Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        session.setChatHead(!session.chatHead());
                        say(session.chatHead()
                                ? "Chat head on new message is on."
                                : "Chat head on new message is off.");
                        render();
                    }
                });
        int[] values = {0, 5, 15, 30, 60};
        for (final int value : values) {
            String label = value <= 0 ? "Off" : value + " min";
            if (session.timeoutMinutes() == value) {
                label = label + " \u00b7 now";
            }
            sheet.action("Disconnect after: " + label, Ui.TEXT, new Runnable() {
                @Override
                public void run() {
                    session.setTimeoutMinutes(value);
                    say(value <= 0 ? "Disconnect timer is off."
                            : "Disconnect timer set to " + value + " min.");
                    render();
                }
            });
        }
        sheet.action("Cancel", Ui.TEXT_DIM, null).show();
    }

    private void renderHome() {
        profileOpen = false;
        LinearLayout page = column();
        page.setBackground(Ui.background(this));
        page.addView(ManagerUi.header(this, ManagerUi.CALL, "Offline Calls",
                "Messages, calls and files without internet", null));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout col = column();
        col.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(col, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout statusCard = ManagerUi.card(this);
        statusView = text(status, 12.5f, Ui.TEXT_DIM, false);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(14), dp(12), dp(14), dp(6));
        statusCard.addView(statusView, matchWrap());

        final List<CallSession.Pending> pending = session.pending();
        LinearLayout buttons = row();
        addPill(buttons, "Find phones", Ui.ACCENT, Ui.ACCENT, Ui.ON_ACCENT, new Runnable() {
            @Override
            public void run() {
                find();
            }
        });
        addPill(buttons, "Disconnect", Ui.RED_SURFACE, Ui.RED_STROKE, Ui.RED, new Runnable() {
            @Override
            public void run() {
                disconnect();
            }
        });
        addPill(buttons, "Float", Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                floatAsChatHead();
            }
        });
        statusCard.addView(buttons, matchWrap());
        LinearLayout buttons2 = row();
        addPill(buttons2, "Profile", Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                profileOpen = true;
                render();
            }
        });
        addPill(buttons2, "Send waiting" + (pending.isEmpty() ? "" : " (" + pending.size() + ")"),
                Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        if (pending.isEmpty()) {
                            say("No files are waiting to send.");
                        } else if (!session.ready()) {
                            say("Connect both phones first. Waiting files send when linked.");
                        } else {
                            offerQueue();
                        }
                    }
                });
        statusCard.addView(buttons2, matchWrap());
        LinearLayout buttons3 = row();
        addPill(buttons3, "Auto connect: " + (session.autoReconnect() ? "On" : "Off")
                        + " \u00b7 Timeout: " + session.timeoutLabel(),
                Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        linkOptions();
                    }
                });
        statusCard.addView(buttons3, matchWrap());
        col.addView(statusCard, matchWrap());

        EditText search = editText("Search chats and nearby phones", query,
                InputType.TYPE_CLASS_TEXT, 80);
        search.setSingleLine(true);
        search.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 22f));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().toLowerCase(Locale.US).trim();
                filterRows();
            }
        });
        LinearLayout.LayoutParams searchParams = matchWrap();
        searchParams.topMargin = dp(12);
        col.addView(search, searchParams);

        TextView nearTitle = text("Nearby phones", 15f, Ui.TEXT, true);
        nearTitle.setPadding(0, dp(16), 0, dp(6));
        col.addView(nearTitle);
        LinearLayout peersCard = ManagerUi.card(this);
        int shown = 0;
        for (final WifiP2pDevice device : nearby) {
            final String address = device.deviceAddress == null ? "" : device.deviceAddress;
            if (address.length() == 0 || session.knownByAddress(address) != null) {
                continue;
            }
            final String key = CallUtil.addressKey(address);
            String name = session.pref("p_" + key, "").trim();
            if (name.length() == 0) {
                name = "Float User";
            }
            final String label = name;
            String deviceName = device.deviceName == null ? "" : device.deviceName;
            boolean linked = device.status == WifiP2pDevice.CONNECTED && session.connected();
            String stateText = device.status == WifiP2pDevice.CONNECTED ? "Connected" : "Nearby";
            String sub = "ID: " + CallUtil.shortId(address)
                    + (deviceName.length() > 0 ? " \u2022 " + deviceName : "")
                    + " \u2022 " + stateText;
            final LinearLayout peerRow = row();
            peerRow.setGravity(Gravity.CENTER_VERTICAL);
            peerRow.setPadding(dp(10), dp(8), dp(6), dp(8));
            peerRow.setTag((label + " " + sub + " " + address).toLowerCase(Locale.US));
            searchRows.add(peerRow);
            peerRow.addView(face(null, label, 46), new LinearLayout.LayoutParams(dp(46), dp(46)));
            LinearLayout info = column();
            info.setPadding(dp(10), 0, dp(6), 0);
            TextView nameView = text(label, 16f, Ui.TEXT, true);
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(nameView);
            TextView subView = text(sub, 11.5f, Ui.TEXT_DIM, false);
            subView.setSingleLine(true);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(subView);
            peerRow.addView(info, weight(1f));
            Runnable connect = new Runnable() {
                @Override
                public void run() {
                    if (device.status == WifiP2pDevice.CONNECTED && session.connected()) {
                        String id = session.peerId();
                        if (id.length() == 0) {
                            id = session.knownByAddress(address);
                        }
                        if (id != null && id.length() > 0) {
                            shownId = id;
                            render();
                        } else {
                            say("Connected. Waiting for the other phone to confirm...");
                        }
                        return;
                    }
                    chosenName = label;
                    connectDevice(address);
                }
            };
            TextView action = pill(linked ? "Chat" : "Connect",
                    Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, connect);
            peerRow.addView(action, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
            peerRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    connect.run();
                }
            });
            ManagerUi.addRow(peersCard, peerRow);
            shown++;
        }
        if (shown == 0) {
            TextView empty = text("Tap Find phones. Keep both phones on this screen, then accept the Wi-Fi Direct prompt.",
                    12.5f, Ui.TEXT_DIM, false);
            empty.setPadding(dp(14), dp(12), dp(14), dp(12));
            peersCard.addView(empty, matchWrap());
        }
        col.addView(peersCard, matchWrap());

        TextView chatTitle = text("Saved chats", 15f, Ui.TEXT, true);
        chatTitle.setPadding(0, dp(16), 0, dp(6));
        col.addView(chatTitle);
        LinearLayout historyCard = ManagerUi.card(this);
        final List<String> ids = new ArrayList<String>(session.chatIds());
        final List<CallSession.Entry> latest = new ArrayList<CallSession.Entry>();
        final List<String> withChat = new ArrayList<String>();
        for (String id : ids) {
            CallSession.Entry last = session.lastEntry(id);
            if (last != null) {
                withChat.add(id);
                latest.add(last);
            }
        }
        List<Integer> order = new ArrayList<Integer>();
        for (int i = 0; i < withChat.size(); i++) {
            order.add(i);
        }
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Long.compare(latest.get(b).time, latest.get(a).time);
            }
        });
        int historyCount = 0;
        for (final Integer at : order) {
            final String id = withChat.get(at);
            final CallSession.Entry last = latest.get(at);
            final String name = session.displayName(id);
            final boolean live = session.connected() && id.equals(session.peerId());
            String preview = previewOf(last);
            long time = last.time;
            String when = (live ? "\u25CF " : "") + new SimpleDateFormat(
                    System.currentTimeMillis() - time < 86400000L ? "h:mm a" : "d MMM", Locale.US)
                    .format(new Date(time));
            final LinearLayout hist = row();
            hist.setGravity(Gravity.CENTER_VERTICAL);
            hist.setPadding(dp(12), dp(10), dp(12), dp(10));
            hist.setTag((name + " " + preview).toLowerCase(Locale.US));
            searchRows.add(hist);
            hist.addView(face(session.storedPhoto(id), name, 46),
                    new LinearLayout.LayoutParams(dp(46), dp(46)));
            LinearLayout info = column();
            info.setPadding(dp(10), 0, dp(10), 0);
            TextView nameView = text(name + (live && session.creator() ? " \u2726" : ""),
                    16f, Ui.TEXT, true);
            nameView.setSingleLine(true);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(nameView);
            TextView prev = text(preview, 13f, Ui.TEXT_DIM, false);
            prev.setSingleLine(true);
            prev.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(prev);
            hist.addView(info, weight(1f));
            hist.addView(text(when, 11f, Ui.TEXT_DIM, false));
            hist.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSavedChat(id);
                }
            });
            hist.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    toggleBlockSheet(id, name);
                    return true;
                }
            });
            ManagerUi.addRow(historyCard, hist);
            historyCount++;
        }
        if (historyCount == 0) {
            TextView empty = text("No chats yet. Connect to a phone to start.", 12.5f, Ui.TEXT_DIM, false);
            empty.setPadding(dp(14), dp(12), dp(14), dp(12));
            historyCard.addView(empty, matchWrap());
        }
        col.addView(historyCard, matchWrap());

        if (!pending.isEmpty()) {
            TextView waitTitle = text("Waiting to send", 15f, Ui.TEXT, true);
            waitTitle.setPadding(0, dp(16), 0, dp(6));
            col.addView(waitTitle);
            LinearLayout waitCard = ManagerUi.card(this);
            for (final CallSession.Pending item : pending) {
                LinearLayout waitRow = row();
                waitRow.setGravity(Gravity.CENTER_VERTICAL);
                waitRow.setPadding(dp(12), dp(10), dp(12), dp(10));
                waitRow.setTag(item.name.toLowerCase(Locale.US));
                searchRows.add(waitRow);
                waitRow.addView(text(iconFor(item.kind), 18f, Ui.TEXT, false),
                        new LinearLayout.LayoutParams(dp(32), dp(32)));
                LinearLayout info = column();
                info.setPadding(dp(8), 0, dp(8), 0);
                TextView nameView = text(item.name, 14.5f, Ui.TEXT, false);
                nameView.setSingleLine(true);
                nameView.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(nameView);
                info.addView(text("Saved offline \u00B7 tap to send", 11.5f, Ui.TEXT_DIM, false));
                waitRow.addView(info, weight(1f));
                waitRow.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (session.ready()) {
                            session.sendPending(item);
                            say("Sending " + item.name + "...");
                        } else {
                            say("Connect both phones first. It sends when both are ready.");
                        }
                    }
                });
                waitRow.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        Pop.of(CallActivity.this).heading("Waiting file").body(item.name)
                                .action("Remove from waiting list", Ui.RED, new Runnable() {
                                    @Override
                                    public void run() {
                                        item.file.delete();
                                        render();
                                    }
                                })
                                .action("Cancel", Ui.TEXT_DIM, null).show();
                        return true;
                    }
                });
                ManagerUi.addRow(waitCard, waitRow);
            }
            col.addView(waitCard, matchWrap());
        }
        filterRows();
        showPage(page);
    }

    private void filterRows() {
        for (View view : searchRows) {
            Object tag = view.getTag();
            String value = tag instanceof String ? (String) tag : "";
            view.setVisibility(query.length() == 0 || value.contains(query)
                    ? View.VISIBLE : View.GONE);
        }
    }

    private String previewOf(CallSession.Entry entry) {
        if (entry == null) {
            return "";
        }
        if (entry.kind == CallSession.PHOTO) {
            return "\uD83D\uDCF7 Photo";
        }
        if (entry.kind == CallSession.VOICE) {
            return "\uD83C\uDFA4 Voice message";
        }
        if (entry.kind == CallSession.FILE) {
            return (MediaFile.isVideo(entry.name) ? "\uD83C\uDFAC " : "\uD83D\uDCC4 ")
                    + entry.name;
        }
        if (entry.kind == CallSession.TEXT) {
            return entry.text;
        }
        return entry.text;
    }

    private String iconFor(byte kind) {
        if (kind == CallSession.PHOTO) {
            return "\uD83D\uDCF7";
        }
        if (kind == CallSession.VOICE) {
            return "\uD83C\uDFA4";
        }
        return "\uD83D\uDCC4";
    }

    private void openSavedChat(final String id) {
        chosenName = session.displayName(id);
        shownId = id;
        profileOpen = false;
        String address = session.savedAddress(id);
        if (!session.ready() && address != null && address.length() > 0 && !session.running()) {
            chosenAddress = address;
            connectDevice(address);
            say("Connecting to saved phone... Accept the Wi-Fi Direct prompt.");
        } else if (!session.ready() && !session.running()) {
            say("Tap Find phones and pick this person nearby to reconnect.");
        }
        render();
        if (floating) {
            addChatHead(id, 0);
            showOverlay();
        }
    }

    private void offerQueue() {
        final List<CallSession.Pending> pending = session.pending();
        if (pending.isEmpty() || !session.ready()) {
            return;
        }
        Pop.of(this).heading("Send " + pending.size() + " saved item(s)?")
                .body("Send the waiting files to " + session.peerName() + " now?")
                .action("Send", Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        for (CallSession.Pending item : session.pending()) {
                            session.sendPending(item);
                        }
                        say("Sending waiting files...");
                    }
                })
                .action("Not now", Ui.TEXT_DIM, null)
                .show();
    }

    private void toggleBlockSheet(final String id, final String name) {
        final Set<String> blocked = session.blocked();
        boolean isBlocked = blocked.contains(id);
        Pop.of(this).heading(name)
                .body(isBlocked ? "Unblock this person so they can message and call again."
                        : "Block this person? Their profile and messages are refused until you unblock.")
                .action(isBlocked ? "Unblock " + name : "Block " + name,
                        isBlocked ? Ui.ACCENT : Ui.RED, new Runnable() {
                            @Override
                            public void run() {
                                session.setBlocked(id, name, !isBlocked);
                                say(isBlocked ? "Unblocked " + name + "." : "Blocked " + name + ".");
                                render();
                            }
                        })
                .action("Delete chat", Ui.RED, new Runnable() {
                    @Override
                    public void run() {
                        confirmDeleteChat(id, name);
                    }
                })
                .action("Cancel", Ui.TEXT_DIM, null)
                .show();
    }

    private void confirmDeleteChat(final String id, final String name) {
        Menus.confirm(this, "Delete chat?",
                "This removes the saved messages, peer picture and chat attachments for "
                        + name + " on this phone. Call recordings stay.",
                "Delete", new Runnable() {
                    @Override
                    public void run() {
                        session.deleteChat(id);
                        if (shownId.equals(id)) {
                            shownId = "";
                        }
                        say("Chat deleted.");
                        render();
                    }
                });
    }

    // ------------------------------------------------------------ chat screen

    private void renderChat() {
        stopVoicePlay();
        final String id = shownId;
        CallNotify.cancelMessage(this, id);
        final String name = session.displayName(id);
        LinearLayout page = column();
        page.setBackground(Ui.background(this));

        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(4), dp(8), dp(6), dp(6));
        TextView back = text("\u2190", 22f, Ui.TEXT, false);
        back.setPadding(dp(10), dp(4), dp(10), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideKeyboard();
                shownId = "";
                render();
            }
        });
        top.addView(back);

        View photo = face(session.storedPhoto(id), name, 38);
        photo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                peerCard();
            }
        });
        LinearLayout.LayoutParams photoParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        photoParams.setMargins(dp(6), 0, dp(8), 0);
        top.addView(photo, photoParams);

        LinearLayout titles = column();
        boolean live = session.connected() && id.equals(session.peerId());
        chatNameView = text(name + (live && session.creator() ? " \u2726" : ""), 16f, Ui.TEXT, true);
        chatNameView.setSingleLine(true);
        chatNameView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(chatNameView);
        chatSubView = text(session.ready() ? "Encrypted \u00B7 Offline"
                        : (session.running() ? "Securing the link..." : "Not connected \u00B7 works offline"),
                11.5f, Ui.TEXT_DIM, false);
        chatSubView.setSingleLine(true);
        titles.addView(chatSubView);
        top.addView(titles, weight(1f));

        ImageView audioCall = iconButton(R.drawable.ic_call, "Audio call", new Runnable() {
            @Override
            public void run() {
                calls.call(false);
            }
        });
        LinearLayout.LayoutParams callParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        callParams.rightMargin = dp(4);
        top.addView(audioCall, callParams);
        ImageView videoCall = iconButton(R.drawable.ic_vc, "Video call", new Runnable() {
            @Override
            public void run() {
                calls.call(true);
            }
        });
        LinearLayout.LayoutParams videoParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        videoParams.rightMargin = dp(4);
        top.addView(videoCall, videoParams);
        TextView more = text("\u22EE", 20f, Ui.TEXT_DIM, false);
        more.setGravity(Gravity.CENTER);
        more.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 19f));
        more.setContentDescription("Chat options");
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chatOptions();
            }
        });
        top.addView(more, new LinearLayout.LayoutParams(dp(38), dp(38)));
        page.addView(top, matchWrap());

        if (!session.ready()) {
            TextView banner = text(session.running()
                            ? "Securing the offline link. Check the code on both phones."
                            : "Not connected. Messages wait offline; tap here to go back and Find phones.",
                    12f, Ui.TEXT_DIM, false);
            banner.setGravity(Gravity.CENTER);
            banner.setPadding(dp(10), dp(9), dp(10), dp(9));
            banner.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
            banner.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!session.running()) {
                        shownId = "";
                        render();
                        find();
                    }
                }
            });
            LinearLayout.LayoutParams bannerParams = matchWrap();
            bannerParams.setMargins(dp(10), 0, dp(10), dp(4));
            page.addView(banner, bannerParams);
        }

        selScroll = new android.widget.HorizontalScrollView(this);
        selScroll.setHorizontalScrollBarEnabled(false);
        selScroll.setClipToPadding(false);
        selBar = row();
        selBar.setBackground(Ui.rounded(this, 0xFF231D1C, Ui.STROKE, 28f));
        selBar.setElevation(dp(8));
        selBar.setPadding(dp(4), dp(2), dp(4), dp(2));
        selBar.setVisibility(View.GONE);
        selScroll.addView(selBar, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        selScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams selLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        selLp.gravity = Gravity.CENTER_HORIZONTAL;
        selLp.topMargin = dp(4);
        page.addView(selScroll, selLp);

        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(true);
        chatList = column();
        chatList.setPadding(dp(10), dp(8), dp(10), dp(8));
        chatScroll.addView(chatList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(chatScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        chatStatusView = text(status, 11f, Ui.TEXT_DIM, false);
        chatStatusView.setSingleLine(true);
        chatStatusView.setEllipsize(TextUtils.TruncateAt.END);
        chatStatusView.setGravity(Gravity.CENTER);
        chatStatusView.setPadding(dp(12), dp(2), dp(12), dp(2));
        page.addView(chatStatusView, matchWrap());

        LinearLayout composer = row();
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(6), dp(4), dp(6), dp(8));

        LinearLayout inputPill = row();
        inputPill.setGravity(Gravity.CENTER_VERTICAL);
        inputPill.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 24f));
        inputPill.setPadding(dp(14), 0, dp(4), 0);
        chatInput = new EditText(this);
        chatInput.setHint("Message");
        chatInput.setTextColor(Ui.TEXT);
        chatInput.setHintTextColor(Ui.HINT);
        chatInput.setTextSize(15f);
        chatInput.setBackground(null);
        chatInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        chatInput.setMaxLines(5);
        chatInput.setMinHeight(dp(48));
        inputPill.addView(chatInput, weight(1f));
        inputPill.addView(iconButton(R.drawable.ic_att, "Attach", new Runnable() {
            @Override
            public void run() {
                if (rec != null) {
                    stopVoice(false);
                } else {
                    attachSheet();
                }
            }
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));
        inputPill.addView(iconButton(R.drawable.ic_cm, "Camera photo", new Runnable() {
            @Override
            public void run() {
                captureFlow();
            }
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout.LayoutParams pillParams = weight(1f);
        pillParams.rightMargin = dp(8);
        composer.addView(inputPill, pillParams);

        chatAction = new ImageView(this);
        chatAction.setImageResource(R.drawable.ic_mic);
        chatAction.setColorFilter(Ui.ON_ACCENT);
        chatAction.setScaleType(ImageView.ScaleType.FIT_CENTER);
        chatAction.setPadding(dp(12), dp(12), dp(12), dp(12));
        chatAction.setBackground(Ui.circle(Ui.ACCENT, 24f));
        chatAction.setContentDescription("Record or send");
        chatAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String value = chatInput.getText().toString().trim();
                if (rec != null) {
                    stopVoice(true);
                } else if (value.length() == 0) {
                    startVoice();
                } else if (session.ready()) {
                    chatInput.setText("");
                    String send = callReply.length() > 0
                            ? "Replying to: \"" + callReply + "\"\n" + value : value;
                    callReply = "";
                    session.sendText(send);
                } else {
                    say("Not connected yet. Text sends when both phones are linked.");
                }
            }
        });
        composer.addView(chatAction, new LinearLayout.LayoutParams(dp(48), dp(48)));
        chatInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (rec == null && chatAction != null) {
                    boolean hasText = s != null && s.toString().trim().length() > 0;
                    chatAction.setImageResource(hasText ? R.drawable.ic_snd : R.drawable.ic_mic);
                }
            }
        });
        page.addView(composer, matchWrap());
        showPage(page);
        refreshChat();
    }

    private void refreshChat() {
        if (chatList == null) {
            render();
            return;
        }
        String id = shownId;
        boolean live = session.connected() && id.equals(session.peerId());
        String name = session.displayName(id);
        if (chatNameView != null) {
            chatNameView.setText(name + (live && session.creator() ? " \u2726" : ""));
        }
        if (chatSubView != null) {
            chatSubView.setText((session.ready() ? "Encrypted \u00B7 Offline link"
                    : (session.running() ? "Securing the link..." : "Not connected \u00B7 works offline"))
                    + (netOnline ? " \u00B7 Internet online" : " \u00B7 Internet offline"));
        }
        chatList.removeAllViews();
        List<CallSession.Entry> entries = session.entries(id);
        shownEntries.clear();
        shownEntries.addAll(entries);
        if (!id.equals(selChatId)) {
            selChatId = id;
            selSet.clear();
            selEntry = -1;
        }
        java.util.Iterator<Integer> aliveIt = selSet.iterator();
        while (aliveIt.hasNext()) {
            if (aliveIt.next() >= entries.size()) {
                aliveIt.remove();
            }
        }
        if (selSet.isEmpty()) {
            selEntry = -1;
        }
        bubbleViews.clear();
        for (int i = 0; i < entries.size(); i++) {
            addBubble(chatList, entries.get(i), i);
        }
        List<CallSession.Pending> pending = session.pending();
        if (!pending.isEmpty()) {
            addPending(chatList, pending);
        }
        buildSelBar();
        if (chatList.getChildCount() == 0) {
            TextView empty = centered("No messages yet. Say hello or share a file \u2014 it works without internet.",
                    12.5f, Ui.TEXT_DIM);
            empty.setLineSpacing(dp(3), 1f);
            empty.setPadding(dp(20), dp(28), dp(20), dp(20));
            chatList.addView(empty, matchWrap());
        }
        if (chatScroll != null && selSet.isEmpty()) {
            chatScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (chatScroll != null && selSet.isEmpty()) {
                        chatScroll.fullScroll(View.FOCUS_DOWN);
                    }
                }
            });
        }
        if (chatAction != null && rec == null) {
            boolean hasText = chatInput != null && chatInput.getText().toString().trim().length() > 0;
            chatAction.setImageResource(hasText ? R.drawable.ic_snd : R.drawable.ic_mic);
        }
        autoPlayLatest(entries);
    }

    private boolean callAutoplay() {
        return getSharedPreferences("call_ui", MODE_PRIVATE).getBoolean("autoplay", false);
    }

    private void autoPlayLatest(List<CallSession.Entry> entries) {
        if (!callAutoplay() || entries.isEmpty()) {
            return;
        }
        CallSession.Entry last = entries.get(entries.size() - 1);
        if (last.out || last.kind != CallSession.FILE || !MediaFile.isVideo(last.name)
                || last.time <= lastAutoPlay || System.currentTimeMillis() - last.time > 120000L) {
            return;
        }
        File file = new File(last.path);
        if (!file.exists()) {
            return;
        }
        lastAutoPlay = last.time;
        openFile(file, last.name);
    }

    private void selectEntry(int index) {
        if (selSet.contains(index)) {
            selSet.remove(index);
        } else {
            selSet.add(index);
        }
        selEntry = index;
        if (selSet.isEmpty()) {
            selEntry = -1;
        }
        refreshChat();
    }

    private void clearSelection() {
        selSet.clear();
        selEntry = -1;
        refreshChat();
    }

    private void buildSelBar() {
        if (selBar == null) {
            return;
        }
        selBar.removeAllViews();
        java.util.Iterator<Integer> it = selSet.iterator();
        while (it.hasNext()) {
            if (it.next() >= shownEntries.size()) {
                it.remove();
            }
        }
        if (selSet.isEmpty()) {
            selEntry = -1;
            if (selScroll != null) {
                selScroll.setVisibility(View.GONE);
            }
            selBar.setVisibility(View.GONE);
            return;
        }
        boolean multi = selSet.size() > 1;
        if (multi) {
            if (selScroll != null) {
                selScroll.setVisibility(View.VISIBLE);
            }
            selBar.setVisibility(View.VISIBLE);
            fillSelBar(selBar, true);
        } else {
            if (selScroll != null) {
                selScroll.setVisibility(View.GONE);
            }
            selBar.setVisibility(View.GONE);
        }
    }

    /** Fills the action bar. Single selection has all actions; multi has shared actions. */
    private void fillSelBar(LinearLayout bar, final boolean multi) {
        if (!multi) {
            final int index = selSet.first();
            if (index >= shownEntries.size()) {
                return;
            }
            final CallSession.Entry entry = shownEntries.get(index);
            bar.addView(selAction(R.drawable.ic_reply, "Reply", Ui.TEXT, new Runnable() {
                @Override
                public void run() {
                    String quote = entry.text.length() > 0 ? entry.text : entry.name;
                    quote = quote.replace('\n', ' ').trim();
                    if (quote.length() > 80) {
                        quote = quote.substring(0, 80) + "\u2026";
                    }
                    callReply = quote;
                    clearSelection();
                    say("Reply ready. Type the answer and send.");
                    if (chatInput != null) {
                        chatInput.requestFocus();
                    }
                }
            }));
        }
        final StringBuilder copies = new StringBuilder();
        final java.util.ArrayList<Integer> ids = new java.util.ArrayList<Integer>();
        for (Integer idx : selSet) {
            if (idx >= shownEntries.size()) {
                continue;
            }
            CallSession.Entry each = shownEntries.get(idx);
            ids.add(idx);
            if (each.text != null && each.text.length() > 0) {
                if (copies.length() > 0) {
                    copies.append('\n');
                }
                copies.append(each.text);
            }
        }
        if (copies.length() > 0) {
            bar.addView(selAction(R.drawable.ic_copy, "Copy", Ui.TEXT, new Runnable() {
                @Override
                public void run() {
                    try {
                        android.content.ClipboardManager clipboard =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(
                                    android.content.ClipData.newPlainText("message", copies.toString()));
                            say("Copied.");
                        }
                    } catch (Exception e) {
                        say("Could not copy.");
                    }
                    clearSelection();
                }
            }));
        }
        bar.addView(selAction(R.drawable.ic_react, "React", Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                int[] picked = new int[ids.size()];
                for (int i = 0; i < ids.size(); i++) {
                    picked[i] = ids.get(i);
                }
                showReactPicker(picked);
            }
        }));
        if (!multi && !ids.isEmpty()) {
            final CallSession.Entry only = shownEntries.get(ids.get(0));
            if (only.path.length() > 0 && new File(only.path).exists()) {
                bar.addView(selAction(R.drawable.ic_save, "Save", Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        saveFile(new File(only.path), only.name);
                        clearSelection();
                    }
                }));
            }
        }
        bar.addView(selAction(R.drawable.ic_delete, "Delete", Ui.RED, new Runnable() {
            @Override
            public void run() {
                for (int i = ids.size() - 1; i >= 0; i--) {
                    session.deleteEntry(shownId, ids.get(i));
                }
                clearSelection();
            }
        }));
        bar.addView(selAction(R.drawable.ic_close, "Close", Ui.TEXT_DIM, new Runnable() {
            @Override
            public void run() {
                clearSelection();
            }
        }));
    }

    /** Icon over a small label, like the WhatsApp and Telegram message menu. */
    private View selAction(int iconRes, String label, int tint, final Runnable click) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setPadding(dp(4), dp(8), dp(4), dp(6));
        item.setClickable(true);
        item.setLayoutParams(new LinearLayout.LayoutParams(dp(62),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(tint);
        item.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView caption = text(label, 10.5f, tint, false);
        caption.setSingleLine(true);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, dp(3), 0, 0);
        item.addView(caption, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
        return item;
    }

    /** A small floating emoji strip just above the selected bubble(s). */
    private void showReactPicker(final int[] indexes) {
        if (indexes.length == 0) {
            return;
        }
        closeReactPicker();
        LinearLayout box = row();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.rounded(this, 0xFF231D1C, Ui.STROKE, 30f));
        box.setPadding(dp(8), dp(6), dp(8), dp(6));
        box.setElevation(dp(10));
        final String[] emojis = {"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02",
                "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDD25"};
        for (final String emoji : emojis) {
            TextView button = text(emoji, 26f, Ui.TEXT, false);
            button.setGravity(Gravity.CENTER);
            button.setPadding(dp(10), dp(8), dp(10), dp(8));
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int each : indexes) {
                        if (each < shownEntries.size()) {
                            session.reactEntry(shownId, each, emoji);
                        }
                    }
                    closeReactPicker();
                    clearSelection();
                }
            });
            box.addView(button);
        }
        boolean hasReact = false;
        for (int each : indexes) {
            if (each < shownEntries.size()) {
                CallSession.Entry entry = shownEntries.get(each);
                if (entry.react != null && entry.react.length() > 0) {
                    hasReact = true;
                }
            }
        }
        if (hasReact) {
            TextView remove = text("\u2715", 18f, Ui.TEXT_DIM, false);
            remove.setGravity(Gravity.CENTER);
            remove.setPadding(dp(12), dp(8), dp(12), dp(8));
            remove.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int each : indexes) {
                        if (each < shownEntries.size()) {
                            session.reactEntry(shownId, each, "");
                        }
                    }
                    closeReactPicker();
                    clearSelection();
                }
            });
            box.addView(remove);
        }
        final android.widget.PopupWindow popup = new android.widget.PopupWindow(box,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        popup.setOutsideTouchable(true);
        popup.setFocusable(true);
        callPopupElevation(popup);
        popup.setOnDismissListener(new android.widget.PopupWindow.OnDismissListener() {
            @Override
            public void onDismiss() {
                if (reactPopup == popup) {
                    reactPopup = null;
                }
            }
        });
        reactPopup = popup;
        View anchor = null;
        for (int i = indexes.length - 1; i >= 0 && anchor == null; i--) {
            anchor = bubbleViews.get(indexes[i]);
        }
        box.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        try {
            if (anchor != null) {
                int dx = (anchor.getWidth() - box.getMeasuredWidth()) / 2;
                popup.showAsDropDown(anchor, dx,
                        -(anchor.getHeight() + box.getMeasuredHeight() + dp(8)));
            } else {
                View fallback = selBar != null ? selBar : content;
                popup.showAtLocation(fallback, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(92));
            }
        } catch (Exception e) {
            reactPopup = null;
        }
    }

    private void callPopupElevation(android.widget.PopupWindow popup) {
        if (Build.VERSION.SDK_INT >= 21) {
            popup.setElevation(dp(12));
        }
    }

    private void closeReactPicker() {
        if (reactPopup != null) {
            try {
                reactPopup.dismiss();
            } catch (Exception e) {
                // Already closed.
            }
            reactPopup = null;
        }
    }

    private void addBubble(LinearLayout list, final CallSession.Entry entry, final int index) {
        if (entry.kind == CallSession.EVENT) {
            TextView event = text(entry.text, 11.5f, Ui.TEXT_DIM, false);
            event.setGravity(Gravity.CENTER);
            event.setPadding(dp(14), dp(6), dp(14), dp(6));
            list.addView(event, matchWrap());
            return;
        }
        final boolean out = entry.out;
        int fill = out ? Ui.ACCENT : Ui.SURFACE_ALT;
        int stroke = out ? Ui.ACCENT : Ui.STROKE;
        int ink = out ? Ui.ON_ACCENT : Ui.TEXT;
        int dim = out ? Ui.withAlpha(Ui.ON_ACCENT, 0.75f) : Ui.TEXT_DIM;
        final boolean chosen = selSet.contains(index);
        if (chosen) {
            fill = out ? 0xFF2F55B8 : 0xFF3A2E2A;
            stroke = 0xFFF4ECE6;
            dim = out ? Ui.withAlpha(Ui.ON_ACCENT, 0.9f) : Ui.TEXT;
        }
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int maxBubble = (int) (screenWidth * 0.78f);

        LinearLayout line = row();
        line.setGravity(out ? Gravity.END : Gravity.START);
        LinearLayout bubble = column();
        bubble.setBackground(Ui.rounded(this, fill, stroke, 16f));
        bubble.setPadding(dp(10), dp(8), dp(10), dp(6));
        bubble.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                selectEntry(index);
                return true;
            }
        });
        bubble.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!selSet.isEmpty()) {
                    selectEntry(index);
                }
            }
        });
        bubbleViews.put(index, bubble);

        if (entry.kind == CallSession.TEXT) {
            TextView message = text(entry.text, 15f, ink, false);
            // Long-press must select the message (like WhatsApp/Telegram), not the text.
            message.setTextIsSelectable(false);
            message.setLongClickable(false);
            message.setMaxWidth(maxBubble - dp(20));
            bubble.addView(message);
        } else if (entry.kind == CallSession.PHOTO) {
            final File file = new File(entry.path);
            ImageView picture = new ImageView(this);
            picture.setAdjustViewBounds(true);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setMaxWidth(maxBubble - dp(20));
            picture.setMaxHeight(dp(260));
            picture.setMinimumWidth(dp(160));
            picture.setMinimumHeight(dp(110));
            picture.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 10f));
            if (file.exists()) {
                loadThumb(picture, file, 480);
            } else {
                picture.setVisibility(View.GONE);
                TextView gone = text("Photo is not on this phone", 12.5f, dim, false);
                bubble.addView(gone);
            }
            picture.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!selSet.isEmpty()) {
                        selectEntry(index);
                        return;
                    }
                    showPhoto(entry);
                }
            });
            picture.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    selectEntry(index);
                    return true;
                }
            });
            bubble.addView(picture, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else if (entry.kind == CallSession.VOICE) {
            LinearLayout voiceRow = row();
            voiceRow.setGravity(Gravity.CENTER_VERTICAL);
            final TextView play = text("\u25B6", 18f, ink, false);
            play.setPadding(0, 0, dp(8), 0);
            final TextView label = text("Voice message \u00B7 " + CallUtil.voiceSeconds(entry.name) + "s",
                    14f, ink, false);
            View.OnClickListener listen = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!selSet.isEmpty()) {
                        selectEntry(index);
                        return;
                    }
                    playVoice(entry, play);
                }
            };
            play.setOnClickListener(listen);
            label.setOnClickListener(listen);
            voiceRow.addView(play);
            voiceRow.addView(label);
            voiceRow.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    selectEntry(index);
                    return true;
                }
            });
            bubble.addView(voiceRow);
        } else {
            final File file = new File(entry.path);
            final boolean video = MediaFile.isVideo(entry.name);
            if (video && file.exists()) {
                FrameLayout holder = new FrameLayout(this);
                ImageView picture = new ImageView(this);
                picture.setAdjustViewBounds(true);
                picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
                picture.setMaxWidth(maxBubble - dp(20));
                picture.setMaxHeight(dp(260));
                picture.setMinimumWidth(dp(160));
                picture.setMinimumHeight(dp(110));
                picture.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 10f));
                loadVideoThumb(picture, file, 480);
                holder.addView(picture, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView play = text("\u25B6", 20f, Ui.ON_ACCENT, true);
                play.setGravity(Gravity.CENTER);
                play.setBackground(Ui.circle(0xAA000000, 24f));
                play.setPadding(dp(12), dp(8), dp(12), dp(8));
                holder.addView(play, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER));
                holder.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!selSet.isEmpty()) {
                            selectEntry(index);
                            return;
                        }
                        openFile(file, entry.name);
                    }
                });
                holder.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        selectEntry(index);
                        return true;
                    }
                });
                bubble.addView(holder, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView clipName = text(entry.name, 11.5f, dim, false);
                clipName.setMaxLines(1);
                clipName.setEllipsize(TextUtils.TruncateAt.END);
                clipName.setPadding(dp(2), dp(4), dp(2), 0);
                bubble.addView(clipName);
            }
            if (!video || !file.exists()) {
            LinearLayout fileRow = row();
            fileRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView icon = text(video ? "\u25B6" : "\uD83D\uDCCE", 16f, ink, false);
            icon.setPadding(0, 0, dp(6), 0);
            LinearLayout labelBox = column();
            TextView label = text(entry.name, 14f, ink, false);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            labelBox.addView(label);
            if (video) {
                labelBox.addView(text("Video \u00B7 plays in EverythingMoe", 10.5f, dim, false));
            }
            fileRow.addView(icon);
            fileRow.addView(labelBox);
            fileRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!selSet.isEmpty()) {
                        selectEntry(index);
                        return;
                    }
                    if (video && file.exists()) {
                        openFile(file, entry.name);
                    } else {
                        fileSheet(entry);
                    }
                }
            });
            fileRow.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    selectEntry(index);
                    return true;
                }
            });
            bubble.addView(fileRow);
            }
        }
        if (entry.react != null && entry.react.length() > 0) {
            TextView reaction = text(entry.react, 13f, ink, false);
            reaction.setPadding(dp(2), dp(2), dp(2), 0);
            bubble.addView(reaction);
        }
        TextView time = text(CallSession.dayLabel(entry.time), 10f, dim, false);
        time.setGravity(Gravity.END);
        time.setPadding(0, dp(3), 0, 0);
        bubble.addView(time);
        LinearLayout.LayoutParams bubbleParams = wrap();
        bubbleParams.setMargins(dp(4), dp(3), dp(4), dp(3));
        line.addView(bubble, bubbleParams);
        if (chosen) {
            TextView tick = text("\u2713", 13f, Ui.ON_ACCENT, true);
            tick.setGravity(Gravity.CENTER);
            tick.setBackground(Ui.circle(Ui.ACCENT, 20f));
            tick.setPadding(dp(5), dp(3), dp(5), dp(3));
            LinearLayout.LayoutParams tickParams = wrap();
            tickParams.gravity = Gravity.CENTER_VERTICAL;
            tickParams.setMargins(dp(2), 0, dp(2), 0);
            if (out) {
                line.addView(tick, 0, tickParams);
            } else {
                line.addView(tick, tickParams);
            }
        }
        list.addView(line, matchWrap());
        if (chosen && selSet.size() == 1) {
            LinearLayout card = row();
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setBackground(Ui.rounded(this, 0xFF231D1C, Ui.STROKE, 26f));
            card.setPadding(dp(4), dp(2), dp(4), dp(2));
            card.setElevation(dp(8));
            fillSelBar(card, false);
            LinearLayout.LayoutParams cardLp = wrap();
            cardLp.setMargins(dp(2), dp(2), dp(2), dp(6));
            cardLp.gravity = out ? Gravity.END : Gravity.START;
            list.addView(card, cardLp);
        }
    }

    private View.OnLongClickListener saveAction(final CallSession.Entry entry) {
        return new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                File file = new File(entry.path);
                if (file.exists()) {
                    saveFile(file, entry.name);
                } else {
                    say("That file is not on this phone.");
                }
                return true;
            }
        };
    }

    private void addPending(LinearLayout list, List<CallSession.Pending> pending) {
        TextView heading = text("Waiting to send", 11.5f, Ui.TEXT_DIM, true);
        heading.setPadding(dp(4), dp(10), dp(4), dp(4));
        list.addView(heading, matchWrap());
        for (final CallSession.Pending item : pending) {
            LinearLayout pendingRow = row();
            pendingRow.setGravity(Gravity.CENTER_VERTICAL);
            pendingRow.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 12f));
            pendingRow.setPadding(dp(10), dp(8), dp(10), dp(8));
            TextView icon = text(iconFor(item.kind), 17f, Ui.TEXT, false);
            icon.setPadding(0, 0, dp(8), 0);
            pendingRow.addView(icon);
            TextView label = text(item.name, 13.5f, Ui.TEXT, false);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            pendingRow.addView(label, weight(1f));
            pendingRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (session.ready()) {
                        session.sendPending(item);
                        say("Sending " + item.name + "...");
                    } else {
                        say("Connect both phones first. It sends when both are ready.");
                    }
                }
            });
            pendingRow.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Pop.of(CallActivity.this).heading("Waiting file").body(item.name)
                            .action("Remove", Ui.RED, new Runnable() {
                                @Override
                                public void run() {
                                    item.file.delete();
                                    refreshChat();
                                }
                            })
                            .action("Cancel", Ui.TEXT_DIM, null).show();
                    return true;
                }
            });
            LinearLayout.LayoutParams params = matchWrap();
            params.setMargins(dp(2), dp(2), dp(2), dp(4));
            list.addView(pendingRow, params);
        }
    }

    private void chatOptions() {
        final String id = shownId;
        if (id.length() == 0) {
            return;
        }
        final String name = session.displayName(id);
        final boolean blocked = session.blocked().contains(id);
        Pop sheet = Pop.of(this).heading(name);
        if (session.peerId().length() > 0 && session.peerId().equals(id)) {
            sheet.body(session.peerBio().length() > 0 ? session.peerBio()
                    : "Connected offline partner.\nID: " + session.peerId());
            sheet.extra(face(session.peerPhoto(), session.peerName(), 72));
        } else {
            sheet.body("Saved chat on this phone.\nID: " + id);
        }
        sheet.action(callAutoplay() ? "Autoplay videos: On" : "Autoplay videos: Off",
                Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        getSharedPreferences("call_ui", MODE_PRIVATE).edit()
                                .putBoolean("autoplay", !callAutoplay()).apply();
                        say(callAutoplay() ? "Autoplay is on. New videos open by themselves."
                                : "Autoplay is off.");
                    }
                });
        sheet.action(blocked ? "Unblock " + name : "Block " + name,
                        blocked ? Ui.ACCENT : Ui.RED, new Runnable() {
                            @Override
                            public void run() {
                                session.setBlocked(id, name, !blocked);
                                say(blocked ? "Unblocked " + name + "." : "Blocked " + name + ".");
                                if (!blocked) {
                                    shownId = "";
                                    render();
                                }
                            }
                        })
                .action("Delete chat", Ui.RED, new Runnable() {
                    @Override
                    public void run() {
                        confirmDeleteChat(id, name);
                    }
                })
                .action("Cancel", Ui.TEXT_DIM, null)
                .show();
    }

    private void peerCard() {
        if (session.peerId().length() == 0) {
            return;
        }
        final boolean blocked = session.blocked().contains(session.peerId());
        Pop sheet = Pop.of(this).heading(session.peerName());
        sheet.body((session.peerBio().length() > 0 ? session.peerBio() + "\n\n" : "")
                + "ID: " + session.peerId());
        sheet.extra(face(session.peerPhoto(), session.peerName(), 72));
        sheet.action(blocked ? "Unblock" : "Block", blocked ? Ui.ACCENT : Ui.RED, new Runnable() {
            @Override
            public void run() {
                session.setBlocked(session.peerId(), session.peerName(), !blocked);
                say(blocked ? "Unblocked." : "Blocked.");
            }
        }).action("Close", Ui.TEXT_DIM, null).show();
    }

    // ------------------------------------------------------------ attachments and capture

    private void attachSheet() {
        if (floating) {
            say("Dock the floating window first to attach files.");
            return;
        }
        hideKeyboard();
        LinearLayout grid = row();
        grid.setPadding(0, dp(4), 0, dp(8));
        final Pop sheet = Pop.of(this).heading("Attach");
        final Pop[] holder = {sheet};
        String[] labels = {"Camera", "Photos", "Video", "File", "Screen"};
        int[] icons = {R.drawable.call_photo, R.drawable.call_gallery, R.drawable.call_video,
                R.drawable.call_file, R.drawable.call_screen};
        final Runnable[] actions = {
                new Runnable() {
                    @Override
                    public void run() {
                        captureFlow();
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        pick("image/*", REQ_PICK_PHOTO);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        pick("video/*", REQ_PICK_VIDEO);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        pick("*/*", REQ_PICK_FILE);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        if (session.connected()) {
                            startCast();
                        } else {
                            say("Connect to a partner first to start offline Screen Share.");
                        }
                    }
                }
        };
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setColorFilter(Ui.TEXT);
            icon.setPadding(dp(12), dp(12), dp(12), dp(12));
            icon.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 18f));
            item.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
            TextView label = text(labels[i], 11.5f, Ui.TEXT, false);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setPadding(0, dp(4), 0, 0);
            item.addView(label);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    holder[0].dismiss();
                    actions[index].run();
                }
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            params.setMargins(dp(3), dp(2), dp(3), dp(2));
            grid.addView(item, params);
        }
        sheet.extra(grid).action("Cancel", Ui.TEXT_DIM, null);
        sheet.show();
    }

    private void pick(String mime, int code) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        try {
            startActivityForResult(Intent.createChooser(intent, "Choose"), code);
        } catch (Exception e) {
            say("No file picker found on this phone.");
        }
    }

    private void captureFlow() {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            capturePhoto();
        } else {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
        }
    }

    private void capturePhoto() {
        try {
            File folder = new File(getCacheDir(), "call");
            folder.mkdirs();
            File target = new File(folder, "shot_" + System.currentTimeMillis() + ".jpg");
            shotUri = SavedFiles.uriFor(this, target);
            Intent take = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            take.putExtra(MediaStore.EXTRA_OUTPUT, shotUri);
            take.setClipData(ClipData.newRawUri("", shotUri));
            take.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(take, REQ_CAPTURE);
        } catch (Exception e) {
            say("No camera app found.");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFY) {
            if (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                say("Notifications are off. Allow them in Settings to see messages and calls.");
            }
            return;
        }
        if (requestCode == REQ_PERMISSION_FIND) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                find();
            } else {
                say("Permission is needed to find nearby phones. Allow Nearby devices (or Location) in Settings.");
            }
            return;
        }
        boolean all = grantResults.length > 0;
        for (int value : grantResults) {
            all &= value == PackageManager.PERMISSION_GRANTED;
        }
        if (!all) {
            say("Permission is needed. Allow it in Settings > Apps > EverythingMoe.");
            return;
        }
        if (requestCode == 9) {
            calls.call(false);
        } else if (requestCode == 10) {
            calls.call(true);
        } else if (requestCode == 11) {
            calls.accept();
        } else if (requestCode == REQ_VOICE) {
            say("Microphone is ready. Tap the mic again to record a voice message.");
        } else if (requestCode == REQ_CAMERA) {
            capturePhoto();
        }
    }

    @Override
    protected void onActivityResult(final int requestCode, int resultCode, final Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) {
            if (requestCode == REQ_CAPTURE) {
                shotUri = null;
            }
            return;
        }
        if (requestCode == REQ_CAPTURE) {
            final Uri shot = shotUri;
            shotUri = null;
            if (shot == null) {
                say("Could not read the photo.");
                return;
            }
            final String name = "photo_" + System.currentTimeMillis() + ".jpg";
            Bg.start(new Runnable() {
                @Override
                public void run() {
                    session.deliver(CallSession.PHOTO, name, shot);
                }
            });
            return;
        }
        if (requestCode == REQ_CAST) {
            if (data == null) {
                say("Screen share was not allowed.");
                return;
            }
            Intent service = new Intent(this, CallCastService.class);
            service.putExtra("result", resultCode);
            service.putExtra(CallCastService.EXTRA_DATA, data);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(service);
            } else {
                startService(service);
            }
            return;
        }
        final Uri uri = data == null ? null : data.getData();
        if (uri == null) {
            return;
        }
        if (requestCode == REQ_AVATAR) {
            saveAvatar(uri);
            return;
        }
        if (requestCode == REQ_PICK_PHOTO || requestCode == REQ_PICK_VIDEO || requestCode == REQ_PICK_FILE) {
            final byte kind = requestCode == REQ_PICK_PHOTO ? CallSession.PHOTO : CallSession.FILE;
            Bg.start(new Runnable() {
                @Override
                public void run() {
                    handlePicked(kind, uri, null);
                }
            });
        }
    }

    private void handlePicked(byte kind, Uri uri, String forcedName) {
        String name = forcedName;
        if (name == null) {
            name = displayName(uri);
        }
        name = CallUtil.safeName(name, kind == CallSession.PHOTO ? "photo.jpg" : "file");
        if (name.length() > 80) {
            name = name.substring(name.length() - 80);
        }
        session.deliver(kind, name, uri);
    }

    private String displayName(Uri uri) {
        String name = null;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int at = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (at >= 0) {
                    name = cursor.getString(at);
                }
            }
        } catch (Exception e) {
            name = null;
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception e) {
                    // The picker cursor is already closed.
                }
            }
        }
        if (name == null || name.length() == 0) {
            String last = uri.getLastPathSegment();
            name = last == null || last.length() == 0 ? "file" : last;
            int cut = name.lastIndexOf(':');
            if (cut >= 0 && cut < name.length() - 1) {
                name = name.substring(cut + 1);
            }
        }
        return name;
    }

    // ------------------------------------------------------------ voice messages

    private File voiceFile(String name) {
        File folder = session.voiceDir();
        folder.mkdirs();
        return new File(folder, name);
    }

    private void startVoice() {
        if (floating) {
            say("Dock the floating window first to record a voice message.");
            return;
        }
        if (!session.ready()) {
            say("Connect both phones first. Voice messages need the offline link.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_VOICE);
            return;
        }
        if (rec != null) {
            return;
        }
        try {
            rec = new MediaRecorder();
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            rec.setAudioEncodingBitRate(64000);
            rec.setAudioSamplingRate(44100);
            rec.setOutputFile(voiceFile("tmp.m4a").getPath());
            rec.prepare();
            rec.start();
            recStart = System.currentTimeMillis();
            amps.setLength(0);
            sample = new Runnable() {
                @Override
                public void run() {
                    if (rec == null) {
                        return;
                    }
                    int amplitude = 0;
                    try {
                        amplitude = rec.getMaxAmplitude();
                    } catch (RuntimeException e) {
                        amplitude = 0;
                    }
                    amps.append((char) (Math.min(9,
                            (int) (Math.sqrt(amplitude / 32767.0d) * 10.0d)) + '0'));
                    content.postDelayed(this, 200L);
                }
            };
            content.postDelayed(sample, 200L);
            if (chatAction != null) {
                chatAction.setImageResource(R.drawable.ic_snd);
            }
            if (chatInput != null) {
                chatInput.setHint("Recording\u2026 attach cancels");
                chatInput.setEnabled(false);
            }
            say("Recording voice message... Tap the send button to finish.");
        } catch (Exception e) {
            if (rec != null) {
                rec.release();
            }
            rec = null;
            say("Could not start recording.");
        }
    }

    private void stopVoice(boolean send) {
        if (rec == null) {
            return;
        }
        final MediaRecorder recorder = rec;
        rec = null;
        if (sample != null) {
            content.removeCallbacks(sample);
        }
        if (chatInput != null) {
            chatInput.setHint("Message");
            chatInput.setEnabled(true);
        }
        if (chatAction != null) {
            chatAction.setImageResource(R.drawable.ic_mic);
        }
        boolean good = send;
        try {
            recorder.stop();
        } catch (Exception e) {
            good = false;
        }
        recorder.release();
        File tmp = voiceFile("tmp.m4a");
        if (good && tmp.exists() && tmp.length() > 0) {
            long seconds = Math.max(1L, (System.currentTimeMillis() - recStart) / 1000L);
            StringBuilder wave = new StringBuilder();
            for (int i = 0; i < 30 && amps.length() > 0; i++) {
                wave.append(amps.charAt((amps.length() * i) / 30));
            }
            String name = "voice_" + seconds + "_" + wave + "_" + System.currentTimeMillis() + ".m4a";
            final File target = voiceFile(name);
            if (tmp.renameTo(target)) {
                session.deliver(CallSession.VOICE, name, Uri.fromFile(target));
            }
        } else {
            tmp.delete();
        }
    }

    private void playVoice(final CallSession.Entry entry, final TextView play) {
        stopVoicePlay();
        final File file = new File(entry.path);
        if (!file.exists()) {
            say("That voice message is not on this phone.");
            return;
        }
        try {
            player = new MediaPlayer();
            player.setDataSource(file.getPath());
            player.prepare();
            player.start();
            play.setText("\u25A0");
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    play.setText("\u25B6");
                    stopVoicePlay();
                }
            });
        } catch (Exception e) {
            stopVoicePlay();
            say("Could not play this voice message.");
        }
    }

    private void stopVoicePlay() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception e) {
                // The player was already released.
            }
            player = null;
        }
    }

    // ------------------------------------------------------------ view, open, save

    private void loadThumb(final ImageView view, final File file, final int maxSide) {
        Bg.image(new Runnable() {
            @Override
            public void run() {
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(file.getPath(), bounds);
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        return;
                    }
                    int sample = 1;
                    while (Math.max(bounds.outWidth, bounds.outHeight) / sample > maxSide) {
                        sample *= 2;
                    }
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = sample;
                    final Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
                    if (bitmap == null) {
                        return;
                    }
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (view.getParent() != null) {
                                view.setImageBitmap(bitmap);
                            }
                        }
                    });
                } catch (Exception e) {
                    // The picture stays as a placeholder.
                }
            }
        });
    }

    private void loadVideoThumb(final ImageView view, final File file, final int maxSide) {
        Bg.image(new Runnable() {
            @Override
            public void run() {
                android.media.MediaMetadataRetriever retriever =
                        new android.media.MediaMetadataRetriever();
                try {
                    retriever.setDataSource(file.getAbsolutePath());
                    final Bitmap bitmap = retriever.getFrameAtTime(0);
                    if (bitmap != null) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                if (view.getParent() != null) {
                                    view.setImageBitmap(bitmap);
                                }
                            }
                        });
                    }
                } catch (Exception e) {
                    // The video stays as a placeholder.
                } finally {
                    try {
                        retriever.release();
                    } catch (Exception e) {
                        // Already released.
                    }
                }
            }
        });
    }

    private void showPhoto(final CallSession.Entry entry) {
        final File file = new File(entry.path);
        if (!file.exists()) {
            say("That photo is not on this phone.");
            return;
        }
        Bg.image(new Runnable() {
            @Override
            public void run() {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getPath(), bounds);
                int sample = 1;
                while (Math.max(bounds.outWidth, bounds.outHeight) / sample > 1200) {
                    sample *= 2;
                }
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sample;
                final Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
                if (bitmap == null) {
                    say("Could not open that photo.");
                    return;
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!alive()) {
                            return;
                        }
                        ImageView preview = new ImageView(CallActivity.this);
                        preview.setAdjustViewBounds(true);
                        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        preview.setImageBitmap(bitmap);
                        Pop.of(CallActivity.this).heading(entry.name).extra(preview)
                                .action("Save to Downloads", Ui.ACCENT, new Runnable() {
                                    @Override
                                    public void run() {
                                        saveFile(file, entry.name);
                                    }
                                })
                                .action("Close", Ui.TEXT_DIM, null).show();
                    }
                });
            }
        });
    }

    private void fileSheet(final CallSession.Entry entry) {
        final File file = new File(entry.path);
        if (!file.exists()) {
            say("That file is not on this phone.");
            return;
        }
        Pop.of(this).heading(entry.name)
                .body(sizeLabel(file.length()))
                .action("Open in EverythingMoe", Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        openFile(file, entry.name);
                    }
                })
                .action("Save to Downloads", Ui.ACCENT, new Runnable() {
                    @Override
                    public void run() {
                        saveFile(file, entry.name);
                    }
                })
                .action("Cancel", Ui.TEXT_DIM, null).show();
    }

    private static String sizeLabel(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1048576) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    /** Opens a shared file in this app: video and sound in its players, the rest in its viewer. */
    private void openFile(File file, String name) {
        try {
            FileOpen.open(this, Uri.fromFile(file), mimeOf(name), name, file);
        } catch (Exception openError) {
            say("Could not open this file in EverythingMoe. Save it to Downloads, then open it there.");
        }
    }

    private String mimeOf(String name) {
        String lower = name == null ? "" : name.toLowerCase(Locale.US);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".mp4")) {
            return "video/mp4";
        }
        if (lower.endsWith(".m4a")) {
            return "audio/mp4";
        }
        if (lower.endsWith(".wav")) {
            return "audio/wav";
        }
        if (lower.endsWith(".mp3")) {
            return "audio/mpeg";
        }
        if (lower.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (lower.endsWith(".txt")) {
            return "text/plain";
        }
        if (lower.endsWith(".zip")) {
            return "application/zip";
        }
        return "application/octet-stream";
    }

    private void saveFile(final File file, final String displayName) {
        if (!file.exists()) {
            say("That file is not on this phone.");
            return;
        }
        final String name = CallUtil.safeName(displayName, file.getName());
        Bg.start(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues values = new ContentValues();
                        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name));
                        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                                android.os.Environment.DIRECTORY_DOWNLOADS + "/EverythingMoe");
                        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                        Uri target = getContentResolver().insert(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                        if (target == null) {
                            say("Could not save the file.");
                            return;
                        }
                        OutputStream out = getContentResolver().openOutputStream(target);
                        if (out == null) {
                            getContentResolver().delete(target, null, null);
                            say("Could not save the file.");
                            return;
                        }
                        try {
                            copy(new FileInputStream(file), out);
                        } finally {
                            out.close();
                        }
                        ContentValues done = new ContentValues();
                        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                        getContentResolver().update(target, done, null, null);
                        say("Saved to Downloads/EverythingMoe.");
                    } else {
                        File folder = MediaItem.downloadsFolder(CallActivity.this);
                        if (folder == null) {
                            folder = getExternalFilesDir(null);
                        }
                        if (folder == null) {
                            say("Could not save the file.");
                            return;
                        }
                        folder.mkdirs();
                        File target = CallUtil.unique(folder, name);
                        OutputStream out = new FileOutputStream(target);
                        try {
                            copy(new FileInputStream(file), out);
                        } finally {
                            out.close();
                        }
                        try {
                            MediaScannerConnection.scanFile(CallActivity.this,
                                    new String[]{target.getAbsolutePath()}, null, null);
                        } catch (Throwable scanError) {
                            // The file is saved even without a media scan.
                        }
                        say("Saved: " + target.getPath());
                    }
                } catch (Exception e) {
                    say("Could not save the file.");
                }
            }
        });
    }

    private void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[262144];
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
                // The input stream is spent.
            }
        }
    }

    // ------------------------------------------------------------ profile and avatar

    View face(byte[] photo, String name, int sizeDp) {
        int size = dp(sizeDp);
        FrameLayout frame = new FrameLayout(this);
        frame.setContentDescription(name);
        Bitmap bitmap = photo == null || photo.length == 0 ? null
                : BitmapFactory.decodeByteArray(photo, 0, photo.length);
        if (bitmap != null) {
            ImageView image = new ImageView(this);
            image.setImageBitmap(bitmap);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setBackground(Ui.circle(0xFF2A3442, sizeDp / 2f));
            frame.addView(image, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            String initial = name == null || name.trim().length() == 0 ? "?"
                    : name.trim().substring(0, 1).toUpperCase(Locale.US);
            TextView letter = text(initial, Math.max(14f, sizeDp * 0.4f), 0xFFFFFFFF, true);
            letter.setGravity(Gravity.CENTER);
            letter.setBackground(Ui.circle(Ui.paletteColor(name == null ? "Float User" : name), sizeDp / 2f));
            frame.addView(letter, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        frame.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return frame;
    }

    private void renderProfile() {
        profileOpen = true;
        shownId = "";
        LinearLayout page = column();
        page.setBackground(Ui.background(this));

        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(8), dp(12), dp(8));
        TextView back = text("\u2190", 22f, Ui.TEXT, false);
        back.setPadding(dp(10), dp(4), dp(10), dp(4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideKeyboard();
                profileOpen = false;
                render();
            }
        });
        top.addView(back);
        top.addView(text("Profile", 20f, Ui.TEXT, true), weight(1f));
        page.addView(top, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout col = column();
        col.setPadding(dp(16), dp(8), dp(16), dp(28));
        scroll.addView(col, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout headCard = ManagerUi.card(this);
        LinearLayout head = column();
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(dp(16), dp(18), dp(16), dp(16));
        View photo = face(session.myPhoto(), session.myName(), 96);
        photo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("image/*", REQ_AVATAR);
            }
        });
        head.addView(photo, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView synced = text(Profiles.googleConnected(this)
                ? "Synced with Google account \u00B7 " + Profiles.googleEmail(this)
                : "Synced with app profile", 11.5f, Ui.TEXT_DIM, false);
        synced.setGravity(Gravity.CENTER);
        synced.setPadding(0, dp(8), 0, 0);
        head.addView(synced);
        TextView tap = text("Tap the photo to change it", 11.5f, Ui.TEXT_DIM, false);
        tap.setPadding(0, dp(4), 0, dp(12));
        head.addView(tap);
        String profileName = Profiles.customName(this) || Profiles.googleConnected(this)
                ? Profiles.name(this) : "";
        final EditText nameField = editText("Display name", profileName,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 40);
        nameField.setGravity(Gravity.CENTER);
        nameField.setSingleLine(true);
        head.addView(nameField, matchWrap());
        final EditText bioField = editText("Bio", session.myBio(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 120);
        bioField.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bioParams = matchWrap();
        bioParams.topMargin = dp(10);
        head.addView(bioField, bioParams);
        TextView save = pill("Save profile", Ui.ACCENT, Ui.ACCENT, Ui.ON_ACCENT, new Runnable() {
            @Override
            public void run() {
                session.setProfile(nameField.getText().toString(), bioField.getText().toString());
                profilesSeen = Profiles.version(CallActivity.this);
                hideKeyboard();
                say("Profile saved.");
            }
        });
        LinearLayout.LayoutParams saveParams = matchWrap();
        saveParams.topMargin = dp(12);
        head.addView(save, saveParams);
        headCard.addView(head, matchWrap());
        col.addView(headCard, matchWrap());

        TextView blockedTitle = text("Blocked users", 15f, Ui.TEXT, true);
        blockedTitle.setPadding(0, dp(16), 0, dp(6));
        col.addView(blockedTitle);
        LinearLayout blockedCard = ManagerUi.card(this);
        Set<String> blocked = session.blocked();
        if (blocked.isEmpty()) {
            TextView none = text("No one is blocked.", 12.5f, Ui.TEXT_DIM, false);
            none.setPadding(dp(14), dp(12), dp(14), dp(12));
            blockedCard.addView(none, matchWrap());
        } else {
            for (final String id : blocked) {
                final String name = session.blockedName(id);
                LinearLayout blockRow = row();
                blockRow.setGravity(Gravity.CENTER_VERTICAL);
                blockRow.setPadding(dp(12), dp(8), dp(8), dp(8));
                blockRow.addView(face(null, name, 40), new LinearLayout.LayoutParams(dp(40), dp(40)));
                TextView label = text(name, 14.5f, Ui.TEXT, false);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams labelParams = weight(1f);
                labelParams.leftMargin = dp(10);
                blockRow.addView(label, labelParams);
                blockRow.addView(pill("Unblock", Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        session.setBlocked(id, name, false);
                        say("Unblocked " + name + ".");
                        renderProfile();
                    }
                }), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
                ManagerUi.addRow(blockedCard, blockRow);
            }
        }
        col.addView(blockedCard, matchWrap());

        TextView recTitle = text("Call recordings", 15f, Ui.TEXT, true);
        recTitle.setPadding(0, dp(16), 0, dp(6));
        col.addView(recTitle);
        LinearLayout recCard = ManagerUi.card(this);
        File[] files = session.recordingsDir().listFiles();
        if (files == null || files.length == 0) {
            TextView none = text("No recordings yet. Record an audio or video call from the call screen.",
                    12.5f, Ui.TEXT_DIM, false);
            none.setLineSpacing(dp(3), 1f);
            none.setPadding(dp(14), dp(12), dp(14), dp(12));
            recCard.addView(none, matchWrap());
        } else {
            List<File> sorted = new ArrayList<File>(Arrays.asList(files));
            Collections.sort(sorted, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (final File file : sorted) {
                if (!file.isFile()) {
                    continue;
                }
                LinearLayout recRow = row();
                recRow.setGravity(Gravity.CENTER_VERTICAL);
                recRow.setPadding(dp(12), dp(9), dp(8), dp(9));
                TextView icon = text(file.getName().endsWith(".mp4") ? "\uD83C\uDFAC" : "\uD83C\uDF99",
                        19f, Ui.TEXT, false);
                icon.setPadding(0, 0, dp(8), 0);
                recRow.addView(icon);
                LinearLayout info = column();
                String stamp = new SimpleDateFormat("d MMM, h:mm a", Locale.US)
                        .format(new Date(file.lastModified()));
                info.addView(text((file.getName().endsWith(".mp4") ? "Video call" : "Audio call")
                        + " \u00B7 " + stamp, 14f, Ui.TEXT, false));
                info.addView(text(sizeLabel(file.length()), 11.5f, Ui.TEXT_DIM, false));
                recRow.addView(info, weight(1f));
                recRow.addView(pill("Export", Ui.SURFACE_ALT, Ui.STROKE, Ui.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        saveFile(file, file.getName());
                    }
                }), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)));
                recRow.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        Menus.confirm(CallActivity.this, "Delete recording?",
                                "This removes " + file.getName() + " from this phone.",
                                "Delete", new Runnable() {
                                    @Override
                                    public void run() {
                                        file.delete();
                                        renderProfile();
                                    }
                                });
                        return true;
                    }
                });
                ManagerUi.addRow(recCard, recRow);
            }
        }
        col.addView(recCard, matchWrap());

        showPage(page);
    }

    private void saveAvatar(final Uri uri) {
        Bg.start(new Runnable() {
            @Override
            public void run() {
                Profiles.copyPhoto(CallActivity.this, uri);
                final boolean saved = Profiles.hasPhoto(CallActivity.this);
                session.syncProfileFromApp();
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!alive()) {
                            return;
                        }
                        if (saved) {
                            profilesSeen = Profiles.version(CallActivity.this);
                            say("Profile photo saved.");
                            renderProfile();
                        } else {
                            say("Could not read that image.");
                        }
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------ screen share

    private void startCast() {
        if (floating) {
            front();
            dock();
        }
        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (manager == null) {
            say("Screen share is not supported on this phone.");
            return;
        }
        startActivityForResult(manager.createScreenCaptureIntent(), REQ_CAST);
    }

    /** Called by CallCastService after it has become a foreground service. */
    void startCapture(int resultCode, Intent data) {
        if (!alive() || casting) {
            return;
        }
        try {
            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (manager == null) {
                throw new IOException("no projection service");
            }
            projection = manager.getMediaProjection(resultCode, data);
            if (projection == null) {
                throw new IOException("no projection");
            }
            projection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            stopCast(false);
                        }
                    });
                }
            }, main);
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            final int width = 480;
            int height = (metrics.heightPixels * width) / Math.max(1, metrics.widthPixels);
            if (height <= 0) {
                height = 480;
            }
            if (height % 2 != 0) {
                height++;
            }
            final int frameHeight = height;
            frameReader = ImageReader.newInstance(width, frameHeight, PixelFormat.RGBA_8888, 2);
            castThread = new HandlerThread("em-cast");
            castThread.start();
            Handler castHandler = new Handler(castThread.getLooper());
            frameReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                long last;

                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image image = null;
                    try {
                        image = reader.acquireLatestImage();
                        if (image == null || !casting || castInFlight
                                || System.currentTimeMillis() - last < 250L) {
                            return;
                        }
                        last = System.currentTimeMillis();
                        Image.Plane plane = image.getPlanes()[0];
                        int pixelStride = plane.getPixelStride();
                        int rowStride = plane.getRowStride();
                        int rawWidth = rowStride / Math.max(1, pixelStride);
                        Bitmap raw = Bitmap.createBitmap(rawWidth, frameHeight, Bitmap.Config.ARGB_8888);
                        raw.copyPixelsFromBuffer(plane.getBuffer());
                        Bitmap frame = rawWidth == width ? raw
                                : Bitmap.createBitmap(raw, 0, 0, width, frameHeight);
                        ByteArrayOutputStream out = new ByteArrayOutputStream();
                        frame.compress(Bitmap.CompressFormat.JPEG, 55, out);
                        if (frame != raw) {
                            frame.recycle();
                        }
                        raw.recycle();
                        if (session.sendScreen(out.toByteArray())) {
                            castInFlight = true;
                        }
                    } catch (Exception e) {
                        castInFlight = false;
                    } finally {
                        if (image != null) {
                            image.close();
                        }
                    }
                }
            }, castHandler);
            vd = projection.createVirtualDisplay("everythingmoe-cast", width, frameHeight,
                    metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    frameReader.getSurface(), null, castHandler);
            casting = true;
            castInFlight = false;
            showCastBar();
            say("Sharing your screen. Tap Stop screen share to end it.");
        } catch (Exception e) {
            say("Screen share could not start.");
            stopCast(false);
        }
    }

    private void showCastBar() {
        if (castStop != null) {
            return;
        }
        castStop = text("\u25A0 Stop screen share", 13f, Ui.ON_ACCENT, true);
        castStop.setGravity(Gravity.CENTER);
        castStop.setBackground(Ui.rounded(this, 0xFFD93F45, 0xFFFF8E92, 24f));
        castStop.setPadding(dp(18), dp(12), dp(18), dp(12));
        castStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopCast(true);
            }
        });
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = dp(90);
        shell.addView(castStop, params);
    }

    private void stopCast(boolean tellPeer) {
        boolean was = casting;
        casting = false;
        castInFlight = false;
        if (tellPeer && was && session.connected()) {
            session.sendScreen(new byte[0]);
        }
        VirtualDisplay display = vd;
        vd = null;
        if (display != null) {
            display.release();
        }
        ImageReader reader = frameReader;
        frameReader = null;
        if (reader != null) {
            reader.close();
        }
        HandlerThread thread = castThread;
        castThread = null;
        if (thread != null) {
            thread.quitSafely();
        }
        MediaProjection stop = projection;
        projection = null;
        if (stop != null) {
            stop.stop();
        }
        if (castStop != null) {
            ViewGroup parent = (ViewGroup) castStop.getParent();
            if (parent != null) {
                parent.removeView(castStop);
            }
            castStop = null;
        }
        stopService(new Intent(this, CallCastService.class));
    }

    private void showFrame(byte[] jpeg) {
        if (!alive()) {
            return;
        }
        if (jpeg == null || jpeg.length == 0) {
            dismissFrame();
            return;
        }
        if (frameBusy) {
            return;
        }
        frameBusy = true;
        final byte[] copy = jpeg;
        Bg.image(new Runnable() {
            @Override
            public void run() {
                final Bitmap bitmap = BitmapFactory.decodeByteArray(copy, 0, copy.length);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        frameBusy = false;
                        if (!alive() || bitmap == null) {
                            return;
                        }
                        if (framePop == null) {
                            if (floating) {
                                front();
                                dock();
                            }
                            framePop = new Dialog(CallActivity.this,
                                    android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                            frameView = new ImageView(CallActivity.this);
                            frameView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                            frameView.setBackgroundColor(0xFF000000);
                            frameView.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    dismissFrame();
                                }
                            });
                            FrameLayout frameWrap = new FrameLayout(CallActivity.this);
                            frameWrap.addView(frameView, new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                            TextView stopWatch = text("\u25A0 Stop watching", 13f, Ui.ON_ACCENT, true);
                            stopWatch.setGravity(Gravity.CENTER);
                            stopWatch.setBackground(Ui.rounded(CallActivity.this,
                                    0xFFD93F45, 0xFFFF8E92, 24f));
                            stopWatch.setPadding(dp(18), dp(12), dp(18), dp(12));
                            stopWatch.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    dismissFrame();
                                    if (session.connected()) {
                                        session.sendScreen(new byte[0]);
                                    }
                                    if (casting) {
                                        stopCast(false);
                                    }
                                }
                            });
                            FrameLayout.LayoutParams stopLp = new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                            stopLp.bottomMargin = dp(70);
                            frameWrap.addView(stopWatch, stopLp);
                            framePop.setContentView(frameWrap);
                            framePop.setCancelable(true);
                            framePop.setOnDismissListener(new DialogInterface.OnDismissListener() {
                                @Override
                                public void onDismiss(DialogInterface dialog) {
                                    if (framePop == dialog) {
                                        framePop = null;
                                        frameView = null;
                                    }
                                }
                            });
                            framePop.show();
                            Window window = framePop.getWindow();
                            if (window != null) {
                                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT);
                            }
                        }
                        if (frameView != null) {
                            frameView.setImageBitmap(bitmap);
                        }
                    }
                });
            }
        });
    }

    private void dismissFrame() {
        if (framePop != null) {
            Dialog dialog = framePop;
            framePop = null;
            frameView = null;
            dialog.dismiss();
        }
    }

    // ------------------------------------------------------------ floating chat heads

    private String headPeer() {
        if (shownId.length() > 0) {
            return shownId;
        }
        if (session.peerId().length() > 0) {
            return session.peerId();
        }
        if (session.lastPeerId().length() > 0) {
            return session.lastPeerId();
        }
        return session.recentChatId();
    }

    private ChatHead findHead(String peerId) {
        String id = CallUtil.safeId(peerId);
        for (ChatHead head : heads) {
            if (head.peerId.equals(id)) {
                return head;
            }
        }
        return null;
    }

    /** Float button: opens the floating chat window and adds a chat head for that chat. */
    private void floatAsChatHead() {
        if (floating) {
            String peer = headPeer();
            if (peer.length() == 0) {
                say("Open a chat first, then tap Float to add its chat head.");
                return;
            }
            shownId = peer;
            profileOpen = false;
            render();
            showOverlay();
            addChatHead(peer, 0);
            return;
        }
        String peer = headPeer();
        if (peer.length() == 0) {
            say("Open a chat first, then tap Float to make a floating chat.");
            return;
        }
        shownId = peer;
        profileOpen = false;
        render();
        floatUp();
        if (!floating) {
            return;
        }
        addChatHead(peer, 0);
        say("Floating chat is on. Tap Chats to pick another chat; each chat has its own chat head.");
    }

    private void floatUp() {
        if (floating) {
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Pop.of(this).heading("Allow floating chat")
                    .body("On the next screen, allow EverythingMoe to display over other apps. Then tap Float again.")
                    .action("Open settings", Ui.ACCENT, new Runnable() {
                        @Override
                        public void run() {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .action("Cancel", Ui.TEXT_DIM, null)
                    .show();
            return;
        }
        if (wm == null) {
            say("Floating chat is not supported on this phone.");
            return;
        }
        hideKeyboard();
        Intent floatService = new Intent(this, CallFloatService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(floatService);
            } else {
                startService(floatService);
            }
        } catch (Exception e) {
            say("Floating chat could not start in the background.");
            return;
        }
        shell.removeView(content);
        overlayBox = new FrameLayout(this);
        overlayBox.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 18f));
        overlayBox.setClipToOutline(true);
        content.setPadding(0, dp(40), 0, 0);
        overlayBox.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout dragBar = row();
        dragBar.setGravity(Gravity.CENTER_VERTICAL);
        dragBar.setPadding(dp(12), dp(4), dp(8), dp(4));
        dragBar.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 18f));
        View grip = new View(this);
        grip.setBackground(Ui.rounded(this, Ui.TEXT_DIM, Ui.TEXT_DIM, 4f));
        dragBar.addView(grip, new LinearLayout.LayoutParams(dp(48), dp(6)));
        // A plain View with WRAP_CONTENT takes the full window height, which made the
        // drag bar cover the whole chat. Keep this spacer one pixel tall.
        dragBar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(1), 1f));
        TextView chatsButton = pill("Chats", Ui.SURFACE, Ui.STROKE, Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                hideKeyboard();
                shownId = "";
                profileOpen = false;
                render();
                showOverlay();
            }
        });
        LinearLayout.LayoutParams chatsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        chatsParams.rightMargin = dp(6);
        dragBar.addView(chatsButton, chatsParams);
        TextView headButton = pill("Chat head", Ui.SURFACE, Ui.STROKE, Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                bubbleUp();
            }
        });
        LinearLayout.LayoutParams headParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        headParams.rightMargin = dp(6);
        dragBar.addView(headButton, headParams);
        TextView dockButton = pill("Dock", Ui.SURFACE, Ui.STROKE, Ui.TEXT, new Runnable() {
            @Override
            public void run() {
                front();
                dock();
            }
        });
        dragBar.addView(dockButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        overlayBox.addView(dragBar, barParams);

        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        overlayParams = new WindowManager.LayoutParams(
                (int) (metrics.widthPixels * 0.92d), (int) (metrics.heightPixels * 0.66d),
                type, WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        overlayParams.x = Math.max(0, dp(14));
        overlayParams.y = dp(120);
        overlayParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        View.OnTouchListener drag = new View.OnTouchListener() {
            float startX;
            float startY;
            int baseX;
            int baseY;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (overlayBox == null || overlayParams == null || wm == null) {
                    return false;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    startX = event.getRawX();
                    startY = event.getRawY();
                    baseX = overlayParams.x;
                    baseY = overlayParams.y;
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    overlayParams.x = baseX + (int) (event.getRawX() - startX);
                    overlayParams.y = baseY + (int) (event.getRawY() - startY);
                    wm.updateViewLayout(overlayBox, overlayParams);
                }
                return true;
            }
        };
        dragBar.setOnTouchListener(drag);
        grip.setOnTouchListener(drag);
        wm.addView(overlayBox, overlayParams);
        floating = true;
        bubbling = false;
        say("Floating chat is on. Tap Chat head to shrink it, or Dock to return.");
        moveTaskToBack(true);
    }

    /** Hides the conversation window but keeps all chat heads on screen. */
    private void hideOverlayForHeads() {
        if (overlayBox != null && overlayBox.getParent() != null && wm != null) {
            try {
                wm.removeView(overlayBox);
            } catch (IllegalArgumentException e) {
                // The floating window was already removed.
            }
        }
        bubbling = true;
    }

    /** Shows the conversation window and keeps the chat heads above it. */
    private void showOverlay() {
        if (!floating || overlayBox == null || overlayParams == null || wm == null) {
            return;
        }
        if (overlayBox.getParent() == null) {
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            overlayParams.x = Math.max(0, Math.min(metrics.widthPixels - dp(40), overlayParams.x));
            overlayParams.y = Math.max(0, Math.min(metrics.heightPixels - dp(40), overlayParams.y));
            wm.addView(overlayBox, overlayParams);
            overlayBox.requestLayout();
            for (ChatHead head : heads) {
                if (head.view != null && head.params != null) {
                    if (head.view.getParent() != null) {
                        try {
                            wm.removeView(head.view);
                        } catch (IllegalArgumentException e) {
                            // The chat head was already removed.
                        }
                    }
                    wm.addView(head.view, head.params);
                }
            }
        }
        bubbling = false;
    }

    private ChatHead addChatHead(String rawId, int unread) {
        String id = CallUtil.safeId(rawId);
        if (id.length() == 0 || wm == null) {
            return null;
        }
        ChatHead existing = findHead(id);
        if (existing != null) {
            if (unread > 0) {
                existing.unread += unread;
                fillHead(existing);
            }
            return existing;
        }
        final ChatHead head = new ChatHead();
        head.peerId = id;
        head.unread = Math.max(0, unread);
        final int size = dp(64);
        head.view = new FrameLayout(this);
        fillHead(head);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        final int screenWidth = metrics.widthPixels;
        final int screenHeight = metrics.heightPixels;
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        head.params = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        head.params.gravity = Gravity.TOP | Gravity.START;
        int index = heads.size();
        head.params.x = Math.max(0, screenWidth - size - dp(8));
        head.params.y = Math.max(dp(60), Math.min(screenHeight - size - dp(20),
                (int) (screenHeight * 0.45d) + index * dp(74)));
        head.view.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int baseX;
            int baseY;
            long downAt;
            boolean moved;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (head.view == null || head.params == null || wm == null) {
                    return false;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = event.getRawY();
                    baseX = head.params.x;
                    baseY = head.params.y;
                    downAt = System.currentTimeMillis();
                    moved = false;
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (event.getRawX() - downX);
                    int dy = (int) (event.getRawY() - downY);
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                        moved = true;
                    }
                    if (moved) {
                        head.params.x = Math.max(0, Math.min(screenWidth - size, baseX + dx));
                        head.params.y = Math.max(0, Math.min(screenHeight - size, baseY + dy));
                        wm.updateViewLayout(head.view, head.params);
                    }
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (moved) {
                        if (head.params.y > screenHeight - dp(180)) {
                            removeHead(head);
                            return true;
                        }
                        head.params.x = head.params.x + size / 2 < screenWidth / 2
                                ? 0 : Math.max(0, screenWidth - size);
                        wm.updateViewLayout(head.view, head.params);
                        return true;
                    }
                    if (System.currentTimeMillis() - downAt >= 500L) {
                        front();
                        dock();
                    } else {
                        openChatHead(head);
                    }
                    return true;
                }
                return false;
            }
        });
        wm.addView(head.view, head.params);
        heads.add(head);
        return head;
    }

    private void openChatHead(ChatHead head) {
        if (head == null) {
            return;
        }
        hideKeyboard();
        shownId = head.peerId;
        profileOpen = false;
        render();
        head.unread = 0;
        fillHead(head);
        CallNotify.cancelMessage(this, head.peerId);
        showOverlay();
    }

    private void removeHead(ChatHead head) {
        if (head == null) {
            return;
        }
        if (head.view != null && head.view.getParent() != null && wm != null) {
            try {
                wm.removeView(head.view);
            } catch (IllegalArgumentException e) {
                // The chat head was already removed.
            }
        }
        head.view = null;
        heads.remove(head);
        if (heads.isEmpty()) {
            teardownOverlay();
        }
    }

    /** Draws the sender photo and unread badge inside one chat-head bubble. */
    private void fillHead(ChatHead head) {
        if (head == null || head.view == null) {
            return;
        }
        head.view.removeAllViews();
        String name = session.displayName(head.peerId);
        head.view.setContentDescription("Chat head " + name
                + (head.unread > 0 ? ", " + head.unread + " new message" : ""));
        head.view.setBackground(Ui.circle(Ui.ACCENT, 32f));
        View photo = face(session.storedPhoto(head.peerId), name, 58);
        head.view.addView(photo, new FrameLayout.LayoutParams(dp(58), dp(58), Gravity.CENTER));
        head.badge = text(head.unread > 99 ? "99+" : String.valueOf(head.unread),
                10f, 0xFFFFFFFF, true);
        head.badge.setGravity(Gravity.CENTER);
        head.badge.setSingleLine(true);
        head.badge.setBackground(Ui.circle(Ui.RED, 11f));
        head.badge.setPadding(dp(2), 0, dp(2), 0);
        head.badge.setVisibility(head.unread > 0 ? View.VISIBLE : View.GONE);
        head.view.addView(head.badge, new FrameLayout.LayoutParams(
                dp(24), dp(24), Gravity.TOP | Gravity.END));
    }

    /** Shrinks the conversation window into one chat head for the open chat. */
    private void bubbleUp() {
        if (!floating || overlayBox == null || wm == null) {
            return;
        }
        hideKeyboard();
        String peer = headPeer();
        if (peer.length() == 0) {
            say("Open a chat first, then tap Float to make a chat head.");
            return;
        }
        if (!peer.equals(shownId)) {
            shownId = peer;
            profileOpen = false;
            render();
        }
        hideOverlayForHeads();
        addChatHead(peer, 0);
        say("Chat head is on. Tap it to open the chat, drag it to a side, hold or drop it low to dock.");
    }

    /** Opens the active chat head in the floating conversation window. */
    private void expandBubble() {
        ChatHead head = findHead(headPeer());
        if (head == null && !heads.isEmpty()) {
            head = heads.get(0);
        }
        if (head != null) {
            openChatHead(head);
        }
    }

    void dock() {
        if (!floating) {
            return;
        }
        teardownOverlay();
    }

    private void removeFloat() {
        if (!floating) {
            return;
        }
        teardownOverlay();
    }

    /** Removes the floating window and all chat heads, and returns the page to this Activity. */
    private void teardownOverlay() {
        floating = false;
        bubbling = false;
        for (ChatHead head : new ArrayList<ChatHead>(heads)) {
            if (head.view != null && head.view.getParent() != null && wm != null) {
                try {
                    wm.removeView(head.view);
                } catch (IllegalArgumentException e) {
                    // The chat head was already removed.
                }
            }
            head.view = null;
        }
        heads.clear();
        if (overlayBox != null) {
            overlayBox.removeView(content);
            if (overlayBox.getParent() != null && wm != null) {
                try {
                    wm.removeView(overlayBox);
                } catch (IllegalArgumentException e) {
                    // The floating window was already removed.
                }
            }
        }
        overlayBox = null;
        overlayParams = null;
        content.setPadding(0, 0, 0, 0);
        shell.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stopService(new Intent(this, CallFloatService.class));
    }

    // ------------------------------------------------------------ shared helpers

    /** Brings this screen back in front from the floating window or a call. */
    void front() {
        Intent open = new Intent(this, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(open);
    }

    boolean isFloating() {
        return floating;
    }

    boolean dockFromCall() {
        if (floating) {
            dock();
            return true;
        }
        return false;
    }

    String callDisplayName() {
        if (session.peerId().length() > 0) {
            return session.peerName();
        }
        if (chosenName != null && chosenName.length() > 0) {
            return chosenName;
        }
        if (shownId.length() > 0) {
            return session.displayName(shownId);
        }
        return "Float User";
    }

    void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View focus = getCurrentFocus();
        if (manager != null && focus != null) {
            manager.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            focus.clearFocus();
        }
    }

    private boolean hideKeyboardAndWasTyping() {
        boolean was = getCurrentFocus() instanceof EditText;
        hideKeyboard();
        return was;
    }

    void addCallEvent(String text) {
        if (session != null) {
            session.addCallEvent(text);
        }
    }

    void say(final String value) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (!alive()) {
                    return;
                }
                status = value == null ? "" : value;
                if (statusView != null) {
                    statusView.setText(status);
                }
                if (chatStatusView != null) {
                    chatStatusView.setText(status);
                }
            }
        });
    }
}
