package nl.dxjungle.jl1;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.app.NotificationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.content.Intent;
import android.os.PowerManager;
import android.provider.Settings;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.graphics.Insets;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DX Jungle JL1 Chat — a simple MeshCore-style chat client for the JL1
 * radio protocol, in the Monkey Talkie / DX Jungle colours
 * (dark jungle green, bright green, amber accents).
 * Two connection modes (Settings): Audio (default) works acoustically,
 * phone speaker + microphone next to a handheld on 434.750 FM.
 * Monkey Talkie mode talks to the radio over Bluetooth (the
 * radio link protocol, docs/BT-COMPANION.md, experimental): the
 * radio's own JL1 decoder feeds Chats, no audio involved, and
 * the identity lives in the radio — callsign, grid and send
 * location are set on the Monkey Talkie, the app sends plain
 * text and shows the radio identity read-only (v0.2.15). The
 * user-facing connection name is always "Monkey Talkie".
 */
public class MainActivity extends Activity {
    // Monkey Talkie palette — exact design tokens of the Monkey Talkie
    // web flasher (docs/flasher.css), so app, download page and flasher
    // are one uniform DX Jungle family. The ape stays the face.
    static final int BG = Color.parseColor("#101810");
    static final int GRADIENT_TOP = Color.parseColor("#193B25");
    static final int PANEL = Color.parseColor("#15251B");
    static final int TILE = Color.parseColor("#0E1A12");
    static final int LINE = Color.parseColor("#36533D");
    static final int GREEN = Color.parseColor("#80D94B");
    static final int GREEN2 = Color.parseColor("#9AF36B");
    static final int AMBER = Color.parseColor("#E8BC60");
    static final int TEXT = Color.parseColor("#F4F7F2");
    static final int MUTED = Color.parseColor("#A5B7A5");
    static final int SECONDARY = Color.parseColor("#263A2B");
    static final int SECONDARY_BORDER = Color.parseColor("#47644D");
    static final int PRIMARY_TEXT = Color.parseColor("#10200C");
    static final int WHITE = Color.WHITE;
    /** Wordmark green: "DX" in Monkey Talkie green, "JUNGLE" in white. */
    static final int DX_GREEN = GREEN;

    static final String[] TEMPLATES = {
            "CQ CQ CQ", "QRV VOICE", "QRV JL1", "QSL", "ROGER", "PSE REPEAT",
            "STANDBY", "CALL ME", "QSY VOICE", "SIGNAL TEST", "REPORT PSE",
            "ALL OK", "NEED HELP", "QRT", "73", "BEER TIME"
    };
    static final String[] SPEED_NAMES = {"Robust (BPSK)", "Normal (QPSK)", "Fast (16-QAM)"};
    static final String BROADCAST = "*";

    static class Msg {
        String from, dst, text, status;
        /** Chat this message belongs to (for the All-messages jump). */
        String chatKey;
        long at;
        int msgId;
        Double snr;
        boolean mine;
        /** Legacy protocol-ACK flag; ACKs no longer get a bubble
         *  (v0.2.15) — the check lands on the sent bubble. */
        boolean ack;
        /** ACK state of a sent directed message (AckTracker). */
        AckTracker.Entry ackEntry;
        /** Refusal/failure reason shown on the bubble, or "". */
        String failReason = "";
        /** Retransmissions collapsed into this bubble (dedupe). */
        int repeatCount = 1;
        /** Plain text as typed, for manual Send again (v0.2.16):
         *  Audio resends re-append location, BT resends plain. */
        String rawText;
        /** Sent via Monkey Talkie (radio owns ACK retries). */
        boolean viaBt;
        /** Persistent history record id (v0.2.17); 0 = none. */
        long historyId;
        /** Also shown in Channel (directed, not for us). */
        boolean alsoChannel;
        /** Unread flag, mirrored in the history record. */
        boolean unread;
    }

    /** Result of addIncoming: the bubble + whether it was a repeat. */
    static class Incoming {
        Msg msg;
        boolean duplicate;
    }

    static class Station {
        String identity, grid = "";
        Double snr;
        long lastAt;
    }

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Jl1Protocol.Session session;
    private Jl1Modem.StreamDecoder decoder;
    private AudioEngine audio;
    private BtManager bt;
    private FerriteClient ferrite;
    /** 0 = Audio (default), 1 = Monkey Talkie (Bluetooth). */
    private int connectionMode;
    private String btPin = "";
    private TextView btStatusView;
    // Screen-off Monkey Talkie link (v0.2.9): foreground service +
    // auto-reconnect state. The service keeps the process alive;
    // BtManager/FerriteClient stay owned here.
    private boolean activityResumed;
    private boolean btManualDisconnect = true;
    // Auto-connect (v0.2.10): the last connected Monkey Talkie is
    // remembered (btName/btAddress in prefs) and reconnected when
    // the app starts in Monkey Talkie mode. A manual Disconnect is
    // respected for this app session; the next app start connects
    // again. "Forget this Monkey Talkie" in Settings clears it.
    private boolean btUserDisconnected;
    private LinearLayout chatPickerLayout;
    private boolean btEverReady;
    private String btAddress = "";
    private String btName = "";
    private String btStatusText = "Not connected";
    private final ReconnectBackoff reconnectBackoff = new ReconnectBackoff();
    private Runnable reconnectRunnable;
    private final Map<String, Msg> btLongMessages = new java.util.HashMap<>();
    /** Long-message heads that were retransmissions: skip their parts. */
    private final java.util.Set<String> btDupLongHeads =
            new java.util.HashSet<>();
    /** Retransmission dedupe, shared by BT log and acoustic RX. */
    private final MessageDedupe dedupe = new MessageDedupe();
    private final Map<String, Msg> dedupeBubbles =
            new java.util.HashMap<>();
    /** Periodic HELLO beacon (Stations tab); see BeaconController. */
    private BeaconController beacon;
    /** Sent directed messages and their ACK check (v0.2.15). */
    private final AckTracker ackTracker = new AckTracker();
    /** Newest radio STATUS (identity/grid/loc-mode), BT mode. */
    private FerriteLink.Jl1Status radioStatus;
    private TextView radioIdentityView;

    private String callsign;
    private String grid;
    private SendLocation.Mode sendLocation = SendLocation.Mode.OFF;
    private boolean hasPhoneFix;
    private double phoneLat, phoneLon;
    private long phoneFixAtMs;
    private LocationManager locationManager;
    private TextView locationStatusView;
    private static final int LOCATION_PERMISSION_REQUEST = 2;
    private boolean pskEnabled;
    private boolean rxSound = true;
    private long lastRxSoundAt;
    private PskReporter.Band pskBand;
    private PskReporter psk;
    private AudioScopeView scope;
    private TextView pskStatusView;
    private int speed;
    private int txLevel; // 0..100
    /** Audio-mode PTT: Manual (default) or VOX automatic. */
    private PttSettings.Mode pttMode = PttSettings.Mode.MANUAL;
    private int voxDelayMs = PttSettings.DEFAULT_DELAY_MS;
    /** Last decoded audio frame, for the audio debug panel. */
    private volatile String lastRxNote = "no JL1 packet decoded yet";
    private TextView lastRxView;
    private AudioEngine.SourceChoice audioSource = AudioEngine.SourceChoice.AUTO;
    private int rxTrimDb; // -24..+12, digital, before the decoder
    private TextView audioDebugView;
    private boolean audioDebugLoopRunning;
    /** Directed ACK attempt budget 1..5, default 3 (v0.2.16). */
    private int ackAttempts = AckRetry.DEFAULT_ATTEMPTS;
    /** Operator wants acoustic RX (watchdog restarts it). */
    private boolean rxIntended;
    private long rxRestartAtMs;
    private int rxRestartFailures;
    private int rxRestarts;
    /** Persisted-state fixes applied at startup, for debug. */
    private String sanityNote = "";
    private boolean lowEndDevice;
    private int favourite; // template index
    private String currentChat = BROADCAST;
    private int currentTab = 0;

    /** Persistent message history (v0.2.17), see MessageHistory. */
    private MessageHistory history = new MessageHistory();
    /** History load/save problem worth showing in Settings. */
    private String historyNote = "";
    private FrameLayout rootFrame;
    private LinearLayout undoBar;
    private Runnable undoHideRunnable;
    // Undo snapshot for the last single-message delete.
    private Msg undoMsg;
    private MessageHistory.Record undoRecord;
    private int undoAllIndex, undoChatIndex, undoChannelIndex;
    private int undoHistoryIndex;

    private final Map<String, List<Msg>> chats = new LinkedHashMap<>();
    /** Every message, chronological, for the All-messages overview. */
    private final List<Msg> allMessages = new ArrayList<>();
    private final UnreadChats unread = new UnreadChats();
    private final Map<String, Button> chatPickerButtons = new LinkedHashMap<>();
    private final Map<String, Station> stations = new LinkedHashMap<>();
    private final List<String> btLog = new ArrayList<>();
    private final List<String[]> btDevices = new ArrayList<>(); // name,address,rssi

    private FrameLayout content;
    private TextView headerStatus;
    private Button[] tabButtons;
    private ScrollView chatScroll;
    private LinearLayout chatList;
    private EditText composer;
    private TextView btLogView;
    private LinearLayout btDeviceList;
    private boolean rxOn;

    // ------------------------------------------------------------ lifecycle
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("jl1", MODE_PRIVATE);
        callsign = prefs.getString("callsign", SendLocation.DEFAULT_CALLSIGN);
        grid = prefs.getString("grid", "");
        sendLocation = SendLocation.Mode.fromOrdinal(prefs.getInt("sendLocation", 0));
        pskEnabled = prefs.getBoolean("pskEnabled", false);
        rxSound = prefs.getBoolean("rxSound", true);
        pskBand = PskReporter.Band.fromName(prefs.getString("pskBand", "BAND_70CM"));
        speed = prefs.getInt("speed", 0);
        txLevel = prefs.getInt("txLevel", 70);
        pttMode = PttSettings.Mode.fromOrdinal(prefs.getInt("pttMode", 0));
        voxDelayMs = PttSettings.clampDelayMs(prefs.getInt("voxDelayMs",
                PttSettings.DEFAULT_DELAY_MS));
        audioSource = AudioEngine.SourceChoice.fromOrdinal(
                prefs.getInt("audioSource", 0));
        rxTrimDb = Math.max(-24, Math.min(12, prefs.getInt("rxTrimDb", 0)));
        favourite = prefs.getInt("favourite", 1);
        connectionMode = prefs.getInt("connectionMode", 0);
        ackAttempts = prefs.getInt("ackAttempts",
                AckRetry.DEFAULT_ATTEMPTS);
        btPin = prefs.getString("btPin", "");
        btAddress = prefs.getString("btAddress", "");
        btName = prefs.getString("btName", "");
        // Persisted-state sanity (v0.2.16): a bad stored value
        // must never brick every restart (speed/favourite out
        // of range crashed, a rejected callsign threw in
        // onCreate). Correct, write back, name it in debug.
        PrefsSanity.Result sanity = PrefsSanity.check(
                callsign, grid, speed, txLevel, favourite,
                TEMPLATES.length, connectionMode, ackAttempts,
                prefs.getLong("btLastLogSeq", -1));
        callsign = sanity.callsign;
        grid = sanity.grid;
        speed = sanity.speed;
        txLevel = sanity.txLevel;
        favourite = sanity.favourite;
        connectionMode = sanity.connectionMode;
        ackAttempts = sanity.ackAttempts;
        if (sanity.hadFixes()) {
            sanityNote = sanity.fixesLabel();
            prefs.edit()
                    .putString("callsign", callsign)
                    .putString("grid", grid)
                    .putInt("speed", speed)
                    .putInt("txLevel", txLevel)
                    .putInt("favourite", favourite)
                    .putInt("connectionMode", connectionMode)
                    .putInt("ackAttempts", ackAttempts)
                    .putLong("btLastLogSeq", sanity.btLastLogSeq)
                    .apply();
        }
        ActivityManager activityManager = (ActivityManager)
                getSystemService(Context.ACTIVITY_SERVICE);
        lowEndDevice = AudioWatchdog.looksLowEnd(
                activityManager != null
                        && activityManager.isLowRamDevice(),
                Runtime.getRuntime().maxMemory(),
                Build.VERSION.SDK_INT,
                Runtime.getRuntime().availableProcessors());
        chats.put(BROADCAST, new ArrayList<>());
        // Restore the message history before anything can add
        // to it; a corrupt file skips bad records, never
        // crashes startup (MessageHistory.parse).
        loadHistory();

        buildSession();
        decoder = new Jl1Modem.StreamDecoder(result -> {
            if (result.bytes == null) return;
            Jl1Protocol.Frame frame;
            synchronized (session) {
                frame = session.receive(result.bytes, result.snrDb);
            }
            // Field diagnosis (2026-12-24 audio ACK): say what was
            // decoded, so "not decoded" and "decoded but not
            // matched" are distinguishable in the audio debug panel.
            lastRxNote = frame == null
                    ? "packet decoded (" + result.bytes.length
                            + " bytes) but not a valid JL1 frame "
                            + "(CRC/identity) — ignored"
                    : frame.typeName() + " " + frame.src + " > "
                            + frame.dst + " · msg " + frame.msgId
                            + " · " + SPEED_NAMES[result.speed];
            ui.post(() -> {
                if (lastRxView != null) {
                    lastRxView.setText("Last decoded: " + lastRxNote);
                }
            });
        });
        audio = new AudioEngine(this, samples -> {
            // Decoder isolation (v0.2.16): a decoder failure
            // loses one chunk and resets the stream buffer,
            // never the capture thread / waterfall.
            try {
                decoder.push(samples);
            } catch (Throwable t) {
                decoder.reset();
                lastRxNote = "decoder error ("
                        + t.getClass().getSimpleName()
                        + ") — stream reset, RX continues";
            }
        });
        audio.setSourceChoice(audioSource);
        audio.setTrimDb(rxTrimDb);
        psk = new PskReporter(status -> ui.post(() -> {
            if (pskStatusView != null) pskStatusView.setText(status);
        }));
        configurePsk();
        bt = new BtManager(this, btListener);
        ferrite = new FerriteClient(
                bytes -> bt.write(bytes),
                (ms, r) -> ui.postDelayed(r, ms),
                ferriteListener);
        ferrite.setPin(btPin);
        ferrite.setResumeLogSeq(prefs.getLong("btLastLogSeq", -1));
        BtForegroundService.setDisconnectCallback(
                () -> ui.post(this::disconnectMonkey));
        beacon = new BeaconController(new BeaconController.Scheduler() {
            @Override public Object postDelayed(long ms, Runnable r) {
                ui.postDelayed(r, ms);
                return r;
            }
            @Override public void cancel(Object handle) {
                ui.removeCallbacks((Runnable) handle);
            }
        }, this::sendBeaconOnce);
        if (connectionMode == 0
                && sendLocation != SendLocation.Mode.OFF) {
            startLocationUpdates();
        }

        rootFrame = new FrameLayout(this);
        rootFrame.addView(buildRoot());
        rootFrame.addView(buildSplash(rootFrame));
        applyKeyboardInsets(rootFrame);
        setContentView(rootFrame);
        showTab(0);
        requestPermissionsIfNeeded();
        ui.postDelayed(this::tickLoop, 1000);
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        // Whatever arrived with the screen off is seen now.
        if (currentTab == 0) markChatRead(currentChat);
        updateUnreadBadges();
    }

    @Override protected void onPause() {
        activityResumed = false;
        persistHistory();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (beacon != null) beacon.stop();
        if (isFinishing()) disconnectMonkey();
        super.onDestroy();
    }

    private void buildSession() {
        session = new Jl1Protocol.Session(callsign, this::transmitFrame, new Jl1Protocol.Session.Events() {
            @Override public void onChat(String from, String dst, boolean broadcast,
                                         String text, int msgId, Double snr) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, dst, broadcast, text,
                            snr, null, false, msgId);
                    if (!in.duplicate) playRxSound();
                });
            }
            @Override public void onAck(String from, int msgId, int bitmap, Double snr) {
                ui.post(() -> handleAudioAck(from, msgId));
            }
            @Override public void onDelivery(int msgId, boolean ok, boolean confirmed,
                                             boolean broadcast) {
                ui.post(() -> markDelivery(msgId, ok, confirmed, broadcast));
            }
            @Override public void onHeard(String identity, Double snr, String grid) {
                ui.post(() -> noteStation(identity, snr, grid));
            }
            @Override public void onCq(String from, String text, Double snr) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, BROADCAST, true,
                            "CQ: " + text, snr);
                    if (!in.duplicate) playRxSound();
                });
            }
            @Override public void onHello(String from, String grid, String info) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, BROADCAST, true,
                            "HELLO" + (grid == null || grid.isEmpty() ? "" : " " + grid)
                                    + (info.isEmpty() ? "" : " — " + info), null);
                    if (!in.duplicate) playRxSound();
                });
            }
        });
        session.setMaxAttempts(ackAttempts);
    }

    private void tickLoop() {
        synchronized (session) { session.tick(); }
        if (psk != null) psk.tick();
        audioWatchdogTick();
        refreshAckProgress();
        ui.postDelayed(this::tickLoop, 1000);
    }

    /**
     * Capture watchdog (v0.2.16): if acoustic RX is wanted
     * but the microphone heartbeat went stale (RX thread
     * died, read error, old phone choked), restart capture
     * with backoff and say so — never silent death, never a
     * tight restart loop. Permission loss stops the loop
     * with a visible status instead of retrying blindly.
     */
    private void audioWatchdogTick() {
        if (audio == null) return;
        boolean intended = rxIntended && connectionMode == 0;
        long now = System.currentTimeMillis();
        AudioWatchdog.Action action = AudioWatchdog.decide(
                intended, now, audio.getLastCaptureAtMs(),
                audio.getCaptureStartedAtMs(), rxRestartAtMs,
                rxRestartFailures);
        if (action == AudioWatchdog.Action.NONE) {
            if (intended && audio.isRunning()) {
                rxRestartFailures = 0;
                rxOn = true;
            }
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            rxIntended = false;
            rxOn = false;
            setStatus("Microphone permission needed for acoustic RX");
            return;
        }
        if (action == AudioWatchdog.Action.WAIT) {
            rxOn = false;
            setStatus("Audio RX stopped ("
                    + audio.getLastError()
                    + ") — restarting…");
            return;
        }
        rxRestartAtMs = now;
        rxRestarts++;
        audio.stopRx();
        rxOn = audio.startRx();
        if (rxOn) {
            rxRestartFailures = 0;
            setStatus("Audio RX restarted (watchdog #"
                    + rxRestarts + ") · " + SPEED_NAMES[speed]);
        } else {
            rxRestartFailures++;
            setStatus("Audio RX restart failed: "
                    + audio.getLastError() + " — retrying");
        }
        if (currentTab == 3) refreshAudioDebug();
    }

    /**
     * Keep pending bubbles honest (v0.2.16): Audio shows
     * attempt x/N + countdown from the session, Bluetooth
     * shows the radio waiting time. Refreshes the chat once
     * a second only while something is pending.
     */
    private void refreshAckProgress() {
        boolean anyPending = false;
        for (Msg m : allMessages) {
            if (!m.mine || m.ackEntry == null
                    || m.ackEntry.state
                            != AckTracker.State.PENDING) {
                continue;
            }
            anyPending = true;
            if (!m.viaBt && session != null) {
                Jl1Protocol.Session.Progress progress;
                synchronized (session) {
                    progress = session.progress(m.msgId);
                }
                if (progress != null) {
                    ackTracker.noteAttempt(m.ackEntry,
                            progress.attempt,
                            progress.maxAttempts,
                            progress.nextAttemptAtMs);
                }
            }
        }
        if (anyPending && currentTab == 0) refreshChat();
    }

    private void requestPermissionsIfNeeded() {
        List<String> need = new ArrayList<>();
        if (connectionMode == 0
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (connectionMode == 1 && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        if (!need.isEmpty()) {
            requestPermissions(need.toArray(new String[0]), 1);
        } else if (connectionMode == 0) {
            startRx();
        } else {
            autoConnectMonkey();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == LOCATION_PERMISSION_REQUEST) {
            boolean granted = false;
            for (int r : results) if (r == PackageManager.PERMISSION_GRANTED) granted = true;
            if (granted) {
                startLocationUpdates();
            } else {
                sendLocation = SendLocation.Mode.OFF;
                prefs.edit().putInt("sendLocation", 0).apply();
                toast("No location permission — Send location stays Off");
            }
            if (currentTab == 3) showTab(3);
            return;
        }
        if (code == 3) return; // notification permission: nothing to start
        if (connectionMode == 0) startRx();
        else autoConnectMonkey();
    }

    /**
     * App start in Monkey Talkie mode: reconnect the remembered
     * radio by itself (foreground service included), so messages
     * flow without a trip to Settings. Manual Disconnect earlier
     * in this session wins; forgetting the device clears this.
     */
    private void autoConnectMonkey() {
        if (connectionMode != 1 || btUserDisconnected) return;
        if (bt.isConnected() || bt.isReady()) return;
        if (btAddress == null || btAddress.isEmpty()) {
            setStatus("Monkey Talkie mode — scan and connect in Settings");
            btStatusText = "Not connected — scan below and tap your "
                    + "Monkey Talkie; it will be remembered";
            return;
        }
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            setStatus("Bluetooth permission needed (Settings)");
            return;
        }
        btConsole("Auto-connecting to remembered Monkey Talkie "
                + (btName.isEmpty() ? btAddress : btName) + "…");
        connectMonkey(btName.isEmpty() ? "Monkey Talkie" : btName,
                btAddress);
    }

    /** Persist the newest shown log seq for catch-up after restart. */
    private void persistLogSeq(long seq) {
        if (seq > prefs.getLong("btLastLogSeq", -1)) {
            prefs.edit().putLong("btLastLogSeq", seq).apply();
        }
    }

    // ------------------------------------------------------- send location
    /** A phone fix only counts while it is fresh (see SendLocation). */
    private boolean hasFreshPhoneFix() {
        return hasPhoneFix && SendLocation.isFreshFix(
                phoneFixAtMs, System.currentTimeMillis());
    }

    /**
     * Grid we send/report: a saved manual grid always wins, the fresh
     * phone position is the fallback when the manual grid is cleared.
     */
    private String effectiveGrid() {
        return SendLocation.effectiveGrid(grid, hasFreshPhoneFix(),
                phoneLat, phoneLon);
    }

    /**
     * "Me" for routing/is-for-me/own-echo: the radio identity in
     * Monkey Talkie mode (extended STATUS answer), the app
     * callsign in Audio mode and while the radio identity is
     * still unknown (older firmware) — SendRouter decides.
     */
    private String effectiveIdentity() {
        return SendRouter.effectiveIdentity(connectionMode == 1,
                callsign,
                radioStatus != null && radioStatus.identityKnown
                        ? radioStatus.identity : "");
    }

    /** PSK monitor identity/grid: the radio's in BT mode. */
    private void configurePsk() {
        if (psk == null) return;
        String monitor = effectiveIdentity();
        String monitorGrid = connectionMode == 1 && radioStatus != null
                && radioStatus.identityKnown
                && !radioStatus.grid.isEmpty()
                ? radioStatus.grid : effectiveGrid();
        psk.configure(pskEnabled, monitor, monitorGrid, pskBand);
    }

    /** Read-only radio identity line for Settings (BT mode). */
    private String radioIdentityText() {
        if (radioStatus == null) {
            return "Radio identity: not read yet — connect the "
                    + "Monkey Talkie; the app reads it from the "
                    + "radio automatically.";
        }
        if (!radioStatus.identityKnown) {
            return "Radio identity unknown — update radio "
                    + "firmware to let the app read the callsign, "
                    + "grid and send-location mode from the radio. "
                    + "Sending still works: the radio composes "
                    + "with its own identity.";
        }
        StringBuilder sb = new StringBuilder("Radio identity: ");
        sb.append(radioStatus.identity.isEmpty()
                ? "(no callsign set on the radio)"
                : radioStatus.identity);
        sb.append("\nGrid: ").append(radioStatus.grid.isEmpty()
                ? "unknown (no GPS fix / fixed position)"
                : radioStatus.grid);
        sb.append("\nSend location: ")
                .append(FerriteLink.jl1LocModeName(radioStatus.locMode));
        if (radioStatus.hasPos) {
            sb.append("\nPosition: ").append(
                    SendLocation.formatCoordinates(
                            radioStatus.lat, radioStatus.lon));
        }
        if (radioStatus.freq10Hz > 0) {
            sb.append("\nJL1 frequency: ").append(String.format(
                    Locale.US, "%.3f MHz", radioStatus.freqMHz()))
                    .append(" · ").append(FerriteLink.jl1StateName(
                            radioStatus.state));
        }
        return sb.toString();
    }

    private String locationStatus() {
        String source = SendLocation.gridSource(grid, hasFreshPhoneFix(),
                phoneLat, phoneLon);
        StringBuilder sb = new StringBuilder();
        if (!source.isEmpty()) {
            sb.append("Grid: ").append(effectiveGrid())
                    .append(" (").append(source).append(")");
            if (sendLocation == SendLocation.Mode.GRID_GPS
                    && hasFreshPhoneFix())
                sb.append(" · ").append(
                        SendLocation.formatCoordinates(phoneLat, phoneLon));
        } else {
            sb.append("No grid yet — set a manual grid above, or turn on "
                    + "Send location and allow location for the phone grid.");
        }
        if (sendLocation == SendLocation.Mode.OFF)
            sb.append(" Send location is Off, so nothing is sent.");
        return sb.toString();
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private final LocationListener locationListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            // Ignore stale last-known locations: an hours-old fix must
            // not pose as the current position/grid.
            if (!SendLocation.isFreshFix(location.getTime(),
                    System.currentTimeMillis())) return;
            phoneLat = location.getLatitude();
            phoneLon = location.getLongitude();
            phoneFixAtMs = location.getTime();
            hasPhoneFix = true;
            if (psk != null) configurePsk();
            if (locationStatusView != null) locationStatusView.setText(locationStatus());
            // Distances are computed at render time; refresh them with
            // the fresh fix.
            if (currentTab == 0) refreshChat();
            if (currentTab == 1) showTab(1);
        }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    };

    private void startLocationUpdates() {
        if (!hasLocationPermission()) return;
        if (locationManager == null)
            locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        if (locationManager == null) return;
        try {
            for (String provider : new String[]{LocationManager.GPS_PROVIDER,
                    LocationManager.NETWORK_PROVIDER}) {
                Location last = locationManager.getLastKnownLocation(provider);
                if (last != null) locationListener.onLocationChanged(last);
                locationManager.requestLocationUpdates(provider, 15000, 25,
                        locationListener, Looper.getMainLooper());
            }
        } catch (Exception ignored) {
            // Provider absent/disabled: manual grid remains the fallback.
        }
    }

    private void stopLocationUpdates() {
        if (locationManager != null) {
            try { locationManager.removeUpdates(locationListener); }
            catch (Exception ignored) { }
        }
    }

    private void chooseSendLocation(SendLocation.Mode mode) {
        if (mode != SendLocation.Mode.OFF && !hasLocationPermission()) {
            // Ask only now that the user chose Grid/Grid+GPS; the choice
            // is stored and applied when permission is granted, and
            // reverted to Off when it is refused.
            sendLocation = mode;
            prefs.edit().putInt("sendLocation", mode.ordinal()).apply();
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST);
            showTab(3);
            return;
        }
        sendLocation = mode;
        prefs.edit().putInt("sendLocation", mode.ordinal()).apply();
        if (mode == SendLocation.Mode.OFF) stopLocationUpdates();
        else startLocationUpdates();
        if (psk != null) configurePsk();
        showTab(3);
    }

    /** Outgoing text with the chosen location appended, radio-style. */
    private String withLocation(String text) {
        return SendLocation.appendLocation(text, sendLocation, effectiveGrid(),
                hasFreshPhoneFix(), phoneLat, phoneLon);
    }

    // ------------------------------------------------------------ distance
    /**
     * Distance/bearing label for a heard location, from the user's own
     * position: the saved manual grid when there is one, else a
     * fresh phone fix. "" when either side is unknown — then the message
     * simply shows no distance.
     */
    private String distanceLabel(Distance.Parsed heard) {
        // Monkey Talkie mode: measure from the radio's own
        // position/grid when it reported one.
        if (connectionMode == 1 && radioStatus != null
                && radioStatus.identityKnown) {
            if (radioStatus.hasPos) {
                return Distance.label(heard, true,
                        radioStatus.lat, radioStatus.lon, true);
            }
            Distance.Parsed radioGrid =
                    Distance.parseGrid(radioStatus.grid);
            if (radioGrid != null) {
                return Distance.label(heard, true,
                        radioGrid.lat, radioGrid.lon, false);
            }
        }
        // Same precedence as effectiveGrid(): manual grid first
        // (approximate, grid centre), fresh phone fix as fallback.
        Distance.Parsed own = Distance.parseGrid(grid);
        if (own != null) {
            return Distance.label(heard, true, own.lat, own.lon, false);
        }
        if (hasFreshPhoneFix()) {
            return Distance.label(heard, true, phoneLat, phoneLon, true);
        }
        return Distance.label(heard, false, 0, 0, false);
    }

    private void startRx() {
        // No microphone capture in Monkey Talkie mode — not for the
        // decoder and not for the scope (SendRouter decides).
        if (!SendRouter.audioCaptureAllowed(connectionMode == 1)) {
            rxOn = false;
            rxIntended = false;
            setStatus("Monkey Talkie mode — audio RX/TX off");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            rxIntended = false;
            setStatus("Microphone permission needed for acoustic RX");
            return;
        }
        // Intended even when this start fails: the watchdog
        // keeps retrying with backoff and shows the error.
        rxIntended = true;
        rxOn = audio.startRx();
        setStatus(rxOn ? "Listening (acoustic) · " + SPEED_NAMES[speed]
                : "Could not start microphone: "
                        + audio.getLastError() + " — retrying");
    }

    /** Operator stop: watchdog must not resurrect RX. */
    private void stopRxByUser() {
        rxIntended = false;
        rxOn = false;
        audio.stopRx();
        setStatus("RX stopped");
    }

    // ------------------------------------------------------------ TX path
    /**
     * One queued audio transmission. Frames queue up (chat, ACK
     * replies, CQ/HELLO/beacon, Quick Send, ARQ retries) and play
     * one at a time: Manual PTT prompts per frame as before, VOX
     * plays immediately with a lead-in tone. Queueing also stops
     * retry prompts stacking over each other while the operator
     * is still keying the radio.
     */
    private static class TxItem {
        float[] samples;
        int type;
        String dst;
        int msgId;
    }

    private final Deque<TxItem> txQueue = new ArrayDeque<>();
    private boolean txBusy; // dialog showing or audio playing
    private AlertDialog txDialog;

    /** Session transmit callback: modulate and queue for TX. */
    private void transmitFrame(byte[] frame, int type, String dst, int msgId) {
        TxItem item = new TxItem();
        item.samples = Jl1Modem.modulate(frame, speed);
        item.type = type;
        item.dst = dst;
        item.msgId = msgId;
        ui.post(() -> {
            txQueue.add(item);
            pumpTxQueue();
        });
    }

    private boolean voxActive() {
        return PttSettings.autoTransmit(pttMode, connectionMode == 1);
    }

    /** Status hint matching the PTT mode. */
    private String txHint() {
        return voxActive() ? "VOX transmits automatically"
                : "hold PTT for the tone";
    }

    private void pumpTxQueue() {
        if (txBusy) return;
        TxItem item = txQueue.poll();
        if (item == null) return;
        txBusy = true;
        boolean vox = voxActive();
        float[] samples = vox
                ? PttSettings.withLeadIn(item.samples, voxDelayMs,
                        Jl1Modem.SAMPLE_RATE)
                : item.samples;
        double seconds = samples.length / (double) Jl1Modem.SAMPLE_RATE;
        String what = Jl1Protocol.typeName(item.type)
                + (item.dst == null || BROADCAST.equals(item.dst)
                        ? "" : " to " + item.dst);
        TextView body = text(vox
                ? "VOX: the radio will transmit automatically — "
                        + "keep the phone speaker near the radio mic "
                        + "and make sure VOX is on.\n\n" + what
                        + " · airtime about "
                        + String.format(Locale.US, "%.1f", seconds)
                        + " s at " + SPEED_NAMES[speed]
                        + " (incl. " + voxDelayMs + " ms VOX lead-in)."
                : "Hold the radio PTT, keep the phone speaker near "
                        + "the radio mic, then tap Transmit.\n\n" + what
                        + " · airtime about "
                        + String.format(Locale.US, "%.1f", seconds)
                        + " s at " + SPEED_NAMES[speed]
                        + ". Keep PTT held until the tone ends.",
                16, TEXT);
        body.setPadding(dp(20), dp(16), dp(20), dp(8));
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(vox ? "🍌 Transmitting JL1 (VOX)"
                        : "🍌 Transmit JL1")
                .setView(body)
                .setCancelable(false);
        if (vox) {
            builder.setNegativeButton("Stop", (d, w) -> stopTxQueue());
        } else {
            builder.setNegativeButton("Cancel", (d, w) -> {
                setStatus("TX cancelled — " + what + " not sent");
                txBusy = false;
                pumpTxQueue();
            });
            builder.setPositiveButton("Transmit",
                    (d, w) -> playTxItem(item, samples, false));
        }
        txDialog = builder.create();
        txDialog.show();
        if (vox) playTxItem(item, samples, true);
    }

    private void playTxItem(TxItem item, float[] samples, boolean vox) {
        setStatus(vox ? "Transmitting (VOX)…"
                : "Transmitting… keep PTT held");
        new Thread(() -> {
            audio.playTx(samples, txLevel / 100f);
            ui.post(() -> {
                // ACK timer runs from the real transmission.
                synchronized (session) {
                    session.noteTransmitted(item.msgId);
                }
                if (txDialog != null && txDialog.isShowing()) {
                    txDialog.dismiss();
                }
                txDialog = null;
                txBusy = false;
                setStatus(vox ? "Sent (VOX). Listening…"
                        : "Sent. Release PTT. Listening…");
                if (currentTab == 0) refreshChat();
                pumpTxQueue();
            });
        }, "jl1-tx").start();
    }

    /** Stop button: halt playback and drop everything queued. */
    private void stopTxQueue() {
        audio.stopTx();
        int dropped = txQueue.size();
        txQueue.clear();
        setStatus("TX stopped"
                + (dropped > 0 ? " — " + dropped + " queued dropped" : "")
                + ". Listening…");
        // playTxItem's completion clears txBusy and pumps (empty).
    }

    /**
     * Every send entry point (composer, CQ, HELLO, beacon, Quick
     * Send incl. favourite) goes through SendRouter: in Monkey
     * Talkie mode the binary JL1 request (type 0x65, sub-ops
     * 1 directed / 2 CQ / 3 quick — docs/BT-COMPANION.md), in
     * Audio mode the acoustic session as before. No button takes
     * a different route than manual chat, and every send shows
     * queued/refusal feedback where the user is: header status
     * always, a toast off the Chats tab, plus the chat bubble.
     * (Field bug 2026-12-24: Quick/CQ/HELLO only updated a bubble
     * in Channel, so off the Chats tab they looked dead.)
     */
    private void sendText(String rawText, String dst) {
        SendRouter.Route route = SendRouter.route(
                BROADCAST.equals(dst)
                        ? SendRouter.Entry.CHAT_BROADCAST
                        : SendRouter.Entry.CHAT_DIRECTED,
                connectionMode == 1);
        if (route.isBluetooth()) {
            sendViaMonkey(route, rawText, dst, -1, "JL1");
            return;
        }
        String text = withLocation(rawText);
        try {
            int msgId; synchronized (session) { msgId = session.sendChat(text, dst); }
            Msg m = new Msg();
            m.from = callsign; m.dst = dst; m.text = text;
            m.rawText = rawText; m.viaBt = false;
            m.at = System.currentTimeMillis(); m.msgId = msgId; m.mine = true;
            m.ackEntry = ackTracker.register(dst, text, msgId, m.at, m);
            if (m.ackEntry != null) {
                ackTracker.noteAttempt(m.ackEntry, 1,
                        ackAttempts, 0);
            }
            m.status = BROADCAST.equals(dst) ? "broadcast · no ACK"
                    : "sent · " + AckRetry.waitingLabel(1,
                            ackAttempts, 0, m.at);
            addOwnMessage(dst, m);
            if (currentTab == 0) refreshChat();
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    /** "Send CQ" button: CQ frame acoustically, sub-op 2 over BT. */
    private void sendCq() {
        SendRouter.Route route = SendRouter.route(
                SendRouter.Entry.CQ, connectionMode == 1);
        if (route.isBluetooth()) {
            sendViaMonkey(route,
                    SendRouter.btPayloadText(SendRouter.Entry.CQ, null),
                    BROADCAST, -1, "CQ");
            return;
        }
        String cqText = withLocation("CQ " + callsign);
        synchronized (session) { session.cq(cqText); }
        Msg m = new Msg();
        m.from = callsign; m.dst = BROADCAST; m.text = cqText;
        m.at = System.currentTimeMillis(); m.mine = true;
        m.status = "broadcast · no ACK";
        addOwnMessage(BROADCAST, m);
        setStatus("CQ queued (acoustic) — " + txHint());
    }

    /** "Send HELLO" button, one-shot; the beacon repeats this. */
    private void sendHello() {
        sendHelloEntry(SendRouter.Entry.HELLO, "HELLO");
    }

    /**
     * One beacon transmission for BeaconController. False (which
     * stops the beacon) when Bluetooth mode has no radio to send
     * through; a later radio refusal also stops it, so a beacon
     * never retries into the void or double-sends.
     */
    private boolean sendBeaconOnce() {
        if (connectionMode == 1 && !bt.isReady()) {
            setStatus("Beacon stopped — Monkey Talkie not connected");
            toast("Beacon stopped — connect the Monkey Talkie first");
            if (currentTab == 1) showTab(1);
            return false;
        }
        sendHelloEntry(SendRouter.Entry.BEACON, "Beacon");
        return true;
    }

    private void sendHelloEntry(SendRouter.Entry entry, String label) {
        SendRouter.Route route = SendRouter.route(
                entry, connectionMode == 1);
        if (route.isBluetooth()) {
            // No HELLO sub-op on the binary path: a HELLO/beacon
            // goes as CQ broadcast text, plain "HELLO" — the
            // radio adds its own identity/grid (v0.2.15).
            sendViaMonkey(route,
                    SendRouter.btPayloadText(entry, null),
                    BROADCAST, -1, label);
            return;
        }
        synchronized (session) { session.hello("JL1 Chat Android",
                sendLocation == SendLocation.Mode.OFF ? "" : effectiveGrid()); }
        Msg m = new Msg();
        m.from = callsign; m.dst = BROADCAST;
        m.text = "HELLO " + callsign
                + (sendLocation == SendLocation.Mode.OFF
                        ? "" : " " + effectiveGrid());
        m.at = System.currentTimeMillis(); m.mine = true;
        m.status = label + " · broadcast · no ACK";
        addOwnMessage(BROADCAST, m);
        setStatus(label + " queued (acoustic) — " + txHint());
    }

    /** Quick Send tap (templates + favourite): index over BT. */
    private void sendQuick(int index) {
        SendRouter.Route route = SendRouter.route(
                SendRouter.Entry.QUICK, connectionMode == 1);
        if (route.isBluetooth()) {
            sendViaMonkey(route, null, BROADCAST, index, "Quick Send");
        } else {
            sendText(callsign + " " + TEMPLATES[index], BROADCAST);
        }
    }

    /**
     * The one Bluetooth send path for every entry point.
     * Identity in the radio (v0.2.15): the app sends plain user
     * text only — directed sub-op 1, CQ/HELLO/beacon sub-op 2
     * ("CQ" / "HELLO" / typed channel text), Quick Send sub-op 3
     * (template index). No app callsign, grid or GPS is appended
     * here; the radio composes the on-air text from its own
     * identity and send-location setting. The bubble shows the
     * plain text/template, and a directed bubble carries the
     * ACK state: pending …, green check, or the refusal reason.
     */
    private void sendViaMonkey(SendRouter.Route route, String rawText,
                               String dst, int quickIndex, String label) {
        Msg m = new Msg();
        m.from = effectiveIdentity(); m.dst = dst; m.mine = true;
        m.viaBt = true;
        m.at = System.currentTimeMillis();
        String text = null;
        if (route == SendRouter.Route.BT_QUICK) {
            m.text = TEMPLATES[quickIndex];
        } else {
            text = rawText == null ? "" : rawText.trim();
            m.text = text;
        }
        m.rawText = text;
        if (route == SendRouter.Route.BT_DIRECTED) {
            m.ackEntry = ackTracker.register(dst, text, -1, m.at, m);
        }
        if (!bt.isReady()) {
            m.status = "not sent — Monkey Talkie not connected (Settings)";
            m.failReason = "not sent — Monkey Talkie not connected";
            ackTracker.fail(m.ackEntry, m.failReason);
            addOwnMessage(dst, m);
            if (currentTab == 0) refreshChat();
            setStatus(label + " not sent — Monkey Talkie not connected");
            toast("Connect the Monkey Talkie in Settings first");
            return;
        }
        m.status = label + " via Monkey Talkie · waiting for radio…"
                + " · radio adds its own identity";
        addOwnMessage(dst, m);
        if (currentTab == 0) refreshChat();
        setStatus(m.status);
        btConsole(route == SendRouter.Route.BT_QUICK
                ? "> JL1 Quick Send " + (quickIndex + 1) + ": "
                        + TEMPLATES[quickIndex]
                : route == SendRouter.Route.BT_DIRECTED
                        ? "> JL1 send " + dst + ": " + text
                        : "> JL1 CQ: " + text);
        final boolean beaconSend = "Beacon".equals(label);
        FerriteClient.CommandCallback done = (status, output) ->
                ui.post(() -> {
                    String out = output == null ? "" : output.trim();
                    if (status == FerriteLink.STATUS_OK) {
                        m.msgId = AckTracker.parseQueuedMsgId(out);
                        ackTracker.setMsgId(m.ackEntry, m.msgId);
                        m.status = label + " via Monkey Talkie · " + out
                                + (m.ackEntry != null
                                        ? " · " + AckRetry
                                                .radioWaitingLabel(
                                                        m.at,
                                                        System.currentTimeMillis())
                                        : "")
                                + " · radio identity";
                        btConsole("JL1 " + label + ": " + out);
                    } else if (out.startsWith("Update Monkey")) {
                        m.status = "not sent — " + out;
                        m.failReason = "not sent — update Monkey "
                                + "Talkie firmware";
                        ackTracker.fail(m.ackEntry, m.failReason);
                        btConsole(out);
                        if (beaconSend && beacon != null) beacon.stop();
                    } else {
                        m.status = "radio refused: " + out;
                        m.failReason = "radio refused: " + out;
                        ackTracker.fail(m.ackEntry, m.failReason);
                        btConsole("JL1 " + label + " refused ("
                                + FerriteLink.statusName(status) + "): "
                                + out);
                        if (beaconSend && beacon != null) beacon.stop();
                    }
                    syncMessage(m);
                    // Visible wherever the user tapped: header
                    // always, toast when the bubble is off-screen.
                    setStatus(m.status);
                    if (currentTab != 0) toast(m.status);
                    if (currentTab == 0) refreshChat();
                    if (beaconSend && currentTab == 1) showTab(1);
                });
        switch (route) {
            case BT_DIRECTED: ferrite.jl1Send(dst, text, done); break;
            case BT_QUICK: ferrite.jl1Quick(quickIndex + 1, done); break;
            default: ferrite.jl1Cq(text, done); break;
        }
    }

    private void btConsole(String line) {
        if (line == null || line.isEmpty()) return;
        for (String part : line.split("\n")) {
            if (!part.trim().isEmpty()) btLog.add(part);
        }
        while (btLog.size() > 200) btLog.remove(0);
        if (btLogView != null) btLogView.setText(joinLog());
    }

    private final FerriteClient.Listener ferriteListener =
            new FerriteClient.Listener() {
        @Override public void onConsole(String line) {
            ui.post(() -> btConsole(line));
        }
        @Override public void onStatus(String status) {
            ui.post(() -> {
                setStatus(status);
                btStatusText = status;
                if (btStatusView != null) btStatusView.setText(status);
                BtForegroundService.updateStatus(MainActivity.this, status);
            });
        }
        @Override public void onReady(FerriteLink.Hello hello) {
            ui.post(() -> {
                btEverReady = true;
                persistLogSeq(ferrite.lastDeliveredSeq());
                reconnectBackoff.reset();
                btStatusText = "Connected · Monkey Talkie "
                        + (hello == null ? "" : hello.firmwareVersion)
                        + (hello != null && hello.hasJl1()
                                ? " · JL1 send + receive via radio"
                                : " · JL1 receiving only — update "
                                        + "Monkey Talkie firmware to "
                                        + "send via Bluetooth");
                if (btStatusView != null) btStatusView.setText(btStatusText);
                BtForegroundService.updateStatus(
                        MainActivity.this, btStatusText);
                if (currentTab == 3) showTab(3);
            });
        }
        @Override public void onAuthNeeded() {
            ui.post(() -> {
                setStatus("Monkey Talkie asks for its PIN (Settings)");
                btStatusText = "PIN needed — enter the radio PIN "
                        + "below and save it (never retried automatically)";
                if (btStatusView != null) btStatusView.setText(btStatusText);
                BtForegroundService.updateStatus(
                        MainActivity.this, btStatusText);
            });
        }
        @Override public void onJl1Log(FerriteLink.LogRecord record,
                                       FerriteLink.Jl1Log jl1,
                                       boolean live) {
            ui.post(() -> {
                persistLogSeq(record.seq);
                handleBtJl1(record, jl1, live);
            });
        }
        @Override public void onJl1Status(FerriteLink.Jl1Status status) {
            ui.post(() -> {
                radioStatus = status;
                configurePsk();
                if (radioIdentityView != null) {
                    radioIdentityView.setText(radioIdentityText());
                }
                if (connectionMode == 1 && bt.isReady()) {
                    btStatusText = "Connected · Monkey Talkie · "
                            + status.identityLine()
                            + (status.freq10Hz > 0
                                    ? " · " + String.format(Locale.US,
                                            "%.3f MHz", status.freqMHz())
                                    : "");
                    setStatus(btStatusText);
                    if (btStatusView != null) {
                        btStatusView.setText(btStatusText);
                    }
                    BtForegroundService.updateStatus(
                            MainActivity.this, btStatusText);
                }
            });
        }
        @Override public void onOtherLog(FerriteLink.LogRecord record) {
            ui.post(() -> {
                persistLogSeq(record.seq);
                btConsole("[log] " + record.name + ": " + record.text);
            });
        }
    };

    /** A JL1 message the radio decoded, from its event log. */
    private void handleBtJl1(FerriteLink.LogRecord record,
                             FerriteLink.Jl1Log jl1, boolean live) {
        btConsole("[JL1 " + String.format(Locale.US, "%.3f MHz",
                record.freqMHz()) + "] " + jl1.from
                + (jl1.broadcast ? "" : " > " + jl1.dst) + ": " + jl1.text);
        if (jl1.ack) {
            // ACK is never a chat bubble (v0.2.15): the green
            // check lands on the sent directed bubble. No
            // unread, no sound, no station entry for an ACK.
            handleAck(jl1.from, jl1.dst, jl1.ackMsgId);
            return;
        }
        if (record.isPart()) {
            if (btDupLongHeads.contains(jl1.from + "/" + record.id)) {
                // Continuation of a retransmitted long message:
                // already shown once, do not append it again.
                return;
            }
            Msg head = btLongMessages.get(jl1.from + "/" + record.id);
            if (head != null) {
                head.text = head.text + jl1.text;
                syncMessage(head);
                if (currentTab == 0) refreshChat();
                return;
            }
            // Head never seen (app started mid-message): fall through
            // and show the fragment rather than dropping it.
        }
        Incoming in = addIncoming(jl1.from, jl1.dst, jl1.broadcast,
                jl1.text, null, null, false, -1);
        if (record.isLongHead()) {
            if (in.duplicate) {
                if (btDupLongHeads.size() > 64) btDupLongHeads.clear();
                btDupLongHeads.add(jl1.from + "/" + record.id);
            } else {
                btLongMessages.put(jl1.from + "/" + record.id, in.msg);
            }
        }
        // Sound for received messages, never for ACKs or our own
        // callsign. The 2.5 s throttle in playRxSound makes a
        // catch-up batch (live == false) beep at most once; seed
        // history is never delivered, so it never beeps.
        if (!in.duplicate
                && !ChatRouting.sameStation(jl1.from,
                        effectiveIdentity())) {
            playRxSound();
        }
        setStatus("Heard " + jl1.from + " via Monkey Talkie");
    }


    // ------------------------------------------------- message history
    // Persistent history + delete (v0.2.17). The model, caps
    // and corruption tolerance live in MessageHistory; here we
    // own the app-private file and keep bubbles, unread badge,
    // dedupe and the ACK tracker in step with the records.

    private File historyFile() {
        return new File(getFilesDir(), "message-history.txt");
    }

    /**
     * Restore chats, All messages, unread badge, stations,
     * dedupe and ACK states from the stored history. A message
     * that was still waiting for its ACK when the app stopped
     * comes back UNKNOWN (green check only if a late ACK with
     * the exact id still lands), never stuck waiting. Any
     * failure starts empty with a note in Settings — startup
     * must never crash on stored state.
     */
    private void loadHistory() {
        try {
            File file = historyFile();
            if (!file.exists()) return;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (FileInputStream in = new FileInputStream(file)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    bytes.write(buffer, 0, read);
                }
            }
            MessageHistory.Loaded loaded = MessageHistory.parse(
                    new String(bytes.toByteArray(),
                            StandardCharsets.UTF_8));
            history = loaded.history;
            if (loaded.skipped > 0) {
                historyNote = loaded.skipped
                        + " corrupt history record(s) were skipped "
                        + "on load; the rest was restored.";
            }
            long now = System.currentTimeMillis();
            for (MessageHistory.Record r : history.records()) {
                Msg m = msgFromRecord(r);
                chatFor(m.chatKey).add(m);
                if (m.alsoChannel) chatFor(BROADCAST).add(m);
                allMessages.add(m);
                if (!m.mine) {
                    // Heard stations come back with the history
                    // (no PSK re-report for old messages).
                    if (m.from != null && !"?".equals(m.from)) {
                        Station station = stations.get(m.from);
                        if (station == null) {
                            station = new Station();
                            station.identity = m.from;
                            stations.put(m.from, station);
                        }
                        if (m.at >= station.lastAt) {
                            station.lastAt = m.at;
                            if (m.snr != null) station.snr = m.snr;
                            Distance.Parsed heard =
                                    Distance.parse(m.text);
                            if (heard != null
                                    && !heard.grid.isEmpty()) {
                                station.grid = heard.grid;
                            }
                        }
                    }
                    // A retransmission right after the restart
                    // still collapses into this bubble (xN).
                    if (now - m.at < MessageDedupe.WINDOW_MS) {
                        dedupe.restore(m.from, m.dst, m.text,
                                m.ack, m.msgId, m.at,
                                m.repeatCount);
                        dedupeBubbles.put(MessageDedupe.key(
                                m.from, m.dst, m.text, m.ack,
                                m.msgId), m);
                    }
                }
            }
            unread.restore(history.unreadCounts());
        } catch (Throwable t) {
            history = new MessageHistory();
            chats.clear();
            chats.put(BROADCAST, new ArrayList<>());
            allMessages.clear();
            historyNote = "Message history could not be loaded ("
                    + t.getClass().getSimpleName()
                    + ") — starting empty; new messages are "
                    + "stored again.";
        }
    }

    private Msg msgFromRecord(MessageHistory.Record r) {
        Msg m = new Msg();
        m.historyId = r.id;
        m.chatKey = r.chatKey;
        m.alsoChannel = r.alsoChannel;
        m.from = r.from;
        m.dst = r.dst;
        m.text = r.text;
        m.rawText = r.rawText.isEmpty() ? null : r.rawText;
        m.status = r.status;
        m.failReason = r.failReason;
        m.mine = r.mine;
        m.ack = r.ack;
        m.viaBt = r.viaBt;
        m.unread = r.unread;
        m.at = r.at;
        m.msgId = r.msgId;
        m.repeatCount = r.repeatCount;
        m.snr = r.hasSnr ? r.snr : null;
        if (m.mine
                && r.ackState != MessageHistory.AckState.NONE) {
            AckTracker.Entry entry = ackTracker.register(
                    r.dst, r.text, r.msgId, r.at, m);
            if (entry != null) {
                entry.state = AckTracker.State.valueOf(
                        r.ackState.name());
                entry.ackAt = r.ackAt;
                entry.failReason = r.ackFailReason;
                entry.maxAttempts = r.ackMaxAttempts;
                entry.attempt = r.ackMaxAttempts;
                m.ackEntry = entry;
            }
        }
        return m;
    }

    private void fillRecord(MessageHistory.Record r, Msg m) {
        r.chatKey = m.chatKey == null ? BROADCAST : m.chatKey;
        r.alsoChannel = m.alsoChannel;
        r.from = m.from == null ? "" : m.from;
        r.dst = m.dst == null ? BROADCAST : m.dst;
        r.text = m.text == null ? "" : m.text;
        r.rawText = m.rawText == null ? "" : m.rawText;
        r.status = m.status == null ? "" : m.status;
        r.failReason = m.failReason == null ? "" : m.failReason;
        r.mine = m.mine;
        r.ack = m.ack;
        r.viaBt = m.viaBt;
        r.unread = m.unread;
        r.at = m.at;
        r.msgId = m.msgId;
        r.repeatCount = Math.max(1, m.repeatCount);
        r.hasSnr = m.snr != null;
        r.snr = m.snr == null ? 0 : m.snr;
        if (m.ackEntry == null) {
            r.ackState = MessageHistory.AckState.NONE;
            r.ackAt = -1;
            r.ackMaxAttempts = 0;
            r.ackFailReason = "";
        } else {
            r.ackState = MessageHistory.AckState.valueOf(
                    m.ackEntry.state.name());
            r.ackAt = m.ackEntry.ackAt;
            r.ackMaxAttempts = m.ackEntry.maxAttempts;
            r.ackFailReason = m.ackEntry.failReason == null
                    ? "" : m.ackEntry.failReason;
        }
    }

    /** Store a new bubble; pruned oldest bubbles go with it. */
    private void registerHistory(Msg m) {
        MessageHistory.Record record = new MessageHistory.Record();
        fillRecord(record, m);
        List<MessageHistory.Record> pruned = history.add(record);
        m.historyId = record.id;
        for (MessageHistory.Record old : pruned) {
            Msg bubble = bubbleByHistoryId(old.id);
            if (bubble != null && bubble != m) {
                removeBubble(bubble);
            }
        }
        persistHistory();
    }

    /** A bubble changed (ACK, repeat, status): store it again. */
    private void syncMessage(Msg m) {
        if (m == null || m.historyId <= 0) return;
        MessageHistory.Record record = history.byId(m.historyId);
        if (record == null) return;
        fillRecord(record, m);
        persistHistory();
    }

    /** Write the history file (temp file + rename, atomic). */
    private void persistHistory() {
        try {
            File file = historyFile();
            File tmp = new File(getFilesDir(),
                    "message-history.txt.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(history.serialize()
                        .getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream out =
                        new FileOutputStream(file)) {
                    out.write(history.serialize()
                            .getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
        } catch (Throwable t) {
            historyNote = "Message history could not be saved ("
                    + t.getClass().getSimpleName() + ").";
        }
    }

    private Msg bubbleByHistoryId(long historyId) {
        for (Msg m : allMessages) {
            if (m.historyId == historyId) return m;
        }
        return null;
    }

    /**
     * Take one bubble out of every list and tracker it lives
     * in (chat, Channel copy, All messages, dedupe, ACK,
     * long-message parts). The history record is the caller's
     * job. Deleting forgets the dedupe entry: hearing the
     * same message again afterwards shows it as new.
     */
    private void removeBubble(Msg m) {
        allMessages.remove(m);
        List<Msg> chat = chats.get(m.chatKey);
        if (chat != null) chat.remove(m);
        if (m.alsoChannel) {
            List<Msg> channel = chats.get(BROADCAST);
            if (channel != null) channel.remove(m);
        }
        if (!m.mine) {
            dedupe.forget(m.from, m.dst, m.text, m.ack, m.msgId);
        }
        dedupeBubbles.values().removeIf(b -> b == m);
        btLongMessages.values().removeIf(b -> b == m);
        ackTracker.forget(m.ackEntry);
    }

    /** Badge counts always derive from the stored flags. */
    private void syncUnread() {
        unread.restore(history.unreadCounts());
        updateUnreadBadges();
    }

    /**
     * Opening a chat (or All messages) clears its unread
     * flags in the history too, so the badge is right after
     * a restart as well.
     */
    private void markChatRead(String key) {
        if (key == null) return;
        int changed = history.markRead(key);
        if (changed > 0) {
            boolean all = UnreadChats.ALL.equals(key);
            for (Msg m : allMessages) {
                if (m.unread && (all || key.equals(m.chatKey))) {
                    m.unread = false;
                }
            }
            persistHistory();
        }
        syncUnread();
    }

    /**
     * Delete one message everywhere it shows, with an Undo
     * bar (no confirmation needed for a single message).
     */
    private void deleteMessage(Msg m) {
        if (m == null) return;
        undoMsg = m;
        MessageHistory.Record record = history.byId(m.historyId);
        undoRecord = record == null ? null : record.copy();
        undoHistoryIndex = history.indexOf(m.historyId);
        undoAllIndex = allMessages.indexOf(m);
        List<Msg> chat = chats.get(m.chatKey);
        undoChatIndex = chat == null ? -1 : chat.indexOf(m);
        List<Msg> channel = chats.get(BROADCAST);
        undoChannelIndex = m.alsoChannel && channel != null
                ? channel.indexOf(m) : -1;
        history.delete(m.historyId);
        removeBubble(m);
        syncUnread();
        persistHistory();
        if (currentTab == 0) refreshChat();
        showUndoBar();
    }

    /** Put the last deleted message back exactly where it was. */
    private void undoDelete() {
        hideUndoBar();
        Msg m = undoMsg;
        if (m == null || undoRecord == null) return;
        undoMsg = null;
        history.restoreAt(undoHistoryIndex, undoRecord);
        undoRecord = null;
        insertAt(allMessages, undoAllIndex, m);
        insertAt(chatFor(m.chatKey), undoChatIndex, m);
        if (m.alsoChannel) {
            insertAt(chatFor(BROADCAST), undoChannelIndex, m);
        }
        if (m.ackEntry != null) {
            AckTracker.Entry old = m.ackEntry;
            AckTracker.Entry entry = ackTracker.register(
                    m.dst, m.text, m.msgId, m.at, m);
            if (entry != null) {
                entry.state = old.state;
                entry.ackAt = old.ackAt;
                entry.failReason = old.failReason;
                entry.maxAttempts = old.maxAttempts;
                entry.attempt = old.attempt;
                m.ackEntry = entry;
            }
        }
        if (!m.mine
                && System.currentTimeMillis() - m.at
                        < MessageDedupe.WINDOW_MS) {
            dedupe.restore(m.from, m.dst, m.text, m.ack,
                    m.msgId, m.at, m.repeatCount);
            dedupeBubbles.put(MessageDedupe.key(m.from, m.dst,
                    m.text, m.ack, m.msgId), m);
        }
        syncUnread();
        persistHistory();
        if (currentTab == 0) refreshChat();
    }

    private static void insertAt(List<Msg> list, int index, Msg m) {
        int at = index < 0 ? list.size()
                : Math.min(index, list.size());
        list.add(at, m);
    }

    /** Small Undo bar over the chat, gone after a few seconds. */
    private void showUndoBar() {
        if (rootFrame == null) return;
        hideUndoBar();
        undoBar = new LinearLayout(this);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setBackground(rounded(PANEL, dp(14), LINE));
        undoBar.setPadding(dp(16), dp(6), dp(8), dp(6));
        TextView label = text("Message deleted", 15, TEXT);
        undoBar.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button undo = new Button(this);
        undo.setText("Undo");
        undo.setTextColor(GREEN2);
        undo.setAllCaps(false);
        undo.setBackgroundColor(Color.TRANSPARENT);
        undo.setOnClickListener(v -> undoDelete());
        undoBar.addView(undo);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.setMargins(dp(12), 0, dp(12), dp(84));
        rootFrame.addView(undoBar, lp);
        undoHideRunnable = this::hideUndoBar;
        ui.postDelayed(undoHideRunnable, 6000);
    }

    private void hideUndoBar() {
        if (undoHideRunnable != null) {
            ui.removeCallbacks(undoHideRunnable);
            undoHideRunnable = null;
        }
        if (undoBar != null && rootFrame != null) {
            rootFrame.removeView(undoBar);
        }
        undoBar = null;
    }

    /**
     * Clear one chat (or everything from All messages), after
     * a destructive confirmation that says what goes: the
     * messages also leave All messages, and directed messages
     * shown in Channel leave their own chat too (one record).
     * Heard stations stay — they are not messages.
     */
    private void confirmClearChat(String key) {
        int count = history.countInChat(key);
        String label = UnreadChats.ALL.equals(key)
                ? "all messages" : chatLabel(key);
        if (count == 0) {
            toast("Nothing to clear in " + label);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear " + label + "?")
                .setMessage("Delete " + count + " message"
                        + (count == 1 ? "" : "s") + " from "
                        + label + "? They also disappear from "
                        + "All messages"
                        + (BROADCAST.equals(key)
                                ? " and from their own directed "
                                        + "chats" : "")
                        + ". This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) ->
                        clearChatMessages(key))
                .show();
    }

    private void clearChatMessages(String key) {
        List<MessageHistory.Record> removed =
                history.clearChat(key);
        for (MessageHistory.Record r : removed) {
            Msg bubble = bubbleByHistoryId(r.id);
            if (bubble != null) removeBubble(bubble);
        }
        hideUndoBar();
        undoMsg = null;
        undoRecord = null;
        syncUnread();
        persistHistory();
        if (currentTab == 0) refreshChat();
        toast("Cleared " + removed.size() + " message"
                + (removed.size() == 1 ? "" : "s"));
    }

    /** Settings: clear the whole stored history, confirmed. */
    private void confirmClearAllHistory() {
        int count = history.size();
        if (count == 0) {
            toast("Message history is already empty");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear all message history?")
                .setMessage("Delete all " + count + " stored "
                        + "message" + (count == 1 ? "" : "s")
                        + " from every chat and All messages? "
                        + "This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete all", (d, w) -> {
                    clearChatMessages(UnreadChats.ALL);
                    if (currentTab == 3) showTab(3);
                })
                .show();
    }

    // ------------------------------------------------------------ RX events
    private List<Msg> chatFor(String key) {
        List<Msg> list = chats.get(key);
        if (list == null) { list = new ArrayList<>(); chats.put(key, list); }
        return list;
    }

    /** Own message: in its chat and in All messages, never unread. */
    private void addOwnMessage(String dst, Msg m) {
        m.chatKey = dst;
        m.unread = false;
        chatFor(dst).add(m);
        allMessages.add(m);
        registerHistory(m);
    }

    private String chatLabel(String key) {
        if (UnreadChats.ALL.equals(key)) return "🌐 All messages";
        if (BROADCAST.equals(key)) return "📻 Channel";
        return key;
    }

    private String chatChipLabel(String key) {
        return UnreadChats.badge(unread.count(key)) + chatLabel(key);
    }

    /** Refresh the red unread dots on the Chats tab and chat picker. */
    private void updateUnreadBadges() {
        if (tabButtons != null && tabButtons.length > 0) {
            tabButtons[0].setText(UnreadChats.badge(unread.total())
                    + "Chats");
        }
        for (Map.Entry<String, Button> e : chatPickerButtons.entrySet()) {
            e.getValue().setText(chatChipLabel(e.getKey()));
        }
        // Quiet count on the persistent notification (no sound).
        BtForegroundService.updateUnread(this, unread.total());
    }

    /** Open a chat (or All messages) and clear its unread badge. */
    private void openChat(String key) {
        currentChat = key;
        markChatRead(key);
        showTab(0);
    }

    private Incoming addIncoming(String from, String dst, boolean broadcast,
                                 String text, Double snr) {
        return addIncoming(from, dst, broadcast, text, snr, null,
                false, -1);
    }

    /**
     * Every received message lands in All messages; directed ones
     * group under the peer (auto-created, chip included) and, when
     * not addressed to the app callsign, also in Channel — see
     * ChatRouting. An unknown sender can never silently vanish.
     *
     * Retransmissions (MessageDedupe: same sender+dst+text, or
     * same message id when the acoustic path carries one, within
     * 10 minutes) collapse into the first bubble: its time and
     * "xN (retransmitted)" count update, but no new bubble, no
     * extra unread count and no extra sound — on both the
     * Bluetooth log path and the acoustic path, catch-up after
     * reconnect included. ACKs dedupe the same way.
     */
    private Incoming addIncoming(String from, String dst, boolean broadcast,
                                 String text, Double snr,
                                 String statusOverride, boolean ack,
                                 int msgId) {
        long now = System.currentTimeMillis();
        MessageDedupe.Result deduped =
                dedupe.note(from, dst, text, ack, msgId, now);
        String dedupeKey = MessageDedupe.key(from, dst, text, ack, msgId);
        Incoming in = new Incoming();
        if (deduped.duplicate) {
            Msg existing = dedupeBubbles.get(dedupeKey);
            if (existing != null) {
                existing.repeatCount = deduped.count;
                existing.at = now;
                if (snr != null) existing.snr = snr;
                syncMessage(existing);
                in.msg = existing;
                in.duplicate = true;
                // Still heard: keep the station fresh, but no new
                // bubble/unread/sound for a retransmission.
                Distance.Parsed heardAgain = Distance.parse(text);
                noteStation(existing.from, snr,
                        heardAgain == null ? "" : heardAgain.grid);
                if (currentTab == 0) refreshChat();
                return in;
            }
            // Bubble map lost the entry (should not happen): fall
            // through and show it rather than dropping a message.
        }
        ChatRouting.Route route = ChatRouting.route(from, dst,
                broadcast, effectiveIdentity());
        Msg m = new Msg();
        m.from = from == null || from.trim().isEmpty() ? "?" : from;
        m.dst = dst; m.text = text;
        m.at = now; m.snr = snr; m.mine = false; m.ack = ack;
        m.status = statusOverride != null ? statusOverride
                : route.status + (route.forMe
                        ? connectionMode == 0
                                ? " · ACK sent"
                                : " · radio ACKs automatically"
                        : "");
        m.chatKey = route.chatKey;
        m.msgId = msgId;
        m.alsoChannel = route.alsoChannel;
        chatFor(route.chatKey).add(m);
        if (route.alsoChannel) chatFor(BROADCAST).add(m);
        allMessages.add(m);
        dedupeBubbles.put(dedupeKey, m);
        if (dedupeBubbles.size() > 512) dedupeBubbles.clear();
        boolean visible = activityResumed && currentTab == 0
                && (route.chatKey.equals(currentChat)
                        || UnreadChats.ALL.equals(currentChat)
                        || (route.alsoChannel
                                && BROADCAST.equals(currentChat)));
        // Unread is a flag on the stored record (v0.2.17), so
        // the badge survives a restart and deletes stay exact.
        m.unread = !visible;
        registerHistory(m);
        ensureChatChip(route.chatKey);
        syncUnread();
        // A grid sent with the message also places the station (and
        // feeds PSK Reporter), not just the distance label. The
        // station is auto-created: no manual adding needed.
        Distance.Parsed heard = Distance.parse(text);
        noteStation(m.from, snr, heard == null ? "" : heard.grid);
        if (currentTab == 0) refreshChat();
        setStatus("Heard " + m.from + (snr != null
                ? " · SNR " + String.format(Locale.US, "%.0f", snr) + " dB" : ""));
        in.msg = m;
        in.duplicate = false;
        return in;
    }

    /** Picker chip for a chat that just appeared, if the picker is up. */
    private void ensureChatChip(String key) {
        if (chatPickerLayout == null
                || chatPickerButtons.containsKey(key)) return;
        Button chip = chip(chatChipLabel(key), key.equals(currentChat));
        chip.setOnClickListener(v -> {
            if (StationTap.forChatChip(key, effectiveIdentity()).directed) {
                openStationChat(key);
            } else {
                openChat(key);
            }
        });
        chatPickerButtons.put(key, chip);
        int at = Math.max(0, chatPickerLayout.getChildCount() - 1);
        chatPickerLayout.addView(chip, at);
    }

    /**
     * Short notification sound for a received message (Settings
     * toggle, default on). Respects silent/vibrate ringer mode and
     * Do Not Disturb (total silence / alarms only); throttled so a
     * catch-up batch or a burst beeps at most once per 2.5 s. Works
     * with the screen off in Monkey Talkie mode, where the
     * foreground service keeps the process alive.
     */
    private void playRxSound() {
        if (!rxSound) return;
        long now = System.currentTimeMillis();
        if (now - lastRxSoundAt < 2500) return;
        try {
            AudioManager am = (AudioManager)
                    getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode()
                    != AudioManager.RINGER_MODE_NORMAL) return;
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                int filter = nm.getCurrentInterruptionFilter();
                if (filter == NotificationManager
                                .INTERRUPTION_FILTER_NONE
                        || filter == NotificationManager
                                .INTERRUPTION_FILTER_ALARMS) return;
            }
            Uri uri = RingtoneManager.getDefaultUri(
                    RingtoneManager.TYPE_NOTIFICATION);
            if (uri == null) return;
            Ringtone ringtone = RingtoneManager.getRingtone(this, uri);
            if (ringtone == null) return;
            ringtone.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            lastRxSoundAt = now;
            ringtone.play();
        } catch (Exception ignored) {
            // No sound must never break receiving.
        }
    }

    private boolean isForMe(String dst) {
        return ChatRouting.sameStation(dst, effectiveIdentity());
    }

    /**
     * A protocol ACK from the radio log (Bluetooth): put the
     * green check on the matching sent directed bubble — never
     * a bubble of its own, never unread/sound. An ACK addressed
     * to another station, for an unknown/old message, or a
     * repeat is a console note only.
     */
    private void handleAck(String from, String ackDst, int ackMsgId) {
        String me = effectiveIdentity();
        boolean identityKnown = connectionMode == 0
                || (radioStatus != null && radioStatus.identityKnown
                        && !radioStatus.identity.isEmpty());
        if (identityKnown && ackDst != null
                && !"*".equals(ackDst)
                && !ChatRouting.sameStation(ackDst, me)) {
            btConsole("ACK " + from + " > " + ackDst
                    + " overheard (not for " + me + ") — no bubble");
            return;
        }
        AckTracker.Result r = ackTracker.onAck(from, ackMsgId,
                System.currentTimeMillis());
        if (!r.matched()) {
            btConsole("ACK from " + from
                    + (ackMsgId >= 0 ? " msg " + ackMsgId : "")
                    + " matches no recent sent message — console only");
            return;
        }
        Msg m = (Msg) r.entry.ref;
        if (m != null) {
            m.status = "ACK received \u2713 from " + from;
            m.failReason = "";
            syncMessage(m);
        }
        if (r.duplicate) {
            btConsole("ACK from " + from + " again (duplicate) — "
                    + "check already on the sent bubble");
        } else {
            btConsole("ACK \u2713 from " + from
                    + " — check on the sent bubble");
            setStatus("ACK \u2713 from " + from);
        }
        if (currentTab == 0) refreshChat();
    }

    /**
     * Audio-mode ACK: same matching as Bluetooth (station + id,
     * oldest pending to that station as fallback, late ACK revives
     * a failed bubble) and always a visible note — an ACK that
     * matches nothing says so instead of vanishing silently.
     */
    private void handleAudioAck(String from, int msgId) {
        AckTracker.Result r = ackTracker.onAck(from, msgId,
                System.currentTimeMillis());
        if (!r.matched()) {
            setStatus("ACK from " + from + " msg " + msgId
                    + " — matches no recent sent message");
            return;
        }
        if (r.entry.ref instanceof Msg) {
            Msg m = (Msg) r.entry.ref;
            m.status = "ACK received \u2713 from " + from;
            m.failReason = "";
            syncMessage(m);
        }
        setStatus(r.duplicate
                ? "ACK \u2713 from " + from + " again (duplicate)"
                : "ACK \u2713 from " + from
                        + " — check on the sent bubble");
        if (currentTab == 0) refreshChat();
    }

    /** Audio session delivery ACK by message id: check on bubble. */
    private void markAck(int msgId) {
        AckTracker.Result r = ackTracker.onAckById(msgId,
                System.currentTimeMillis());
        if (r.matched() && r.entry.ref instanceof Msg) {
            Msg m = (Msg) r.entry.ref;
            m.status = "ACK received \u2713";
            m.failReason = "";
            syncMessage(m);
        } else {
            // Fallback for a bubble the tracker does not know.
            for (Msg m : allMessages) {
                if (m.mine && m.msgId == msgId) {
                    m.status = "ACK received \u2713";
                    m.failReason = "";
                    syncMessage(m);
                }
            }
        }
        if (currentTab == 0) refreshChat();
    }

    /** Audio session delivery verdict by message id. */
    private void markDelivery(int msgId, boolean ok, boolean confirmed,
                              boolean broadcast) {
        if (broadcast) return;
        if (ok && confirmed) {
            markAck(msgId);
            return;
        }
        // Attempt budget exhausted: gave-up state, distinct
        // from a refusal; tap the bubble to send again. A
        // late ACK still revives it to the green check.
        AckTracker.Entry e = ackTracker.gaveUpById(msgId,
                ackAttempts);
        if (e != null && e.ref instanceof Msg) {
            Msg m = (Msg) e.ref;
            m.status = AckRetry.gaveUpLabel(ackAttempts);
            m.failReason = m.status;
            syncMessage(m);
        } else {
            for (Msg m : allMessages) {
                if (m.mine && m.msgId == msgId && !m.viaBt) {
                    m.status = AckRetry.gaveUpLabel(ackAttempts);
                    m.failReason = m.status;
                    syncMessage(m);
                }
            }
        }
        setStatus(AckRetry.gaveUpLabel(ackAttempts));
        if (currentTab == 0) refreshChat();
    }

    private void noteStation(String identity, Double snr, String grid) {
        Station s = stations.get(identity);
        if (s == null) { s = new Station(); s.identity = identity; stations.put(identity, s); }
        if (snr != null) s.snr = snr;
        if (grid != null && !grid.isEmpty()) s.grid = grid;
        s.lastAt = System.currentTimeMillis();
        if (psk != null) {
            psk.heard(identity, s.grid,
                    snr == null ? null : (int) Math.round(snr));
        }
        if (currentTab == 1) showTab(1);
    }

    // ------------------------------------------------------------ UI shell
    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(12), dp(16), dp(8));
        header.setBackground(gradient(GRADIENT_TOP, PANEL));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView thumb = new ImageView(this);
        thumb.setImageResource(R.drawable.aap_thumb);
        titleRow.addView(thumb, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(10), 0, 0, 0);
        TextView title = new TextView(this);
        title.setText(wordmark(" JL1 Chat"));
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView sub = text("JungleLink radio chat · by DXJungle.nl 🍌", 13, MUTED);
        titleCol.addView(title);
        titleCol.addView(sub);
        titleRow.addView(titleCol);
        headerStatus = text("Starting…", 13, MUTED);
        headerStatus.setPadding(0, dp(4), 0, 0);
        header.addView(titleRow);
        header.addView(headerStatus);
        root.addView(header);

        // Audio scope + waterfall: Audio mode only, fed from the
        // existing capture/playback paths so the decoder is never
        // disturbed. In Monkey Talkie mode there is no audio to
        // look at: the panel is hidden entirely and the space goes
        // to the chats/console below (no capture runs for it).
        scope = new AudioScopeView(this);
        scope.setLowEndMode(lowEndDevice);
        LinearLayout.LayoutParams scopeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        scopeLp.setMargins(dp(10), dp(8), dp(10), dp(2));
        root.addView(scope, scopeLp);
        applyScopeVisibility();

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(PANEL);
        String[] names = {"Chats", "Stations", "Quick Send", "Settings"};
        tabButtons = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Button b = new Button(this);
            b.setText(names[i]);
            b.setTextSize(13);
            b.setAllCaps(false);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setOnClickListener(v -> showTab(index));
            tabButtons[i] = b;
            tabs.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(tabs);
        audio.setScopeListener(new AudioEngine.ScopeListener() {
            @Override public void onRxSamples(float[] samples) {
                if (scope != null && connectionMode == 0)
                    scope.pushSamples(samples, AudioScopeView.Mode.RX);
            }
            @Override public void onTxSamples(float[] samples) {
                if (scope != null && connectionMode == 0)
                    scope.pushSamples(samples, AudioScopeView.Mode.TX);
            }
            @Override public void onLevels(AudioLevels.Stats stats, boolean tx) {
                if (scope != null && connectionMode == 0)
                    scope.setLevelAlert(stats, tx);
            }
        });
        return root;
    }

    private void setStatus(String s) {
        if (headerStatus != null) headerStatus.setText(s);
    }

    /**
     * Keep the composer (text field + Send) above the on-screen
     * keyboard in every chat view (Channel, All messages,
     * directed). Field bug 2026-12-24: the keyboard covered the
     * composer, so Send needed the keyboard dismissed first.
     * The manifest declares adjustResize; on API 30+ we also take
     * over the window insets ourselves (decorFitsSystemWindows
     * off) and pad the root by the IME inset, so the whole
     * layout — chat list shrinking, composer at its bottom —
     * moves up deterministically instead of depending on the
     * OEM's adjust behaviour. Status/navigation bars are padded
     * the same way, so nothing slides under them either.
     */
    private void applyKeyboardInsets(FrameLayout rootFrame) {
        if (Build.VERSION.SDK_INT < 30) return; // adjustResize
        getWindow().setDecorFitsSystemWindows(false);
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right,
                    KeyboardInsets.bottomPadding(bars.bottom,
                            ime.bottom));
            if (KeyboardInsets.isKeyboardVisible(ime.bottom)
                    && chatScroll != null) {
                // Chat list just shrank: keep the last message
                // (and the composer under it) in view.
                chatScroll.post(() ->
                        chatScroll.fullScroll(View.FOCUS_DOWN));
            }
            return WindowInsets.CONSUMED;
        });
    }

    /** Focus the composer and raise the keyboard, ready to send. */
    private void focusComposer() {
        if (composer == null) return;
        composer.post(() -> {
            composer.requestFocus();
            composer.setSelection(composer.getText().length());
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(composer,
                        InputMethodManager.SHOW_IMPLICIT);
            }
            if (chatScroll != null) {
                chatScroll.post(() ->
                        chatScroll.fullScroll(View.FOCUS_DOWN));
            }
        });
    }

    /**
     * Tapping a station (Stations list, station chip, Reply in
     * message details) opens its directed chat ready to send:
     * composer targeted at the station and focused. See
     * StationTap for the routing rules.
     */
    private void openStationChat(String identity) {
        StationTap.Target target =
                StationTap.forStation(identity, effectiveIdentity());
        if (target.directed) chatFor(target.chatKey);
        currentChat = target.chatKey;
        markChatRead(target.chatKey);
        showTab(0);
        if (target.focusComposer) focusComposer();
    }

    /** Scope panel only in Audio mode; GONE (no space) over Bluetooth. */
    private void applyScopeVisibility() {
        if (scope != null) {
            scope.setVisibility(SendRouter.scopeVisible(connectionMode == 1)
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void showTab(int tab) {
        currentTab = tab;
        if (tab == 0) markChatRead(currentChat);
        for (int i = 0; i < tabButtons.length; i++) {
            tabButtons[i].setTextColor(i == tab ? GREEN2 : MUTED);
        }
        content.removeAllViews();
        switch (tab) {
            case 0: content.addView(buildChatsTab()); break;
            case 1: content.addView(buildStationsTab()); break;
            case 2: content.addView(buildQuickTab()); break;
            default: content.addView(buildSettingsTab()); break;
        }
        updateUnreadBadges();
    }

    // ------------------------------------------------------------ Chats tab
    private View buildChatsTab() {
        LinearLayout page = page();
        // Conversation picker (MeshCore-style list, compact chips row).
        LinearLayout picker = new LinearLayout(this);
        chatPickerLayout = picker;
        picker.setOrientation(LinearLayout.HORIZONTAL);
        ScrollView pickerScroll = new ScrollView(this);
        pickerScroll.addView(picker);
        chatPickerButtons.clear();
        java.util.List<String> pickerKeys = new ArrayList<>();
        pickerKeys.add(UnreadChats.ALL);
        pickerKeys.addAll(chats.keySet());
        for (String key : pickerKeys) {
            Button b = chip(chatChipLabel(key), key.equals(currentChat));
            b.setOnClickListener(v -> {
                // Station chip: straight to that chat, composer
                // targeted + focused. All/Channel just open.
                if (StationTap.forChatChip(key, effectiveIdentity()).directed) {
                    openStationChat(key);
                } else {
                    openChat(key);
                }
            });
            // Long-press a chat chip clears that chat (with
            // confirmation); All messages clears everything.
            b.setOnLongClickListener(v -> {
                confirmClearChat(key);
                return true;
            });
            chatPickerButtons.put(key, b);
            picker.addView(b);
        }
        Button newChat = chip("+ Station", false);
        newChat.setOnClickListener(v -> promptNewChat());
        picker.addView(newChat);
        Button clearChat = chip(UnreadChats.ALL.equals(currentChat)
                ? "\uD83D\uDDD1 Clear all" : "\uD83D\uDDD1 Clear chat",
                false);
        clearChat.setOnClickListener(v ->
                confirmClearChat(currentChat));
        picker.addView(clearChat);
        page.addView(pickerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        chatScroll = new ScrollView(this);
        chatList = new LinearLayout(this);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatList.setPadding(dp(12), dp(8), dp(12), dp(8));
        chatScroll.addView(chatList);
        page.addView(chatScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout composerRow = new LinearLayout(this);
        composerRow.setPadding(dp(10), dp(6), dp(10), dp(10));
        composer = new EditText(this);
        composer.setHint(UnreadChats.ALL.equals(currentChat)
                || BROADCAST.equals(currentChat)
                ? "Message to all stations…" : "Message to " + currentChat + "…");
        composer.setTextColor(TEXT);
        composer.setHintTextColor(MUTED);
        composer.setBackground(rounded(TILE, dp(20), LINE));
        composer.setPadding(dp(16), dp(10), dp(16), dp(10));
        composer.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && chatScroll != null) {
                chatScroll.postDelayed(() ->
                        chatScroll.fullScroll(View.FOCUS_DOWN), 250);
            }
        });
        composerRow.addView(composer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button send = new Button(this);
        send.setText("Send");
        send.setTextColor(PRIMARY_TEXT);
        send.setBackground(rounded(GREEN, dp(20)));
        send.setOnClickListener(v -> {
            String text = composer.getText().toString().trim();
            if (text.isEmpty()) return;
            composer.setText("");
            sendText(text, UnreadChats.ALL.equals(currentChat)
                    ? BROADCAST : currentChat);
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = dp(8);
        composerRow.addView(send, sendLp);
        page.addView(composerRow);

        refreshChat();
        return page;
    }

    private void promptNewChat() {
        EditText input = new EditText(this);
        input.setHint("Callsign, e.g. PD1ABC");
        input.setInputType(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        new AlertDialog.Builder(this)
                .setTitle("Directed chat")
                .setMessage("Messages to a station ask for an ACK.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open", (d, w) -> {
                    String call = input.getText().toString().trim().toUpperCase(Locale.US);
                    if (call.isEmpty()) return;
                    openStationChat(call);
                })
                .show();
    }

    /**
     * Bubbles show only the message (MessageDisplay cleans the
     * callsign/grid/GPS system info out of the body); tap or
     * long-press a bubble for the details — callsign, grid, GPS,
     * distance/bearing, time, ACK status. In All messages a
     * small sender header groups consecutive messages so the
     * overview stays readable; the bubble itself stays clean.
     */
    private void refreshChat() {
        if (chatList == null) return;
        chatList.removeAllViews();
        List<Msg> list = UnreadChats.ALL.equals(currentChat)
                ? allMessages : chatFor(currentChat);
        if (list.isEmpty()) {
            TextView empty = text(connectionMode == 1
                    ? "No messages yet.\n\nJL1 the Monkey Talkie "
                            + "decodes lands here; send a message, CQ "
                            + "or a Quick Send template via Bluetooth."
                    : "No messages yet.\n\nPut the phone near your radio "
                            + "speaker, watch the audio scope come alive, "
                            + "or send a Quick Send template like QRV JL1.",
                    15, MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(16));
            chatList.addView(empty);
        }
        boolean allView = UnreadChats.ALL.equals(currentChat);
        String lastHeader = null;
        for (Msg m : list) {
            if (allView) {
                String header = (m.mine ? "You" : m.from) + " > "
                        + (BROADCAST.equals(m.dst)
                                ? "Channel" : m.dst);
                if (!header.equals(lastHeader)) {
                    lastHeader = header;
                    TextView headerView = text(header, 12,
                            m.mine ? MUTED : GREEN2);
                    LinearLayout.LayoutParams hlp =
                            new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT);
                    hlp.gravity = m.mine ? Gravity.END : Gravity.START;
                    hlp.topMargin = dp(10);
                    chatList.addView(headerView, hlp);
                }
            }
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackground(m.mine ? rounded(SECONDARY, dp(14), SECONDARY_BORDER)
                    : rounded(TILE, dp(14), LINE));
            bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
            String clean = MessageDisplay.cleanText(m.text, m.from, m.ack);
            bubble.addView(text(clean, 16, TEXT));
            // ACK state on the sent bubble itself (v0.2.15):
            // pending …, green check, or the failure reason.
            // Same in the directed chat and All messages; an
            // ACK never appears as a separate bubble.
            if (m.mine && m.ackEntry != null
                    && m.ackEntry.state == AckTracker.State.ACKED) {
                TextView check = text("\u2713", 13, GREEN2);
                check.setGravity(Gravity.END);
                bubble.addView(check);
            } else if (m.mine && m.ackEntry != null
                    && m.ackEntry.state
                            == AckTracker.State.GAVE_UP) {
                // Gave up after the full attempt budget:
                // distinct from pending and from a refusal.
                bubble.addView(text("\u26a0 " + AckRetry
                        .gaveUpLabel(m.ackEntry.maxAttempts > 0
                                ? m.ackEntry.maxAttempts
                                : ackAttempts), 12, AMBER));
            } else if (m.mine && m.failReason != null
                    && !m.failReason.isEmpty()) {
                bubble.addView(text("\u26a0 " + m.failReason, 12, AMBER));
            } else if (m.mine && m.ackEntry != null
                    && m.ackEntry.state == AckTracker.State.PENDING) {
                // Show what the app is doing (v0.2.16): Audio
                // attempt x/N + countdown, BT radio waiting
                // time (radio retries, app does not resend).
                long now = System.currentTimeMillis();
                String pendingLabel = m.viaBt
                        ? "\u2026 " + AckRetry.radioWaitingLabel(
                                m.at, now)
                        : "\u2026 " + AckRetry.waitingLabel(
                                Math.max(1, m.ackEntry.attempt),
                                m.ackEntry.maxAttempts > 0
                                        ? m.ackEntry.maxAttempts
                                        : ackAttempts,
                                m.ackEntry.nextAttemptAt, now);
                TextView pending = text(pendingLabel, 11, MUTED);
                pending.setGravity(Gravity.END);
                bubble.addView(pending);
            }
            bubble.setContentDescription(clean + ". Tap for details.");
            bubble.setOnClickListener(v -> showMessageDetails(m));
            bubble.setOnLongClickListener(v -> {
                showMessageDetails(m);
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = m.mine ? Gravity.END : Gravity.START;
            lp.topMargin = dp(6);
            lp.leftMargin = m.mine ? dp(48) : 0;
            lp.rightMargin = m.mine ? 0 : dp(48);
            chatList.addView(bubble, lp);
        }
        if (chatScroll != null) {
            chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    /**
     * Everything the clean bubble hides, one tap away: who, to
     * whom, when, grid/GPS as sent, distance/bearing when
     * computable, SNR, ACK/delivery status, retransmissions and
     * the exact on-air text. Reply/Open chat jumps to the
     * directed chat ready to send (the old All-messages tap).
     */
    private void showMessageDetails(Msg m) {
        MessageDisplay.Display display =
                MessageDisplay.display(m.text, m.from, m.ack);
        StringBuilder sb = new StringBuilder();
        sb.append("From: ").append(m.mine
                ? "You (" + m.from + ")" : m.from).append('\n');
        sb.append("To: ").append(BROADCAST.equals(m.dst)
                ? "Channel (all stations)" : m.dst).append('\n');
        sb.append("Time: ").append(new SimpleDateFormat(
                "dd MMM HH:mm:ss", Locale.US).format(new Date(m.at)))
                .append('\n');
        String grid = display.grid;
        Station station = stations.get(m.from);
        if (grid.isEmpty() && station != null && !station.grid.isEmpty()) {
            grid = station.grid;
        }
        if (!grid.isEmpty()) sb.append("Grid: ").append(grid).append('\n');
        if (!display.gps.isEmpty()) {
            sb.append("GPS: ").append(display.gps).append('\n');
        }
        if (!m.mine) {
            Distance.Parsed heard = Distance.parse(m.text);
            if (heard == null && !grid.isEmpty()) {
                heard = Distance.parseGrid(grid);
            }
            String distance = distanceLabel(heard);
            if (!distance.isEmpty()) {
                sb.append("Distance: ").append(distance).append('\n');
            }
        }
        if (m.snr != null) {
            sb.append("SNR: ").append(String.format(Locale.US,
                    "%.0f", m.snr)).append(" dB\n");
        }
        if (m.ackEntry != null) {
            sb.append("ACK: ");
            long now = System.currentTimeMillis();
            switch (m.ackEntry.state) {
                case ACKED:
                    sb.append("received \u2713");
                    if (m.ackEntry.ackAt > 0) {
                        sb.append(" at ").append(new SimpleDateFormat(
                                "HH:mm:ss", Locale.US).format(
                                        new Date(m.ackEntry.ackAt)));
                    }
                    break;
                case GAVE_UP:
                    sb.append(AckRetry.gaveUpLabel(
                            m.ackEntry.maxAttempts > 0
                                    ? m.ackEntry.maxAttempts
                                    : ackAttempts));
                    sb.append("\nSend again below resends it "
                            + "manually as a new message.");
                    break;
                case FAILED:
                    sb.append("failed — ")
                            .append(m.ackEntry.failReason);
                    break;
                case UNKNOWN:
                    sb.append(AckRetry.unknownLabel());
                    sb.append("\nSend again below resends it "
                            + "manually as a new message.");
                    break;
                default:
                    sb.append(m.viaBt
                            ? AckRetry.radioWaitingLabel(m.at, now)
                            : AckRetry.waitingLabel(
                                    Math.max(1, m.ackEntry.attempt),
                                    m.ackEntry.maxAttempts > 0
                                            ? m.ackEntry.maxAttempts
                                            : ackAttempts,
                                    m.ackEntry.nextAttemptAt, now));
                    break;
            }
            sb.append('\n');
        }
        if (m.status != null && !m.status.isEmpty()) {
            sb.append("Status: ").append(m.status).append('\n');
        }
        if (m.repeatCount > 1) {
            sb.append("Heard ").append(m.repeatCount)
                    .append("x (retransmitted)\n");
        }
        if (m.text != null && !m.text.equals(display.text)) {
            sb.append("\n\nOn air: ").append(m.text);
        }
        TextView body = text(sb.toString().trim(), 15, TEXT);
        body.setPadding(dp(20), dp(16), dp(20), dp(8));
        // Delete lives in the details (long-press a bubble):
        // one message, everywhere it shows, with Undo after.
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(body);
        Button delete = new Button(this);
        delete.setText("\uD83D\uDDD1 Delete message");
        delete.setTextColor(AMBER);
        delete.setAllCaps(false);
        delete.setBackground(rounded(SECONDARY, dp(12),
                SECONDARY_BORDER));
        LinearLayout.LayoutParams deleteLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        deleteLp.setMargins(dp(20), dp(8), dp(20), dp(16));
        details.addView(delete, deleteLp);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(display.text)
                .setView(details)
                .setNegativeButton("Close", null);
        // Reply target: the peer of a directed chat, else the
        // sender of a broadcast (never ourselves).
        String replyTo = null;
        if (m.mine) {
            if (!BROADCAST.equals(m.dst)) replyTo = m.dst;
        } else if (m.chatKey != null && !BROADCAST.equals(m.chatKey)) {
            replyTo = m.chatKey;
        } else if (!ChatRouting.sameStation(m.from,
                effectiveIdentity())) {
            replyTo = m.from;
        }
        if (replyTo != null && !"?".equals(replyTo)) {
            final String target = replyTo;
            builder.setPositiveButton("Reply to " + target,
                    (d, w) -> openStationChat(target));
        } else if (m.chatKey != null
                && !m.chatKey.equals(currentChat)) {
            builder.setPositiveButton("Open chat",
                    (d, w) -> openChat(m.chatKey));
        }
        // Manual retry (v0.2.16): always the operator's call.
        // Audio gave-up/failed and BT pending/failed directed
        // messages can be resent; the app never resends a BT
        // message by itself (the radio owns its retry).
        if (m.mine && m.ackEntry != null
                && m.rawText != null && !m.rawText.isEmpty()
                && m.ackEntry.state != AckTracker.State.ACKED) {
            builder.setNeutralButton("Send again",
                    (d, w) -> resendMessage(m));
        }
        AlertDialog dialog = builder.create();
        delete.setOnClickListener(v -> {
            dialog.dismiss();
            deleteMessage(m);
        });
        dialog.show();
    }

    /** Manual resend of a directed message, same route as now. */
    private void resendMessage(Msg m) {
        if (m == null || m.rawText == null || m.dst == null) return;
        setStatus("Sending again to " + m.dst + "…");
        sendText(m.rawText, m.dst);
    }

    /** Station details (long-press in Stations); tap chats. */
    private void showStationDetails(Station station) {
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        sb.append("Last heard: ")
                .append(fmt.format(new Date(station.lastAt))).append('\n');
        if (!station.grid.isEmpty()) {
            sb.append("Grid: ").append(station.grid).append('\n');
        }
        String distance = distanceLabel(Distance.parseGrid(station.grid));
        if (!distance.isEmpty()) {
            sb.append("Distance: ").append(distance).append('\n');
        }
        if (station.snr != null) {
            sb.append("SNR: ").append(String.format(Locale.US,
                    "%.0f", station.snr)).append(" dB\n");
        }
        TextView body = text(sb.toString().trim(), 15, TEXT);
        body.setPadding(dp(20), dp(16), dp(20), dp(8));
        new AlertDialog.Builder(this)
                .setTitle(station.identity)
                .setView(body)
                .setNegativeButton("Close", null)
                .setPositiveButton("Chat with " + station.identity,
                        (d, w) -> openStationChat(station.identity))
                .show();
    }

    // ------------------------------------------------------------ Stations
    private View buildStationsTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(sectionTitle("Heard stations"));
        page.addView(text("Tap a station to chat with it right "
                + "away; long-press for station details.", 13, MUTED));
        if (stations.isEmpty()) {
            page.addView(text("Nobody heard yet. Stations appear here when a JL1 "
                    + "frame is decoded.", 15, MUTED));
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        for (Station s : stations.values()) {
            LinearLayout row = card();
            TextView name = text(s.identity, 17, TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            String distance = distanceLabel(Distance.parseGrid(s.grid));
            String detail = "Last " + fmt.format(new Date(s.lastAt))
                    + (s.snr != null ? " · SNR " + String.format(Locale.US, "%.0f", s.snr) + " dB" : "")
                    + (s.grid.isEmpty() ? "" : " · " + s.grid)
                    + (distance.isEmpty() ? "" : " · 📍 " + distance);
            row.addView(name);
            row.addView(text(detail, 13, MUTED));
            // Tap goes straight to the directed chat, composer
            // targeted at this station and focused; details
            // stay one long-press away.
            row.setOnClickListener(v -> openStationChat(s.identity));
            row.setOnLongClickListener(v -> {
                showStationDetails(s);
                return true;
            });
            page.addView(row);
        }
        Button hello = actionButton("Send HELLO (broadcast)");
        hello.setOnClickListener(v -> sendHello());
        page.addView(hello);
        Button cq = actionButton("Send CQ");
        cq.setOnClickListener(v -> sendCq());
        page.addView(cq);
        // Periodic HELLO beacon: one now, then every 5 minutes
        // (JungleLink Studio's default), through the same route
        // as the HELLO button. Stops on toggle-off, Bluetooth
        // disconnect and connection-mode switch; a refused or
        // impossible send stops it too. Never double-sends.
        boolean beaconOn = beacon != null && beacon.isOn();
        Button beaconButton = actionButton(beaconOn
                ? "Beacon: ON (HELLO every 5 min) — tap to stop"
                : "Beacon: OFF — tap to send HELLO every 5 min");
        beaconButton.setOnClickListener(v -> {
            if (beacon.isOn()) {
                beacon.stop();
                setStatus("Beacon stopped");
                toast("Beacon stopped");
            } else if (beacon.start()) {
                setStatus("Beacon on — HELLO now, then every 5 min");
                toast("Beacon on — HELLO every 5 min");
            }
            showTab(1);
        });
        page.addView(beaconButton);
        page.addView(text(connectionMode == 1
                ? "HELLO, CQ and the beacon go through the Monkey "
                        + "Talkie over Bluetooth (binary JL1); the "
                        + "header and a toast show queued/refused."
                : "HELLO, CQ and the beacon go out acoustically; "
                        + (voxActive()
                                ? "VOX keys the radio automatically."
                                : "hold the radio PTT for each tone."),
                13, MUTED));
        return scroll;
    }

    // ------------------------------------------------------------ Quick Send
    private View buildQuickTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(sectionTitle("Quick Send"));
        page.addView(text(connectionMode == 1
                ? "Tap sends the template through the Monkey Talkie "
                        + "over Bluetooth; the radio puts its own "
                        + "callsign in front, e.g. \"QRV VOICE\" goes "
                        + "out as the radio's callsign + QRV VOICE. "
                        + "Long-press sets your favourite."
                : "Tap sends to the channel with your callsign in front, "
                        + "e.g. \"" + callsign + " QRV VOICE\". "
                        + "Long-press sets your favourite.",
                14, MUTED));
        Button fav = actionButton("★ Favourite: "
                + (connectionMode == 1 ? "" : callsign + " ")
                + TEMPLATES[favourite]);
        fav.setOnClickListener(v -> sendQuick(favourite));
        page.addView(fav);
        for (int i = 0; i < TEMPLATES.length; i++) {
            final int index = i;
            Button b = actionButton(String.format(Locale.US, "%02d  %s%s",
                    i + 1, TEMPLATES[i], i == favourite ? "  ★" : ""));
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> sendQuick(index));
            b.setOnLongClickListener(v -> {
                favourite = index;
                prefs.edit().putInt("favourite", favourite).apply();
                toast("Favourite: " + TEMPLATES[index]);
                showTab(2);
                return true;
            });
            page.addView(b);
        }
        return scroll;
    }

    // ------------------------------------------------------------ Settings
    private View buildSettingsTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);
        // Identity lives in the radio in Monkey Talkie mode
        // (v0.2.15): no app callsign/grid/send-location fields
        // there — the stored Audio-mode values stay untouched
        // for the way back, and the radio identity shows
        // read-only. SendRouter decides the visibility.
        if (SendRouter.appIdentitySettingsVisible(connectionMode == 1)) {
        page.addView(sectionTitle("Station"));
        page.addView(text("Callsign", 13, MUTED));
        EditText callInput = new EditText(this);
        callInput.setText(callsign);
        callInput.setTextColor(TEXT);
        callInput.setBackground(rounded(TILE, dp(10), LINE));
        callInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        page.addView(callInput);
        Button saveCall = actionButton("Save callsign");
        saveCall.setOnClickListener(v -> {
            String call = callInput.getText().toString().trim().toUpperCase(Locale.US);
            if (call.isEmpty()) return;
            callsign = call;
            prefs.edit().putString("callsign", callsign).apply();
            buildSession();
            configurePsk();
            toast("Callsign " + callsign);
        });
        page.addView(saveCall);
        page.addView(text("Grid (Maidenhead, e.g. JO22NC) — for PSK Reporter", 13, MUTED));
        EditText gridInput = new EditText(this);
        gridInput.setText(grid);
        gridInput.setTextColor(TEXT);
        gridInput.setBackground(rounded(TILE, dp(10), LINE));
        gridInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        page.addView(gridInput);
        Button saveGrid = actionButton("Save grid");
        saveGrid.setOnClickListener(v -> {
            String g = PskReporter.normalizeGrid(gridInput.getText().toString());
            if (g.isEmpty() && !gridInput.getText().toString().trim().isEmpty()) {
                toast("That does not look like a Maidenhead grid");
                return;
            }
            grid = g;
            prefs.edit().putString("grid", grid).apply();
            // Refresh input + status right here so the saved value and
            // its source are visible immediately (no tab rebuild).
            gridInput.setText(grid);
            gridInput.setSelection(grid.length());
            if (locationStatusView != null)
                locationStatusView.setText(locationStatus());
            configurePsk();
            toast(grid.isEmpty()
                    ? "Manual grid cleared — phone grid is used again"
                    : "Grid " + grid + " saved (manual)");
        });
        page.addView(saveGrid);
        page.addView(text("Amateur and CB callsigns both work (PD1XYZ, 19XX01…). "
                + "A fresh install starts as NOCALL until you set your own. "
                + "Your callsign and grid are only sent to PSK Reporter when "
                + "reporting is on, below.", 13, MUTED));
        } else if (SendRouter.radioIdentityVisible(connectionMode == 1)) {
            page.addView(sectionTitle("Station (on the radio)"));
            radioIdentityView = text(radioIdentityText(), 15, TEXT);
            page.addView(radioIdentityView);
            page.addView(text("In Monkey Talkie mode the identity "
                    + "lives in the radio: the app sends plain text "
                    + "and the Monkey Talkie adds its own callsign, "
                    + "grid and location. There is no app callsign "
                    + "or grid to set here. Change them on the "
                    + "radio: callsign MENU 0 8 6 1, send location "
                    + "MENU 0 4 7 7, fixed position MENU 0 6 9. "
                    + "Your Audio-mode callsign, grid and send-"
                    + "location settings are kept for when you "
                    + "switch back.", 14, MUTED));
        }

        page.addView(sectionTitle("Connection"));
        page.addView(text("Audio (default) uses the phone microphone and "
                + "speaker next to a radio, with the app callsign "
                + "and grid above. Monkey Talkie talks to the radio "
                + "over Bluetooth (experimental): its own JL1 "
                + "decoder feeds Chats and sending (chat, CQ, Quick "
                + "Send) goes through the radio — no audio, and "
                + "the radio's own identity is used. Older "
                + "firmware without binary JL1 still receives; "
                + "update it to send.", 14, MUTED));
        page.addView(dropdown(
                new String[]{"Audio (microphone / speaker)",
                        "Monkey Talkie (Bluetooth)"},
                connectionMode,
                index -> {
                    if (index == connectionMode) return;
                    connectionMode = index;
                    prefs.edit().putInt("connectionMode", index).apply();
                    // A beacon never survives a mode switch: it was
                    // started for the old transport. Neither does
                    // queued audio TX (VOX/manual is Audio-only).
                    if (beacon != null) beacon.stop();
                    stopTxQueue();
                    applyScopeVisibility();
                    if (index == 1) {
                        rxIntended = false;
                        audio.stopRx();
                        rxOn = false;
                        // Phone position feeds Audio settings
                        // only; the radio reports its own.
                        stopLocationUpdates();
                        radioStatus = null;
                        btUserDisconnected = false;
                        setStatus("Monkey Talkie mode");
                        autoConnectMonkey();
                    } else {
                        disconnectMonkey();
                        if (sendLocation != SendLocation.Mode.OFF) {
                            startLocationUpdates();
                        }
                        startRx();
                    }
                    configurePsk();
                    showTab(3);
                }));
        if (connectionMode == 1) page.addView(buildMonkeyPanel());

        // ACK attempt budget (v0.2.16): visible in both modes
        // so the behaviour is explainable everywhere; the app
        // only resends in Audio mode (radio owns BT retries).
        page.addView(sectionTitle("ACK retries"));
        page.addView(text("Max attempts for a directed message "
                + "without ACK (first send included, default 3)",
                13, MUTED));
        LinearLayout ackRow = new LinearLayout(this);
        for (int n = AckRetry.MIN_ATTEMPTS;
                n <= AckRetry.MAX_ATTEMPTS; n++) {
            final int attempts = n;
            Button b = chip(String.valueOf(n),
                    n == ackAttempts);
            b.setOnClickListener(v -> {
                ackAttempts = AckRetry.clampAttempts(attempts);
                prefs.edit().putInt("ackAttempts", ackAttempts)
                        .apply();
                synchronized (session) {
                    session.setMaxAttempts(ackAttempts);
                }
                setStatus("ACK attempts: max " + ackAttempts
                        + " (Audio; radio retries over Bluetooth)");
                showTab(3);
            });
            ackRow.addView(b);
        }
        page.addView(ackRow);
        page.addView(text(AckRetry.settingsNote(), 14, MUTED));

        if (SendRouter.appIdentitySettingsVisible(connectionMode == 1)) {
        page.addView(sectionTitle("Send location"));
        page.addView(text("Like the Monkey Talkie (MENU 0 4 7 7): append your "
                + "Maidenhead grid to CQ, Quick Send and messages. "
                + "Grid+GPS adds the phone coordinates after the grid. "
                + "Off is the default; nothing is sent without your "
                + "choice. A saved manual grid always wins; clear it "
                + "(save an empty grid) to use the phone position again. "
                + "The same grid is what PSK Reporter reports and what "
                + "the distance on received messages is measured from.", 14, MUTED));
        LinearLayout locationRow = new LinearLayout(this);
        for (SendLocation.Mode mode : SendLocation.Mode.values()) {
            Button b = chip(mode.label, mode == sendLocation);
            b.setOnClickListener(v -> chooseSendLocation(mode));
            locationRow.addView(b);
        }
        page.addView(locationRow);
        locationStatusView = text(locationStatus(), 13, AMBER);
        locationStatusView.setPadding(0, dp(6), 0, 0);
        page.addView(locationStatusView);
        }

        if (connectionMode == 0) {
        page.addView(sectionTitle("Modem"));
        page.addView(text("Speed (Robust is best for acoustic coupling)", 13, MUTED));
        LinearLayout speedRow = new LinearLayout(this);
        for (int i = 0; i < SPEED_NAMES.length; i++) {
            final int index = i;
            Button b = chip(SPEED_NAMES[i].split(" ")[0], i == speed);
            b.setOnClickListener(v -> {
                speed = index;
                prefs.edit().putInt("speed", speed).apply();
                setStatus("Listening (acoustic) · " + SPEED_NAMES[speed]);
                showTab(3);
            });
            speedRow.addView(b);
        }
        page.addView(speedRow);
        page.addView(text(AudioLevels.levelGuidance(), 13, MUTED));
        page.addView(text("TX audio level: " + txLevel + "%", 13, MUTED));
        SeekBar level = new SeekBar(this);
        level.setMax(100);
        level.setProgress(txLevel);
        level.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                txLevel = p;
                prefs.edit().putInt("txLevel", txLevel).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { showTab(3); }
        });
        page.addView(level);

        page.addView(text("PTT mode (Audio mode only)", 13, MUTED));
        LinearLayout pttRow = new LinearLayout(this);
        for (PttSettings.Mode mode : PttSettings.Mode.values()) {
            Button b = chip(mode.label, mode == pttMode);
            b.setOnClickListener(v -> {
                pttMode = mode;
                prefs.edit().putInt("pttMode", mode.ordinal()).apply();
                setStatus(mode == PttSettings.Mode.VOX
                        ? "VOX on — the radio will transmit automatically"
                        : "Manual PTT — hold PTT and tap Transmit");
                showTab(3);
            });
            pttRow.addView(b);
        }
        page.addView(pttRow);
        page.addView(text("Manual PTT (default): the app prompts, you "
                + "hold the radio PTT and tap Transmit. VOX: the app "
                + "plays the TX audio immediately and the radio's VOX "
                + "keys the transmitter — ⚠ the radio will transmit "
                + "automatically for every message, ACK reply, CQ, "
                + "HELLO/beacon and Quick Send. Only use VOX with VOX "
                + "switched on at the radio, and mind where the phone "
                + "speaker points. Stop on the transmit dialog halts "
                + "playback and drops the queue. VOX does not apply "
                + "in Monkey Talkie (Bluetooth) mode.",
                14, pttMode == PttSettings.Mode.VOX ? AMBER : MUTED));
        final TextView voxLabel = text(voxDelayLabel(), 13, MUTED);
        voxLabel.setPadding(0, dp(8), 0, 0);
        page.addView(voxLabel);
        SeekBar voxDelay = new SeekBar(this);
        voxDelay.setMax(PttSettings.MAX_DELAY_MS
                / PttSettings.DELAY_STEP_MS); // 0..1000 ms, 50 ms steps
        voxDelay.setProgress(voxDelayMs / PttSettings.DELAY_STEP_MS);
        voxDelay.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p,
                    boolean user) {
                voxDelayMs = PttSettings.clampDelayMs(
                        p * PttSettings.DELAY_STEP_MS);
                prefs.edit().putInt("voxDelayMs", voxDelayMs).apply();
                voxLabel.setText(voxDelayLabel());
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        page.addView(voxDelay);
        page.addView(text("VOX delay is a lead-in tone before the data "
                + "so VOX keys the radio before the JL1 preamble "
                + "arrives. 300 ms suits most radios; raise it if the "
                + "start gets clipped, lower it for a faster turnaround.",
                13, MUTED));

        page.addView(text("This app is a pure audio tool: it does not set any "
                + "frequency. Tune the radio yourself — 434.750 FM is the "
                + "frequency most JL1 stations use. Keep levels low: FM limiters "
                + "distort loud data audio.", 14, MUTED));
        Button rxToggle = actionButton(rxOn || rxIntended ? "Stop acoustic RX" : "Start acoustic RX");
        rxToggle.setOnClickListener(v -> {
            if (rxOn || rxIntended) stopRxByUser();
            else startRx();
            showTab(3);
        });
        page.addView(rxToggle);

        page.addView(sectionTitle("Audio debug"));
        page.addView(buildAudioDebugPanel());
        }

        page.addView(sectionTitle("Received messages"));
        page.addView(text("A short notification sound when a JL1 "
                + "message comes in (audio or Monkey Talkie), also "
                + "with the screen off. Silent mode and Do Not "
                + "Disturb are respected; your own messages and ACKs "
                + "stay quiet.", 14, MUTED));
        Button soundToggle = actionButton(rxSound
                ? "Sound on received message: ON — tap to turn off"
                : "Sound on received message: OFF — tap to turn on");
        soundToggle.setOnClickListener(v -> {
            rxSound = !rxSound;
            prefs.edit().putBoolean("rxSound", rxSound).apply();
            if (rxSound) { lastRxSoundAt = 0; playRxSound(); }
            showTab(3);
        });
        page.addView(soundToggle);

        page.addView(sectionTitle("PSK Reporter"));
        page.addView(text(connectionMode == 1
                ? "Report heard JL1 stations to pskreporter.info "
                        + "(mode JL1), like JungleLink Studio does, "
                        + "as the radio identity above. Pick the "
                        + "band the Monkey Talkie is on: that "
                        + "band's JL1 frequency is what gets "
                        + "reported."
                : "Report heard JL1 stations to pskreporter.info "
                        + "(mode JL1), like JungleLink Studio does. "
                        + "The app only hears audio, so pick the "
                        + "band your radio is on: that band's JL1 "
                        + "frequency is what gets reported.",
                14, MUTED));
        Button pskToggle = actionButton(pskEnabled
                ? "PSK Reporter: ON — tap to turn off"
                : "PSK Reporter: OFF — tap to turn on");
        pskToggle.setOnClickListener(v -> {
            pskEnabled = !pskEnabled;
            prefs.edit().putBoolean("pskEnabled", pskEnabled).apply();
            configurePsk();
            showTab(3);
        });
        page.addView(pskToggle);
        page.addView(text("Preferred band", 13, MUTED));
        PskReporter.Band[] bands = PskReporter.Band.values();
        String[] bandLabels = new String[bands.length];
        int bandIndex = 0;
        for (int i = 0; i < bands.length; i++) {
            bandLabels[i] = bands[i].label + " · " + bands[i].frequencyLabel;
            if (bands[i] == pskBand) bandIndex = i;
        }
        page.addView(dropdown(bandLabels, bandIndex, index -> {
            pskBand = bands[index];
            prefs.edit().putString("pskBand", pskBand.name()).apply();
            configurePsk();
            if (pskStatusView != null) {
                pskStatusView.setText("Status: " + psk.lastStatus());
            }
        }));
        pskStatusView = text("Status: " + psk.lastStatus(), 13, AMBER);
        pskStatusView.setPadding(0, dp(6), 0, 0);
        page.addView(pskStatusView);
        page.addView(text("Reports are batched and sent at most once every five "
                + "minutes, as PSK Reporter asks. Nothing is reported while "
                + "this is off.", 13, MUTED));

        page.addView(sectionTitle("Message history"));
        page.addView(text("Sent and received messages are stored "
                + "on this phone and come back after a restart — "
                + "per chat and in All messages, with unread "
                + "badges and ACK checks. At most "
                + MessageHistory.MAX_TOTAL + " messages are kept ("
                + MessageHistory.MAX_PER_CHAT + " per chat); the "
                + "oldest are removed first. Long-press a message "
                + "to delete it (with Undo); long-press a chat "
                + "chip or use Clear chat in Chats to clear a "
                + "whole chat."
                + (historyNote.isEmpty() ? "" : "\n" + historyNote),
                14, MUTED));
        Button clearHistory = actionButton(
                "Clear all message history (" + history.size()
                        + " stored)");
        clearHistory.setOnClickListener(v ->
                confirmClearAllHistory());
        page.addView(clearHistory);

        page.addView(sectionTitle("Credits"));
        TextView creditsMark = new TextView(this);
        creditsMark.setText(wordmark(""));
        creditsMark.setTextSize(26);
        creditsMark.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(creditsMark);
        page.addView(text("JL1 Chat is made by DX Jungle — DXJungle.nl 🦍🍌\n\n"
                + "JungleLink JL1 protocol and modem by DXJungle.nl: the same "
                + "JL1 as JungleLink Studio on dxjungle.nl and the Monkey "
                + "Talkie 950 Pro JL1 decoder. Keep Things Monkey Proof!", 15, TEXT));
        page.addView(sectionTitle("About"));
        page.addView(text("DX Jungle JL1 Chat v0.2.17 — audio tool or Monkey Talkie "
                + "Bluetooth companion (experimental). In Monkey "
                + "Talkie mode the identity lives in the radio and "
                + "an ACK shows as a green check on your sent "
                + "message. Audio scope + waterfall, PSK Reporter "
                + "reporting, Quick Send templates and directed "
                + "chats, raw-audio capture and an audio debug "
                + "panel with clipping alert. Message history "
                + "survives a restart; long-press a message to "
                + "delete it.", 14, MUTED));
        return scroll;
    }

    // ------------------------------------------------- Monkey Talkie panel
    private View buildMonkeyPanel() {
        LinearLayout panel = card();
        panel.addView(text("Monkey Talkie Bluetooth (experimental) — "
                + "no audio. JL1 from the radio "
                + "decoder lands in Chats and All messages, and sending "
                + "(chat, CQ, Quick Send) goes through the radio "
                + "with its own identity. "
                + "Firmware without binary JL1 support still receives; "
                + "update the Monkey Talkie firmware to send via "
                + "Bluetooth. The terminal below only works on bench "
                + "firmware builds.",
                14, MUTED));
        btStatusView = text(btStatusText, 13, AMBER);
        btStatusView.setPadding(0, dp(6), 0, 0);
        panel.addView(btStatusView);
        if (!btAddress.isEmpty()) {
            panel.addView(text("Remembered Monkey Talkie: "
                    + (btName.isEmpty() ? btAddress : btName)
                    + " — JL1 Chat reconnects it automatically when "
                    + "the app starts in this mode. Disconnect stops "
                    + "it for this session; the next app start "
                    + "connects again.", 13, MUTED));
            Button forget = chip("Forget this Monkey Talkie", false);
            forget.setOnClickListener(v -> {
                disconnectMonkey();
                btName = "";
                btAddress = "";
                prefs.edit().remove("btName").remove("btAddress")
                        .remove("btLastLogSeq").apply();
                ferrite.setResumeLogSeq(-1);
                btStatusText = "Not connected — scan below and tap "
                        + "your Monkey Talkie";
                showTab(3);
            });
            panel.addView(forget);
        }
        LinearLayout btRow = new LinearLayout(this);
        Button scan = chip(bt.isScanning() ? "Stop scan" : "Scan BLE", false);
        scan.setOnClickListener(v -> {
            if (bt.isScanning()) bt.stopScan();
            else { btDevices.clear(); refreshBtDevices(); bt.startScan(); }
            showTab(3);
        });
        btRow.addView(scan);
        if (bt.isConnected()) {
            Button disc = chip("Disconnect", false);
            disc.setOnClickListener(v -> {
                disconnectMonkey();
                showTab(3);
            });
            btRow.addView(disc);
        }
        panel.addView(btRow);
        btDeviceList = new LinearLayout(this);
        btDeviceList.setOrientation(LinearLayout.VERTICAL);
        panel.addView(btDeviceList);
        refreshBtDevices();

        panel.addView(text("Screen off: while connected, a foreground "
                + "service with a quiet notification keeps the Bluetooth "
                + "link open when the phone screen goes to sleep, and the "
                + "app reconnects by itself (with growing pauses) if the "
                + "radio goes out of range or is switched off. New "
                + "messages show as an unread count on that notification "
                + "and the red badge — no sound. Disconnect here or from "
                + "the notification stops all of it.", 14, MUTED));
        boolean batteryExempt = isBatteryExempt();
        panel.addView(text(batteryExempt
                ? "Battery optimisation: JL1 Chat is exempt — good, "
                        + "Android will not put the link to sleep."
                : "Battery optimisation: JL1 Chat is NOT exempt yet. "
                        + "Some phones (and Doze) can still kill the "
                        + "background link; exempt JL1 Chat in the "
                        + "system battery settings for the most reliable "
                        + "screen-off connection.", 13, AMBER));
        Button batteryButton = actionButton("Open battery settings");
        batteryButton.setOnClickListener(v -> openBatterySettings());
        panel.addView(batteryButton);

        panel.addView(text("Radio PIN (only if a PIN lock is set on the "
                + "radio; 4-6 digits)", 13, MUTED));
        EditText pinInput = new EditText(this);
        pinInput.setText(btPin);
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinInput.setTextColor(TEXT);
        pinInput.setBackground(rounded(TILE, dp(10), LINE));
        pinInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.addView(pinInput);
        Button savePin = actionButton("Save PIN");
        savePin.setOnClickListener(v -> {
            btPin = pinInput.getText().toString().trim();
            prefs.edit().putString("btPin", btPin).apply();
            ferrite.setPin(btPin);
            ferrite.retryAuth();
            toast(btPin.isEmpty() ? "PIN cleared" : "PIN saved");
        });
        panel.addView(savePin);

        Button jl1Status = actionButton("JL1 status (binary)");
        jl1Status.setOnClickListener(v -> {
            if (!bt.isReady()) {
                btConsole("Not connected.");
                return;
            }
            ferrite.jl1Status((status, output) -> ui.post(() ->
                    btConsole(output.trim())));
        });
        panel.addView(jl1Status);
        panel.addView(text("Terminal (bench builds only) — "
                + "try: help, slot, ui · jl1 status shows the binary "
                + "JL1 decoder status",
                13, MUTED));
        EditText cmdInput = new EditText(this);
        cmdInput.setHint("terminal command…");
        cmdInput.setTextColor(TEXT);
        cmdInput.setHintTextColor(MUTED);
        cmdInput.setTypeface(Typeface.MONOSPACE);
        cmdInput.setBackground(rounded(TILE, dp(10), LINE));
        cmdInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.addView(cmdInput);
        Button runCmd = actionButton("Run command");
        runCmd.setOnClickListener(v -> {
            String line = cmdInput.getText().toString().trim();
            if (line.isEmpty()) return;
            cmdInput.setText("");
            btConsole("> " + line);
            if (!bt.isReady()) {
                btConsole("Not connected.");
                return;
            }
            ferrite.command(line, (status, output) -> ui.post(() -> {
                if (!output.trim().isEmpty()) btConsole(output.trim());
                btConsole("[" + FerriteLink.statusName(status) + "]");
            }));
        });
        panel.addView(runCmd);
        btLogView = text(joinLog(), 12, MUTED);
        btLogView.setTypeface(Typeface.MONOSPACE);
        btLogView.setBackground(rounded(TILE, dp(10), LINE));
        btLogView.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams logLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        logLp.topMargin = dp(8);
        btLogView.setLayoutParams(logLp);
        panel.addView(btLogView);
        Button copyConsole = actionButton("Copy console");
        copyConsole.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "JL1 Chat Monkey Talkie console", joinLog()));
                toast("Console copied");
            }
        });
        panel.addView(copyConsole);
        return panel;
    }

    /** Monkey Talkie-styled dropdown (Spinner). */
    private Spinner dropdown(String[] labels, int selected,
                             java.util.function.IntConsumer onPick) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_item, labels) {
            @Override public View getView(int pos, View convert,
                                          ViewGroup parent) {
                TextView v = (TextView) super.getView(pos, convert, parent);
                v.setTextColor(TEXT);
                v.setTextSize(15);
                v.setPadding(dp(12), dp(10), dp(12), dp(10));
                return v;
            }
            @Override public View getDropDownView(int pos, View convert,
                                                  ViewGroup parent) {
                TextView v = (TextView) super.getDropDownView(
                        pos, convert, parent);
                v.setTextColor(TEXT);
                v.setBackgroundColor(PANEL);
                v.setTextSize(15);
                v.setPadding(dp(12), dp(12), dp(12), dp(12));
                return v;
            }
        };
        adapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setBackground(rounded(TILE, dp(10), LINE));
        spinner.setPopupBackgroundDrawable(rounded(PANEL, dp(10), LINE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        spinner.setLayoutParams(lp);
        final boolean[] first = {true};
        spinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent,
                    View view, int pos, long id) {
                if (first[0]) { first[0] = false; return; }
                onPick.accept(pos);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        return spinner;
    }

    // -------------------------------------------------------- audio debug
    /**
     * Raw-audio settings + live debug panel (v0.2.4). Field test: a
     * tablet heard us fine (PSK Reporter) but could not decode our
     * audio back — suspects are Android AGC / noise suppression / echo
     * cancellation and a clipped tablet microphone. This panel makes
     * all of that visible and copyable for test friends.
     */
    private View buildAudioDebugPanel() {
        LinearLayout panel = card();
        panel.addView(text("Capture source — Auto uses raw UNPROCESSED audio "
                + "when this device supports it (no AGC, noise suppression "
                + "or echo cancellation in the way). Changing it restarts RX.",
                14, MUTED));
        LinearLayout sourceRow1 = new LinearLayout(this);
        LinearLayout sourceRow2 = new LinearLayout(this);
        AudioEngine.SourceChoice[] choices = AudioEngine.SourceChoice.values();
        for (int i = 0; i < choices.length; i++) {
            final AudioEngine.SourceChoice choice = choices[i];
            Button b = chip(choice.label, choice == audioSource);
            b.setOnClickListener(v -> {
                audioSource = choice;
                prefs.edit().putInt("audioSource", choice.ordinal()).apply();
                audio.setSourceChoice(choice);
                if (rxOn || rxIntended) {
                    audio.stopRx();
                    rxOn = false;
                    startRx();
                }
                showTab(3);
            });
            (i < 2 ? sourceRow1 : sourceRow2).addView(b);
        }
        panel.addView(sourceRow1);
        panel.addView(sourceRow2);

        final TextView trimLabel = text(rxTrimLabel(), 13, MUTED);
        trimLabel.setPadding(0, dp(8), 0, 0);
        panel.addView(trimLabel);
        SeekBar trim = new SeekBar(this);
        trim.setMax(36); // -24..+12 dB
        trim.setProgress(rxTrimDb + 24);
        trim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                rxTrimDb = p - 24;
                prefs.edit().putInt("rxTrimDb", rxTrimDb).apply();
                audio.setTrimDb(rxTrimDb);
                trimLabel.setText(rxTrimLabel());
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        panel.addView(trim);
        panel.addView(text("Trim is digital, applied before the decoder; the "
                + "scope shows the trimmed signal. Clipping detection stays "
                + "on the raw microphone audio: if the scope says CLIPPING, "
                + "turn the radio volume down or move the phone further "
                + "away — digital trim cannot undo an overloaded microphone.",
                13, MUTED));

        lastRxView = text("Last decoded: " + lastRxNote, 13, AMBER);
        lastRxView.setPadding(0, dp(8), 0, 0);
        panel.addView(lastRxView);

        audioDebugView = text(audioDebugText(), 13, TEXT);
        audioDebugView.setTypeface(Typeface.MONOSPACE);
        audioDebugView.setBackground(rounded(TILE, dp(10), LINE));
        audioDebugView.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams debugLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        debugLp.topMargin = dp(8);
        audioDebugView.setLayoutParams(debugLp);
        panel.addView(audioDebugView);

        Button resetClips = actionButton("Reset clipping counter");
        resetClips.setOnClickListener(v -> {
            audio.resetClipCounter();
            refreshAudioDebug();
        });
        panel.addView(resetClips);
        Button copyReport = actionButton("Copy debug report");
        copyReport.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "JL1 Chat audio debug", audioDebugReport()));
                toast("Debug report copied — paste it to DX Jungle");
            }
        });
        panel.addView(copyReport);
        startAudioDebugLoop();
        return panel;
    }

    private String voxDelayLabel() {
        return "VOX delay (lead-in tone): " + voxDelayMs + " ms"
                + (pttMode == PttSettings.Mode.VOX
                        ? "" : " — only used in VOX mode");
    }

    private String rxTrimLabel() {
        return "RX input trim: " + (rxTrimDb > 0 ? "+" : "") + rxTrimDb
                + " dB (0 = untouched)";
    }

    /** Live debug text, refreshed ~4x/s while Settings is open. */
    private String audioDebugText() {
        AudioLevels.Stats st = audio.getLatestStats();
        StringBuilder sb = new StringBuilder();
        sb.append("RX: ").append(rxOn ? "on" : "off")
          .append(" · ").append(AudioEngine.RECORD_RATE).append(" Hz\n");
        sb.append("Source setting: ").append(audioSource.label).append("\n");
        sb.append("Source in use: ").append(audio.getActualSourceLabel())
          .append("\n");
        sb.append("UNPROCESSED supported: ")
          .append(audio.isUnprocessedSupported() ? "yes" : "no").append("\n");
        if (!audio.getFallbackNote().isEmpty()) {
            sb.append("Fallback: ").append(audio.getFallbackNote()).append("\n");
        }
        sb.append("Echo canceller (AEC): ").append(audio.getAecStatus()).append("\n");
        sb.append("Noise suppressor: ").append(audio.getNsStatus()).append("\n");
        sb.append("Auto gain (AGC): ").append(audio.getAgcStatus()).append("\n");
        sb.append("RX trim: ").append(rxTrimDb).append(" dB\n");
        // Capture health / watchdog (v0.2.16): death is never
        // silent anymore — heartbeat age, restarts, errors.
        long nowMs = System.currentTimeMillis();
        long captureAge = audio.getLastCaptureAtMs() > 0
                ? nowMs - audio.getLastCaptureAtMs() : -1;
        sb.append("Capture: ").append(audio.isRunning()
                        ? "running" : audio.isCaptureDead()
                                ? "DEAD — watchdog restarting"
                                : "stopped")
          .append(captureAge >= 0
                        ? " · last audio " + captureAge + " ms ago"
                        : " · no audio yet")
          .append(" · watchdog restarts ").append(rxRestarts)
          .append("\n");
        sb.append("Errors: capture ").append(audio.getCaptureErrors())
          .append(" · scope ").append(audio.getScopeErrors())
          .append(" · decoder ").append(audio.getDecoderErrors());
        if (audio.isScopeDegraded()) {
            sb.append(" · SCOPE DISABLED (decoder continues)");
        }
        sb.append("\n");
        if (!audio.getLastError().isEmpty()) {
            sb.append("Last error: ").append(audio.getLastError())
              .append("\n");
        }
        if (scope != null) {
            sb.append("Scope: ").append(scope.paceLabel())
              .append(" · frames ").append(scope.getFrames())
              .append(" · paced ").append(scope.getPacedFrames())
              .append(lowEndDevice ? " · low-end profile" : "")
              .append("\n");
        }
        if (!sanityNote.isEmpty()) {
            sb.append("Settings repaired at startup: ")
              .append(sanityNote).append("\n");
        }
        sb.append("ACK attempts: max ").append(ackAttempts)
          .append(" (Audio; radio retries over Bluetooth)\n");
        if (st == null) {
            sb.append("Peak/RMS: no audio yet");
        } else {
            sb.append(String.format(Locale.US,
                    "Peak %.1f dBFS · RMS %.1f dBFS · headroom %.1f dB\n",
                    st.peakDbfs, st.rmsDbfs, st.headroomDb));
            sb.append(String.format(Locale.US,
                    "Clipping last 10 s: %d samples (%.2f%%)\n",
                    audio.getClipCountLast10s(),
                    audio.getClipPercentLast10s()));
            // Signal quality readout (v0.2.16, EN+NL): judge
            // while a signal is audible; target peaks
            // -24..-6 dBFS for every speed, Robust needs the
            // least SNR (~2 dB vs ~7 Normal, ~12 Fast).
            sb.append("Signal: ").append(st.quality().label())
              .append(" · target peak -24..-6 dBFS · ")
              .append(SPEED_NAMES[speed]).append(" needs ~")
              .append(AudioLevels.snrNeededDb(speed))
              .append(" dB SNR");
            if (st.alert() == AudioLevels.Alert.CLIPPING) {
                sb.append("\n\u26a0 CLIPPING — TOO LOUD / TE HARD");
            } else if (st.alert() == AudioLevels.Alert.HOT) {
                sb.append("\n\u26a0 HOT — near clipping");
            }
        }
        return sb.toString();
    }

    private String audioDebugReport() {
        return "JL1 Chat audio debug report\n"
                + "App: v0.2.17\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Callsign: " + callsign + "\n"
                + "Modem speed: " + SPEED_NAMES[speed]
                + " · TX level: " + txLevel + "%\n"
                + "PTT mode: " + pttMode.label
                + " · VOX delay: " + voxDelayMs + " ms\n"
                + "Last decoded: " + lastRxNote + "\n"
                + audioDebugText() + "\n"
                + "DX Jungle — dxjungle.nl";
    }

    private void refreshAudioDebug() {
        if (audioDebugView != null) audioDebugView.setText(audioDebugText());
    }

    private void startAudioDebugLoop() {
        if (audioDebugLoopRunning) return;
        audioDebugLoopRunning = true;
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (currentTab != 3 || audioDebugView == null
                        || !audioDebugView.isAttachedToWindow()) {
                    audioDebugLoopRunning = false;
                    return;
                }
                refreshAudioDebug();
                ui.postDelayed(this, 250);
            }
        }, 250);
    }

    private String joinLog() {
        if (btLog.isEmpty()) return "Terminal console is empty.";
        StringBuilder sb = new StringBuilder();
        for (String line : btLog) sb.append(line).append('\n');
        return sb.toString();
    }

    private void refreshBtDevices() {
        if (btDeviceList == null) return;
        btDeviceList.removeAllViews();
        for (String[] d : btDevices) {
            Button b = actionButton(d[0] + "  ·  " + d[1] + "  ·  " + d[2] + " dBm");
            b.setOnClickListener(v -> connectMonkey(d[0], d[1]));
            btDeviceList.addView(b);
        }
    }

    // ------------------------------------- Monkey Talkie link control
    /** User tapped a device: connect + start the screen-off service. */
    private void connectMonkey(String name, String address) {
        radioStatus = null;
        btManualDisconnect = false;
        btUserDisconnected = false;
        btEverReady = false;
        reconnectBackoff.reset();
        cancelReconnect();
        if (!address.equals(btAddress)) {
            // Another radio: its log seq means nothing for catch-up.
            prefs.edit().remove("btLastLogSeq").apply();
            ferrite.setResumeLogSeq(-1);
        }
        btName = name;
        btAddress = address;
        prefs.edit().putString("btName", name)
                .putString("btAddress", address).apply();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
        btStatusText = "Connecting to " + name + "…";
        if (btStatusView != null) btStatusView.setText(btStatusText);
        // Foreground start, from the user's tap (Android 14 rules):
        // the quiet notification is how the user sees/stops the link
        // while the screen is off.
        BtForegroundService.start(this, btStatusText);
        BtForegroundService.updateUnread(this, unread.total());
        bt.connect(address);
    }

    /** Manual disconnect: no auto-reconnect, service stops. */
    private void disconnectMonkey() {
        if (beacon != null) beacon.stop();
        radioStatus = null;
        btManualDisconnect = true;
        btUserDisconnected = true;
        btEverReady = false;
        cancelReconnect();
        ferrite.onTransportDown();
        bt.disconnect();
        BtForegroundService.stop(this);
        btStatusText = "Not connected";
        if (btStatusView != null) btStatusView.setText(btStatusText);
    }

    private void scheduleReconnect() {
        long delay = reconnectBackoff.nextDelayMs();
        btStatusText = "Connection lost — reconnecting to "
                + (btName.isEmpty() ? "Monkey Talkie" : btName)
                + " in " + ReconnectBackoff.label(delay)
                + " (attempt " + reconnectBackoff.attempt() + ")…";
        setStatus(btStatusText);
        btConsole(btStatusText);
        BtForegroundService.updateStatus(this, btStatusText);
        cancelReconnect();
        reconnectRunnable = () -> {
            if (btManualDisconnect || connectionMode != 1) return;
            btStatusText = "Reconnecting to "
                    + (btName.isEmpty() ? "Monkey Talkie" : btName) + "…";
            if (btStatusView != null) btStatusView.setText(btStatusText);
            BtForegroundService.updateStatus(this, btStatusText);
            bt.connect(btAddress);
        };
        ui.postDelayed(reconnectRunnable, delay);
    }

    private void cancelReconnect() {
        if (reconnectRunnable != null) {
            ui.removeCallbacks(reconnectRunnable);
            reconnectRunnable = null;
        }
    }

    private boolean isBatteryExempt() {
        if (Build.VERSION.SDK_INT < 23) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null
                && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void openBatterySettings() {
        // The system list needs no special permission (unlike the
        // direct exemption request): the user picks JL1 Chat there.
        try {
            startActivity(new Intent(
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) { }
        }
    }

    private final BtManager.Listener btListener = new BtManager.Listener() {
        @Override public void onDeviceFound(String name, String address, int rssi) {
            ui.post(() -> {
                btDevices.add(new String[]{name, address, String.valueOf(rssi)});
                refreshBtDevices();
            });
        }
        @Override public void onLog(String line) {
            ui.post(() -> btConsole(line));
        }
        @Override public void onConnected(String name) {
            ui.post(() -> {
                setStatus("BLE connected: " + name);
                btStatusText = "BLE connected: " + name
                        + " — starting Monkey Talkie session…";
                if (btStatusView != null) btStatusView.setText(btStatusText);
                BtForegroundService.updateStatus(
                        MainActivity.this, btStatusText);
            });
        }
        @Override public void onReady(String writeCharacteristic) {
            ui.post(() -> {
                // No setPin here: that would re-arm a refused PIN on
                // every reconnect (lockout). The PIN is set at start
                // and when the user saves it in Settings.
                ferrite.onTransportReady();
                if (currentTab == 3) showTab(3);
            });
        }
        @Override public void onBytes(byte[] data) {
            ferrite.feed(data);
        }
        @Override public void onDisconnected() {
            ui.post(() -> {
                ferrite.onTransportDown();
                // Link down: the beacon stops, it does not queue
                // sends for a radio that is not there.
                if (beacon != null && beacon.isOn()) {
                    beacon.stop();
                    btConsole("Beacon stopped (Bluetooth disconnected)");
                }
                if (ReconnectBackoff.shouldAutoReconnect(
                        btManualDisconnect, btEverReady,
                        connectionMode == 1, btAddress)) {
                    scheduleReconnect();
                } else if (!btManualDisconnect) {
                    // Never became ready (wrong device / radio off):
                    // do not retry forever, stop the service too.
                    btStatusText = "Not connected";
                    setStatus("Monkey Talkie disconnected");
                    BtForegroundService.stop(MainActivity.this);
                }
                if (btStatusView != null) btStatusView.setText(btStatusText);
                if (currentTab == 3 && connectionMode == 1) showTab(3);
            });
        }
    };

    /** DX Jungle wordmark: "DX" Monkey Talkie green, "JUNGLE" white, suffix bright green. */
    static CharSequence wordmark(String suffix) {
        String text = "DX JUNGLE" + suffix;
        SpannableString span = new SpannableString(text);
        span.setSpan(new ForegroundColorSpan(DX_GREEN), 0, 2,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new ForegroundColorSpan(WHITE), 3, 9,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!suffix.isEmpty()) {
            span.setSpan(new ForegroundColorSpan(GREEN2), 9, text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }

    /**
     * Startup screen: the whole screen is a blurred, darkened jungle
     * version of the ape picture (pre-rendered asset, no runtime blur),
     * with the square ape picture, the wordmark and DXJungle.nl credits
     * on top.
     */
    private View buildSplash(FrameLayout parent) {
        FrameLayout splash = new FrameLayout(this);
        splash.setBackgroundColor(BG);
        ImageView backdrop = new ImageView(this);
        backdrop.setImageResource(R.drawable.aap_splash_bg);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        splash.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(24), dp(24), dp(24), dp(24));
        splash.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        ImageView ape = new ImageView(this);
        ape.setImageResource(R.drawable.aap_splash);
        ape.setAdjustViewBounds(true);
        column.addView(ape, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView mark = new TextView(this);
        mark.setText(wordmark(""));
        mark.setTextSize(40);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        mark.setGravity(Gravity.CENTER);
        column.addView(mark);
        TextView jl1 = text("JL1 Chat", 22, GREEN2);
        jl1.setTypeface(Typeface.DEFAULT_BOLD);
        jl1.setGravity(Gravity.CENTER);
        column.addView(jl1);
        TextView credits = text("JungleLink radio chat · by DXJungle.nl 🍌📻", 15, MUTED);
        credits.setGravity(Gravity.CENTER);
        credits.setPadding(0, dp(6), 0, dp(10));
        column.addView(credits);
        Runnable dismiss = () -> splash.animate().alpha(0f).setDuration(350)
                .withEndAction(() -> parent.removeView(splash)).start();
        splash.setOnClickListener(v -> dismiss.run());
        ui.postDelayed(dismiss, 2200);
        return splash;
    }

    // ------------------------------------------------------------ helpers
    private LinearLayout page() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(10), dp(14), dp(14));
        return page;
    }

    private LinearLayout card() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(rounded(PANEL, dp(12), LINE));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 18, GREEN);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(14), 0, dp(6));
        return t;
    }

    private Button actionButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(TEXT);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setBackground(rounded(SECONDARY, dp(12), SECONDARY_BORDER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private Button chip(String label, boolean selected) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(selected ? PRIMARY_TEXT : TEXT);
        b.setBackground(selected ? rounded(GREEN, dp(18))
                : rounded(SECONDARY, dp(18), SECONDARY_BORDER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private GradientDrawable rounded(int color, int radius, int strokeColor) {
        GradientDrawable d = rounded(color, radius);
        d.setStroke(Math.max(1, dp(1)), strokeColor);
        return d;
    }

    /** Vertical wash like the flasher page: lighter jungle green on top. */
    private GradientDrawable gradient(int top, int bottom) {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, bottom});
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
