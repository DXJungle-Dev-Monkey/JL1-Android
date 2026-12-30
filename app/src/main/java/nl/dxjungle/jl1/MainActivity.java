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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
    // v0.2.36 look (operator mockup 2026-12-28): jungle banner
    // header, dark status strip, light cream chat surface with
    // group-chat rows (monkey avatar + coloured identity +
    // time), yellow accents, dark bottom bar. The other tabs
    // keep the dark jungle panels above.
    static final int CREAM = Color.parseColor("#FAF3E1");
    static final int CREAM_PANEL = Color.parseColor("#FFFDF6");
    static final int CREAM_LINE = Color.parseColor("#E3D9BE");
    static final int INK = Color.parseColor("#20301F");
    static final int INK_MUTED = Color.parseColor("#77806C");
    static final int YELLOW = Color.parseColor("#FFC91F");
    static final int YELLOW_TEXT = Color.parseColor("#241C00");
    static final int RED = Color.parseColor("#D93A2B");
    static final int RED_BG = Color.parseColor("#FDE9E6");
    static final int HEADER_BG = Color.parseColor("#0B120C");
    /** Sender-name colours on cream, picked per identity. */
    static final int[] NAME_COLORS = {
            Color.parseColor("#14532D"), Color.parseColor("#B91C1C"),
            Color.parseColor("#1D4ED8"), Color.parseColor("#7C2D12"),
            Color.parseColor("#6D28D9"), Color.parseColor("#0F766E"),
            Color.parseColor("#A16207"), Color.parseColor("#BE185D"),
    };

    /**
     * The operator's Quick Send templates (editable in the
     * Quick Send tab, persisted in prefs); stock defaults and
     * validation live in QuickTemplates. A slot still equal to
     * its stock default sends as a template index, an edited
     * slot as plain text — see sendQuick.
     */
    private String[] quickTemplates = QuickTemplates.defaults();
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
        /** Not-sent/resend state (v0.2.37): Resend on the row. */
        final ResendState resend = new ResendState();
        /** Quick Send template index via BT, -1 = plain text. */
        int quickIndex = -1;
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
        /** Payload-encrypted (v0.2.21); 🔒 line on the bubble.
         *  History keeps the decrypted text / placeholder plus
         *  the 🔒 status, never the key. */
        boolean encrypted;
        /** Relay/RP repeats heard for this bubble (v0.2.25):
         *  ↻ count, who repeated it, hop/path detail. The
         *  repeat itself never becomes a second bubble. */
        int relayCount;
        /** Last repeat signature counted (↻ inflation guard). */
        String lastRelaySig = "";
        String relayVia = "";
        String relayDetail = "";
        /** Radio event-log seqs of this message (head +
         *  continuation parts, v0.2.40 read-sync);
         *  empty for audio mode / pre-sync history. */
        final java.util.List<Long> logSeqs = new ArrayList<>();
        /** Operator really saw this in the app (or read it
         *  on the radio): never resurrect to unread. */
        boolean locallySeen;
        /** Split-message chain this part belongs to
         *  (v0.2.38, BT only); null for a single message. */
        SplitChain splitChain;
        int splitIndex = -1;
        int splitCount;
    }

    /**
     * One split composer message in Monkey Talkie mode
     * (v0.2.38): parts are offered strictly one at a time
     * through SplitSendSequencer — part N+1 only after the
     * radio accepted part N — so a part can never run into
     * the radio still transmitting the previous one and
     * land on a manual Resend. Transient BUSY answers are
     * retried automatically inside FerriteClient (busy
     * parking); only a definitive failure stops the chain,
     * with Resend on that part alone and the parts behind
     * it waiting to continue automatically after it.
     */
    static final class SplitChain {
        final java.util.List<Msg> msgs = new ArrayList<>();
        final java.util.List<String> parts;
        final String dst;
        final SendRouter.Route route;
        final SplitSendSequencer sequencer;

        SplitChain(java.util.List<String> parts, String dst,
                   SendRouter.Route route) {
            this.parts = parts;
            this.dst = dst;
            this.route = route;
            this.sequencer = new SplitSendSequencer(parts.size());
        }
    }

    /** Bluetooth send completion: true = radio accepted it. */
    private interface BtSendDone {
        void onDone(boolean accepted);
    }

    /** Result of addIncoming: the bubble + whether it was a repeat. */
    static class Incoming {
        Msg msg;
        boolean duplicate;
    }

    static class Station {
        String identity, grid = "";
        /** Direct-path SNR only; a relayed copy never
         *  overwrites it with the repeater's RF path. */
        Double snr;
        long lastAt;
        /** Last heard through a repeater (originator rule):
         *  plotted on the originator, marked ↻ via. */
        boolean viaRelay;
        String lastVia = "";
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
    private HorizontalScrollView chatPickerScroll;
    private boolean btEverReady;
    /**
     * Address that once reached ready (persisted, v0.2.37):
     * auto-reconnect keeps retrying the remembered radio
     * even when this app session never got ready yet (radio
     * off at app start) — before, that first failure stopped
     * reconnecting entirely. A never-ready tapped device
     * still does not retry forever.
     */
    private String btReadyAddress = "";
    private String btAddress = "";
    private String btName = "";
    private String btStatusText = "Not connected";
    private final ReconnectBackoff reconnectBackoff = new ReconnectBackoff();
    private Runnable reconnectRunnable;
    /**
     * Read-sync (v0.2.40): log seqs seen in the app but
     * not yet confirmed by the radio. Persisted in prefs
     * (btPendingSeenSeqs), so app restart and disconnect
     * lose nothing; flushed at lowest priority when the
     * radio advertises caps bit 64, silently kept otherwise.
     */
    private ReadSync.PendingSeen pendingSeen =
            new ReadSync.PendingSeen();
    private boolean readSyncInFlight;
    private boolean readSyncFlushScheduled;
    private int readSyncFailures;
    /** Log seq/flag of the BT record being added, for
     *  addIncoming (recursion shares it); -1/false = none. */
    private long btIncomingSeq = -1;
    private boolean btIncomingRadioUnreadKnown;
    private boolean btIncomingRadioUnread;
    private final Map<String, Msg> btLongMessages = new java.util.HashMap<>();
    /** Long-message heads that were retransmissions: skip their parts. */
    private final java.util.Set<String> btDupLongHeads =
            new java.util.LinkedHashSet<>();
    /** Retransmission dedupe, shared by BT log and acoustic RX. */
    private final MessageDedupe dedupe = new MessageDedupe();
    private final Map<String, Msg> dedupeBubbles =
            new LinkedHashMap<>();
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
    /**
     * Payload encryption (v0.2.21, Settings → Encryption):
     * Audio mode encrypts in the app with encKey (derived key
     * only, hex in prefs — the passphrase is never stored);
     * Monkey Talkie mode keeps key+logic in the radio and the
     * app key is not used there. Default OFF.
     */
    private boolean encEnabled;
    private byte[] encKey;
    /** Audio-mode KDF running on its background thread. */
    private boolean encDeriving;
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
    static final int TAB_CHATS = 0;
    static final int TAB_STATIONS = 1;
    static final int TAB_QUICK = 2;
    static final int TAB_BBS = 3;
    static final int TAB_SETTINGS = 4;
    static final int TAB_BANANAS = 5;

    // JungleBBS internet client (v0.2.23, BBS tab): terminal
    // state lives here so switching tabs keeps the session
    // and scrollback. Cookie/CSRF/session are memory-only in
    // BbsClient; a remembered password is Keystore-encrypted
    // (BbsSecretStore) and cleared on logout. Server URL +
    // username + remember flag are plain prefs.
    private BbsClient bbsClient;
    private BbsSecretStore bbsSecrets;
    private String bbsStatusText = "Not logged in";
    private String bbsPrompt = "";
    private final StringBuilder bbsTerminal = new StringBuilder();
    private boolean bbsBusy;
    private TextView bbsStatusView;
    private TextView bbsTerminalView;
    private ScrollView bbsTerminalScroll;
    private TextView bbsPromptView;
    private EditText bbsCommandInput;
    private Button bbsLoginButton;
    private Runnable bbsHeartbeatRunnable;

    // JL1 BBS via radio (v0.2.24, BBS tab top section):
    // visitor client for the public JungleBBS room through
    // a gateway station (home station Studio + radio).
    // Grant + receipt check reuse the internet login above
    // (BbsClient); frames travel over JL1 (BbsRadio).
    // Separate terminal/status from the internet BBS.
    private final BbsRadio.Session bbsRadioSession =
            new BbsRadio.Session();
    private final Object bbsRadioLock = new Object();
    private BbsRadio.Transport bbsRadioTransport;
    private String bbsRadioTransportKey = "";
    private final StringBuilder bbsRadioTerminal =
            new StringBuilder();
    private String bbsRadioStatusText =
            "Not connected via radio";
    private boolean bbsRadioBusy; // grant/verify HTTP
    /** Last radio operation timed out (state line, v0.2.25). */
    private boolean bbsRadioTimedOut;
    /** Quick-command chips, enabled by session state. */
    private final java.util.Map<String, Button>
            bbsRadioQuickButtons = new java.util.HashMap<>();
    private TextView bbsRadioStatusView;
    private TextView bbsRadioTerminalView;
    private ScrollView bbsRadioTerminalScroll;
    private TextView bbsRadioPromptView;
    private TextView bbsRadioIdentityView;
    private EditText bbsRadioGatewayInput;
    private EditText bbsRadioCommandInput;
    private Button bbsRadioConnectButton;
    // Public offgrid room (v0.2.26, BbsPublic): default
    // radio route, no internet login/grant/pairing. The
    // legacy grant flow below only runs when the operator
    // explicitly ticks the legacy checkbox.
    private final BbsPublic.Session bbsPublicSession =
            new BbsPublic.Session();
    private CheckBox bbsLegacyGrantBox;
    private Button bbsGatewaysButton;
    // TX honesty (v0.2.28): what the outbound BBS message
    // is, and what the radio actually did with the fragment
    // in flight. Link STATUS_OK is only TX-queue
    // acceptance; the STATUS tx-status byte (0 idle /
    // 1 queued-keying-playing / 2 sent ok / 3 failed) is
    // polled after acceptance. See BbsRadio TX_OUTCOME_*.
    private String bbsTxLabel = "BBS";
    private String bbsTxGateway = "";
    private boolean bbsTxPublicRoom;
    private int bbsTxFragIndex;
    private int bbsTxFragCount = 1;
    private int bbsTxAttempt;
    private int bbsTxOutcome = BbsRadio.TX_OUTCOME_UNKNOWN;
    private String bbsTxRefusedReason = "";
    /** Last tx-status reported to terminal (-2 = none). */
    private int bbsTxLastReported = -2;
    /** Generation guard for the tx-status poll loop. */
    private int bbsTxPollGen;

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
    /** Status-strip state dot + right-hand mode/frequency. */
    private TextView statusDot;
    private TextView statusRight;
    private LinearLayout statusStrip;
    /**
     * Analogue VU strip (v0.2.37, Audio mode only): RX and
     * TX bars under the status strip; tapping the strip
     * opens the full scope+waterfall overlay, tapping
     * beside it closes it again. In Monkey Talkie mode the
     * strip and overlay stay hidden — the radio is the
     * station, there is no phone audio to meter.
     */
    private LinearLayout vuRow;
    private VuBarView vuRx;
    private VuBarView vuTx;
    private FrameLayout scopeOverlay;
    /**
     * Band-scope waterfall over Bluetooth (v0.2.41,
     * Ferrite LINK-84): the radio's swept-RSSI scope
     * streamed to the app. No caps bit exists, so the
     * entry strip only appears after a read probe answers
     * Ok on this session; UnknownType hides it (old
     * firmware). Running it opens the scope screen on the
     * radio and pauses JL1 receive/auto-TX there, so it
     * starts only on an explicit tap, stops before any
     * chat send, on leaving the view, on backgrounding
     * and on disconnect. It never changes slot C's mode:
     * JL1 stays selected, just paused. Probe/keepalive
     * ride at the queue's lowest priority, behind chat,
     * ACK traffic and the subscribe renew.
     */
    private LinearLayout btScopeRow;
    private FrameLayout btScopeOverlay;
    private ScopeWaterfallView btScopeView;
    private TextView btScopeStatus;
    private Button btScopeToggle;
    private Boolean btScopeAvailable; // null = not probed
    private boolean btScopeWantRunning;
    private FerriteLink.ScopeHead btScopeHead;
    private int btScopeStep10Hz = 1250; // 12.5 kHz
    private Runnable btScopeKeepalive;
    /** Outstanding station pings (v0.2.37, audio path). */
    private final PingTracker pingTracker = new PingTracker();
    /** Open station popup's ping line/button, when shown. */
    private TextView pingStatusView;
    private Button pingButton;
    private String pingPopupIdentity = "";
    /**
     * Monkey avatar per sender identity (v0.2.36): random on
     * first sight, then fixed for that station, persisted in
     * prefs ("avatarMap"). Local only — never on the radio.
     */
    private AvatarAssigner avatars;
    private Button[] tabButtons;
    private ScrollView chatScroll;
    private LinearLayout chatList;
    /**
     * Chat scroll state (v0.2.41, ChatScrollPolicy):
     * re-renders only follow to the bottom when the operator
     * is already there, just sent something themselves
     * (addOwnMessage), or (re)opened the chat page. Scrolled
     * back, the position is restored after the rebuild and
     * chatNewBelow counts what arrived underneath, shown on
     * the pill above the composer. Catch-up bursts after a
     * reconnect therefore never yank the reader away.
     */
    private boolean chatForceScrollBottom = true;
    private String chatRenderedKey = "";
    private int chatRenderedCount;
    private int chatNewBelow;
    private Button chatNewBelowButton;
    private EditText composer;
    private Button composerQuick;
    private TextView composerCounter;
    private TextView btLogView;
    private LinearLayout btDeviceList;
    private boolean rxOn;

    // ------------------------------------------------------------ lifecycle
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("jl1", MODE_PRIVATE);
        bbsSecrets = new BbsSecretStore(prefs);
        avatars = new AvatarAssigner(
                AvatarAssigner.decode(
                        prefs.getString("avatarMap", "")),
                new java.util.Random());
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
        // Editable Quick Send templates; a corrupt stored set
        // degrades slot by slot to the stock defaults.
        quickTemplates = QuickTemplates.decode(
                prefs.getString("quickTemplates", ""));
        connectionMode = prefs.getInt("connectionMode", 0);
        ackAttempts = prefs.getInt("ackAttempts",
                AckRetry.DEFAULT_ATTEMPTS);
        encEnabled = prefs.getBoolean("encEnabled", false);
        encKey = Jl1Crypto.fromHex(prefs.getString("encKeyHex", ""));
        if (encKey == null || encKey.length != Jl1Crypto.KEY_LEN) {
            encKey = null;
            encEnabled = false; // on without a key cannot send
        }
        btPin = prefs.getString("btPin", "");
        // Pending read-sync seqs survive the restart; they go
        // out on the next ready session with caps bit 64.
        pendingSeen = ReadSync.PendingSeen.decode(
                prefs.getString("btPendingSeenSeqs", ""));
        btAddress = prefs.getString("btAddress", "");
        btName = prefs.getString("btName", "");
        btReadyAddress = prefs.getString("btReadyAddress", "");
        // Persisted-state sanity (v0.2.16): a bad stored value
        // must never brick every restart (speed/favourite out
        // of range crashed, a rejected callsign threw in
        // onCreate). Correct, write back, name it in debug.
        PrefsSanity.Result sanity = PrefsSanity.check(
                callsign, grid, speed, txLevel, favourite,
                QuickTemplates.COUNT, connectionMode, ackAttempts,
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
            Jl1Protocol.Frame frame =
                    Jl1Protocol.decodeFrame(result.bytes);
            if (frame != null
                    && BbsRadio.isBbsType(frame.type)) {
                // BBS via radio: routed to the BBS terminal,
                // never a chat bubble. Only ACKed/answered
                // while a radio BBS visit is armed.
                synchronized (bbsRadioLock) {
                    if (bbsRadioTransport != null
                            && (bbsRadioSession.pending()
                                    || bbsRadioSession.connected)) {
                        bbsRadioTransport.receive(result.bytes);
                    }
                }
            } else {
                synchronized (session) {
                    frame = session.receive(result.bytes,
                            result.snrDb);
                }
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
                new FerriteClient.Transport() {
                    @Override public void send(byte[] bytes) {
                        bt.write(bytes);
                    }
                    @Override public void sendSlow(byte[] bytes) {
                        bt.writeSlow(bytes);
                    }
                },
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
        // Scope+waterfall overlay above the whole UI (chat
        // stays untouched underneath); splash above that.
        scopeOverlay = buildScopeOverlay();
        rootFrame.addView(scopeOverlay);
        btScopeOverlay = buildBtScopeOverlay();
        rootFrame.addView(btScopeOverlay);
        rootFrame.addView(buildSplash(rootFrame));
        applyKeyboardInsets(rootFrame);
        setContentView(rootFrame);
        showTab(0);
        requestPermissionsIfNeeded();
        ui.postDelayed(this::tickLoop, 1000);
    }

    @Override public void onBackPressed() {
        // Back closes the waterfall overlay first; the chat
        // underneath (scroll, composer, keyboard) is intact.
        if (scopeOverlay != null
                && scopeOverlay.getVisibility() == View.VISIBLE) {
            hideScopeOverlay();
            return;
        }
        if (btScopeOverlay != null
                && btScopeOverlay.getVisibility() == View.VISIBLE) {
            hideBtScopeOverlay();
            return;
        }
        super.onBackPressed();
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
        // Waterfall pauses JL1 on the radio: never leave it
        // running behind a backgrounded app.
        stopBtScope("Waterfall stopped (app in background)");
        persistHistory();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (beacon != null) beacon.stop();
        stopBbsHeartbeat();
        if (isFinishing()) disconnectMonkey();
        super.onDestroy();
    }

    private void buildSession() {
        session = new Jl1Protocol.Session(callsign, this::transmitFrame, new Jl1Protocol.Session.Events() {
            @Override public void onChat(String from, String dst, boolean broadcast,
                                         String text, int msgId, Double snr) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, dst, broadcast, text,
                            snr, null, false, msgId, false, false, "", null, "");
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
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
            @Override public void onPong(String from, Double snr) {
                // PONG is station status, never a chat bubble
                // or unread badge (v0.2.37 ping).
                ui.post(() -> handlePong(from));
            }
            @Override public void onCq(String from, String text, Double snr) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, BROADCAST, true,
                            "CQ: " + text, snr);
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
                });
            }
            @Override public void onChatRelay(String from, String dst,
                    boolean broadcast, String text, int msgId,
                    Double snr, boolean encrypted, boolean decrypted,
                    String prefix, Jl1Ext.Trailer relay) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, dst, broadcast,
                            text, snr, null, false, msgId,
                            encrypted, decrypted, prefix, relay, "");
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
                });
            }
            @Override public void onCqRelay(String from, String text,
                    Double snr, boolean encrypted, boolean decrypted,
                    String prefix, Jl1Ext.Trailer relay) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, BROADCAST, true,
                            decrypted ? "CQ: " + text : text, snr,
                            null, false, -1, encrypted, decrypted,
                            prefix, relay, "");
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
                });
            }
            @Override public void onRepeat(String from, String dst,
                    int kind, int msgId, Jl1Ext.Trailer relay,
                    Double snr) {
                // Relay copy of a shown (or own sent) message:
                // ↻ on the existing bubble, no new bubble, no
                // unread, no sound.
                ui.post(() -> noteRelayRepeat(from, dst, msgId,
                        relay, snr));
            }
            @Override public void onHello(String from, String grid, String info) {
                ui.post(() -> {
                    Incoming in = addIncoming(from, BROADCAST, true,
                            "HELLO" + (grid == null || grid.isEmpty() ? "" : " " + grid)
                                    + (info.isEmpty() ? "" : " — " + info), null);
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
                });
            }
        });
        session.setMaxAttempts(ackAttempts);
        session.setEncryptionKey(encKey);
        // A new TX identity invalidates any radio BBS link
        // (grants bind the identity); start that visit over.
        resetBbsRadio("TX identity changed — BBS via radio "
                + "disconnected");
    }

    private void tickLoop() {
        synchronized (session) { session.tick(); }
        bbsRadioTick();
        pingTimeoutTick();
        if (psk != null) psk.tick();
        audioWatchdogTick();
        refreshAckProgress();
        refreshStatusStrip();
        // Radio STATUS (identity/ENC) can land while text is
        // already typed; keep the counter/red state honest.
        if (currentTab == TAB_CHATS) updateComposerCounter();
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
        if (currentTab == TAB_SETTINGS) refreshAudioDebug();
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
            if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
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
        int radioSsid = Jl1Protocol.ssidOf(radioStatus.identity);
        if (radioSsid > 0) {
            sb.append(" (handheld station -").append(radioSsid)
                    .append("; the bare call ")
                    .append(Jl1Protocol.baseCallsign(
                            radioStatus.identity))
                    .append(" also reaches you, other SSIDs"
                            + " are separate stations)");
        }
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
            showTab(TAB_SETTINGS);
            return;
        }
        sendLocation = mode;
        prefs.edit().putInt("sendLocation", mode.ordinal()).apply();
        if (mode == SendLocation.Mode.OFF) stopLocationUpdates();
        else startLocationUpdates();
        if (psk != null) configurePsk();
        showTab(TAB_SETTINGS);
    }

    /**
     * Outgoing text with the grid appended, radio-style. GPS
     * coordinates only ride on beacons (2026-12-26), never on
     * normal chat/CQ — saves bytes in the 64-byte fragment.
     */
    private String withLocation(String text) {
        return SendLocation.appendLocation(text,
                sendLocation == SendLocation.Mode.OFF
                        ? SendLocation.Mode.OFF
                        : SendLocation.Mode.GRID,
                effectiveGrid(), false, 0, 0);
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
        /** BBS via radio: frame really played / cancelled. */
        Runnable onPlayed;
        Runnable onCancelled;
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
                if (item.type == Jl1Protocol.TYPE_PING
                        && item.dst != null) {
                    pingTracker.cancel(item.dst);
                    refreshPingPopup();
                }
                if (item.onCancelled != null) {
                    item.onCancelled.run();
                }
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
                // Ping round-trip clock likewise starts when
                // the PING really left the speaker.
                if (item.type == Jl1Protocol.TYPE_PING
                        && item.dst != null) {
                    pingTracker.markTransmitted(item.dst,
                            System.currentTimeMillis());
                }
                if (item.onPlayed != null) item.onPlayed.run();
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
    // ------------------------------------------------- encryption
    // Payload encryption (v0.2.21, Jl1Crypto): Audio mode
    // encrypts CHAT/CQ/Quick Send words in the app with the app
    // key; the callsign/grid prefix and header stay readable.
    // Monkey Talkie mode never encrypts app-side — key and logic
    // live in the radio (Settings → Encryption sets it there).
    // HELLO/beacon stay plain in Audio mode (identity frames).

    /** Audio-mode outgoing encryption is on and has a key. */
    private boolean audioEncryptionOn() {
        return connectionMode == 0 && encEnabled && encKey != null;
    }

    /**
     * Readable prefix: "PD1XYZ JO22NC " / "CQ PD1XYZ JO22NC ".
     * Grid (and GPS coords in Grid+GPS mode) only when Send
     * location is on — the same choice as plain messages, and
     * readable by design so stations stay identifiable.
     */
    private String encPrefix(boolean cq) {
        StringBuilder sb = new StringBuilder();
        if (cq) sb.append("CQ ");
        sb.append(callsign);
        if (sendLocation != SendLocation.Mode.OFF) {
            String g = effectiveGrid();
            if (g != null && !g.trim().isEmpty()) {
                // Grid only: GPS coordinates ride on beacons
                // only, not normal messages (2026-12-26).
                sb.append(' ').append(g.trim().toUpperCase(Locale.US));
            }
        }
        sb.append(' ');
        return sb.toString();
    }

    /**
     * Friendly refusal when these words cannot be encrypted
     * (too long for the 120-byte single-fragment cap), else "".
     * Checked before the composer clears so the text survives.
     */
    private String encRefusalFor(String words) {
        if (!audioEncryptionOn()) return "";
        return Jl1Crypto.tooLongMessage(encPrefix(false), words);
    }

    /** Encrypted chat/Quick Send bubble + session send (Audio). */
    private void sendEncryptedChat(String words, String dst) {
        String prefix = encPrefix(false);
        String refusal = Jl1Crypto.tooLongMessage(prefix, words);
        if (!refusal.isEmpty()) {
            toast(refusal);
            setStatus(refusal);
            return;
        }
        try {
            int msgId;
            synchronized (session) {
                msgId = session.sendChatEncrypted(prefix, words, dst);
            }
            Msg m = new Msg();
            m.from = callsign; m.dst = dst; m.text = prefix + words;
            m.rawText = words; m.viaBt = false; m.encrypted = true;
            m.at = System.currentTimeMillis(); m.msgId = msgId;
            m.mine = true;
            m.ackEntry = ackTracker.register(dst, m.text, msgId,
                    m.at, m);
            if (m.ackEntry != null) {
                ackTracker.noteAttempt(m.ackEntry, 1, ackAttempts, 0);
            }
            m.status = (BROADCAST.equals(dst)
                    ? "broadcast · no ACK"
                    : "sent · " + AckRetry.waitingLabel(1,
                            ackAttempts, 0, m.at))
                    + " · 🔒 encrypted";
            addOwnMessage(dst, m);
            if (currentTab == 0) refreshChat();
        } catch (Exception e) {
            toast(e.getMessage());
            setStatus(e.getMessage());
        }
    }

    /**
     * Composed-length estimate for the composer text, mirroring
     * the radio compose path in BT mode (identity/grid/loc-mode
     * from STATUS; location dropped whole when it does not fit,
     * refusal only over 64 — ENC payload cap 120) and the app
     * compose in Audio mode. Null when it cannot be estimated
     * (BT identity not known yet, audio ENC has its own guard).
     */
    private ComposeLength.Result composeEstimate(String words) {
        boolean broadcast = UnreadChats.ALL.equals(currentChat)
                || BROADCAST.equals(currentChat);
        if (connectionMode == 1) {
            if (radioStatus == null || !radioStatus.identityKnown
                    || radioStatus.identity.isEmpty()) return null;
            String loc = ComposeLength.locationSuffix(
                    radioStatus.locMode, radioStatus.grid,
                    radioStatus.hasPos, radioStatus.lat,
                    radioStatus.lon);
            return ComposeLength.radio(radioStatus.identity, words,
                    broadcast, loc,
                    radioStatus.encKnown && radioStatus.encOn);
        }
        if (audioEncryptionOn()) return null;
        String loc = sendLocation == SendLocation.Mode.OFF ? ""
                : ComposeLength.locationSuffix(
                        sendLocation == SendLocation.Mode.GRID_GPS
                                ? 2 : 1,
                        effectiveGrid(), hasFreshPhoneFix(),
                        phoneLat, phoneLon);
        return ComposeLength.audio(words, loc);
    }

    /**
     * Word budget for one composer message: the bytes left
     * for the typed words after identity/location/ENC
     * overhead, mirroring composeEstimate's compose paths.
     * Every split part is counted with its own prefix this
     * way. -1 when it cannot be known yet (BT identity not
     * read) — then over-long text is refused, never split
     * blind.
     */
    private int composerWordBudget(String words) {
        boolean broadcast = UnreadChats.ALL.equals(currentChat)
                || BROADCAST.equals(currentChat);
        if (connectionMode == 1) {
            if (radioStatus == null || !radioStatus.identityKnown
                    || radioStatus.identity.isEmpty()) return -1;
            String identity = radioStatus.identity;
            String loc = ComposeLength.locationSuffix(
                    radioStatus.locMode, radioStatus.grid,
                    radioStatus.hasPos, radioStatus.lat,
                    radioStatus.lon);
            int locBytes = loc.isEmpty() ? 0
                    : 1 + ComposeLength.utf8Bytes(loc);
            if (radioStatus.encKnown && radioStatus.encOn) {
                String prefix = (broadcast && startsWithCq(words)
                        ? "CQ " : "") + identity;
                return ComposeLength.MAX_ENC_PAYLOAD
                        - (1 + ComposeLength.utf8Bytes(prefix)
                                + locBytes + 1 + 12 + 16);
            }
            return ComposeLength.MAX_PLAIN
                    - ComposeLength.utf8Bytes(identity)
                    - 1 - locBytes;
        }
        if (audioEncryptionOn()) {
            return Jl1Crypto.maxWordsBytes(encPrefix(false));
        }
        String loc = sendLocation == SendLocation.Mode.OFF ? ""
                : ComposeLength.locationSuffix(
                        sendLocation == SendLocation.Mode.GRID_GPS
                                ? 2 : 1,
                        effectiveGrid(), hasFreshPhoneFix(),
                        phoneLat, phoneLon);
        return ComposeLength.MAX_PLAIN
                - (loc.isEmpty() ? 0
                        : 1 + ComposeLength.utf8Bytes(loc));
    }

    /** Broadcast text opening with the CQ token. */
    private static boolean startsWithCq(String words) {
        String t = words == null ? "" : words.trim();
        return t.length() >= 2
                && t.substring(0, 2).equalsIgnoreCase("CQ")
                && (t.length() == 2 || t.charAt(2) == ' ');
    }

    /**
     * How the current composer text would go out: one part
     * when it fits, sequential parts when it is over the
     * byte limit (each part counted with its own prefix),
     * or an empty list when splitting cannot make it fit
     * safely (budget unknown/too small, or more parts than
     * the send queue should swallow at once).
     */
    private List<String> composerParts(String text) {
        int budget = composerWordBudget(text);
        if (budget <= 0) return new ArrayList<>();
        boolean broadcast = UnreadChats.ALL.equals(currentChat)
                || BROADCAST.equals(currentChat);
        String body = text;
        // Only the radio compose path strips the CQ token;
        // in Audio mode it is plain words and stays counted.
        boolean cq = connectionMode == 1 && broadcast
                && startsWithCq(text);
        if (cq) body = text.trim().substring(2).trim();
        List<String> parts = ComposeSplit.split(body, budget);
        if (parts.size() > SendRouter.MAX_QUEUED_SENDS) {
            return new ArrayList<>();
        }
        if (cq && !parts.isEmpty()) {
            parts.set(0, "CQ " + parts.get(0));
        }
        return parts;
    }

    /**
     * Send button: fits = one message as before; over the
     * limit = split into sequential messages through the
     * same send path (own bubble and ACK state per part,
     * in order via the existing queues). Only when a split
     * cannot be made safely does the old refusal show, with
     * the typed text kept for shortening.
     */
    private void sendComposerText() {
        if (composer == null) return;
        String text = composer.getText().toString().trim();
        if (text.isEmpty()) return;
        String dst = UnreadChats.ALL.equals(currentChat)
                ? BROADCAST : currentChat;
        ComposeLength.Result est = composeEstimate(text);
        boolean over = est != null && !est.fits();
        if (!over && audioEncryptionOn()) {
            over = !encRefusalFor(text).isEmpty();
        }
        if (!over) {
            composer.setText("");
            sendText(text, dst);
            return;
        }
        List<String> parts = composerParts(text);
        if (parts.size() < 2) {
            String refusal = audioEncryptionOn()
                    && !encRefusalFor(text).isEmpty()
                    ? encRefusalFor(text)
                    : est != null ? est.refusal()
                    : "Not sent — too long to split safely; "
                            + "shorten it and resend.";
            toast(refusal);
            setStatus(refusal);
            return;
        }
        composer.setText("");
        setStatus("Sending as " + parts.size()
                + " messages (too long for one)…");
        if (connectionMode == 1) {
            // Monkey Talkie: strictly sequential parts
            // (v0.2.38 field bug: offering all parts at once
            // made part 2 hit the radio mid-TX, exhaust its
            // busy retries and land on a manual Resend).
            sendSplitViaMonkey(parts, dst);
            return;
        }
        // Audio: the session queues frames one at a time on
        // the modem; there is no busy refusal to run into.
        for (String part : parts) {
            sendText(part, dst);
        }
    }

    /**
     * Live byte counter above the composer. Over the limit
     * the text field itself turns clearly red (field bug
     * 2026-12-27: the counter was right but typing past it
     * looked fine) and the counter says the text will go
     * out as N sequential messages — or that it cannot be
     * split and must be shortened.
     */
    private void updateComposerCounter() {
        if (composerCounter == null || composer == null) return;
        String words = composer.getText().toString();
        ComposeLength.Result r = words.trim().isEmpty()
                ? null : composeEstimate(words);
        boolean encOver = !words.trim().isEmpty()
                && audioEncryptionOn()
                && !encRefusalFor(words).isEmpty();
        if (r == null && !encOver) {
            composerCounter.setVisibility(View.GONE);
            composer.setBackground(rounded(CREAM_PANEL,
                    dp(22), CREAM_LINE));
            return;
        }
        boolean over = encOver || (r != null && !r.fits());
        composer.setBackground(over
                ? rounded(RED_BG, dp(22), RED, 2)
                : rounded(CREAM_PANEL, dp(22), CREAM_LINE));
        composerCounter.setVisibility(View.VISIBLE);
        String label = r != null ? r.counter()
                : ComposeLength.utf8Bytes(words.trim())
                        + " bytes";
        if (over) {
            List<String> parts = composerParts(words.trim());
            label += parts.size() >= 2
                    ? " · too long for one — Send splits it "
                            + "into " + parts.size()
                            + " messages"
                    : " · too long — shorten it";
        } else if (r != null && r.locationDropped) {
            label += " · location dropped (no room)";
        }
        composerCounter.setText(label);
        composerCounter.setTextColor(over ? RED
                : r != null && r.locationDropped
                        ? Color.parseColor("#A16207")
                        : INK_MUTED);
        composerCounter.setTypeface(over
                ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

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
        if (encEnabled && encKey == null) {
            // Never silently fall back to plain.
            String msg = "🔒 Encryption is on but no app key is"
                    + " set — set a key in Settings → Encryption"
                    + " or turn encryption off. Nothing was sent.";
            toast(msg);
            setStatus(msg);
            return;
        }
        if (audioEncryptionOn()) {
            // rawText is the user words here (composer text, or
            // a Quick Send template — sendQuick passes words
            // only when encryption is on; the readable prefix
            // carries callsign/grid instead).
            sendEncryptedChat(rawText, dst);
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
        if (encEnabled && encKey == null) {
            String msg = "🔒 Encryption is on but no app key is"
                    + " set — set a key in Settings → Encryption"
                    + " or turn encryption off. Nothing was sent.";
            toast(msg);
            setStatus(msg);
            return;
        }
        if (audioEncryptionOn()) {
            String prefix = encPrefix(true);
            try {
                synchronized (session) {
                    session.cqEncrypted(prefix, "");
                }
            } catch (Exception e) {
                toast(e.getMessage());
                setStatus(e.getMessage());
                return;
            }
            Msg em = new Msg();
            em.from = callsign; em.dst = BROADCAST;
            em.text = prefix.trim(); em.encrypted = true;
            em.at = System.currentTimeMillis(); em.mine = true;
            em.status = "broadcast · no ACK · 🔒 encrypted";
            addOwnMessage(BROADCAST, em);
            setStatus("🔒 Encrypted CQ queued (acoustic) — "
                    + txHint());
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
     * Station ping from the station popup (v0.2.37). Audio
     * mode only: the Monkey Talkie link has no ping
     * operation (binary JL1 sub-ops are status/send/CQ/
     * quick/ENC/BBS/fragment), and inventing one would
     * need new firmware — the popup says so and disables
     * the button there instead. One ping at a time per
     * station; feedback lands in the popup, the status
     * strip and a toast. PONG never becomes a chat bubble.
     */
    private void pingStation(String identity) {
        if (connectionMode == 1) {
            toast("Ping is audio-mode only — the Monkey "
                    + "Talkie link has no ping operation");
            return;
        }
        if (!pingTracker.start(identity,
                System.currentTimeMillis())) {
            toast("Ping to " + identity
                    + " already waiting for PONG");
            return;
        }
        try {
            synchronized (session) { session.ping(identity); }
        } catch (Exception e) {
            pingTracker.cancel(identity);
            toast(e.getMessage());
            setStatus(e.getMessage());
            refreshPingPopup();
            return;
        }
        String msg = "📡 Ping to " + identity + " queued — "
                + txHint() + ", then waiting for PONG"
                + (rxOn ? "" : " (turn RX on to hear it)");
        setStatus(msg);
        toast(msg);
        refreshPingPopup();
    }

    /** Decoded PONG addressed to us: close the ping out. */
    private void handlePong(String from) {
        long rtt = pingTracker.onPong(from,
                System.currentTimeMillis());
        if (rtt < 0) {
            // Unsolicited PONG: station heard (onHeard did
            // that), nothing else to show.
            return;
        }
        String msg = "📡 PONG from " + from + " · "
                + String.format(Locale.US, "%.1f",
                        rtt / 1000.0) + " s round trip";
        setStatus(msg);
        toast(msg);
        refreshPingPopup();
    }

    /** Ping timeouts, driven from the 1 s tick loop. */
    private void pingTimeoutTick() {
        for (String identity : pingTracker.expire(
                System.currentTimeMillis())) {
            String msg = "📡 No PONG from " + identity
                    + " — ping timed out";
            setStatus(msg);
            toast(msg);
            refreshPingPopup();
        }
    }

    /** Keep an open station popup's ping line honest. */
    private void refreshPingPopup() {
        if (pingStatusView == null || pingButton == null) {
            return;
        }
        boolean pending = pingTracker.isPending(
                pingPopupIdentity);
        pingButton.setEnabled(connectionMode == 0 && !pending);
        if (pending) {
            pingStatusView.setText("📡 Ping sent — waiting "
                    + "for PONG from " + pingPopupIdentity
                    + "…");
        }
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

    /** Quick Send tab tap (templates + favourite): broadcast. */
    private void sendQuick(int index) {
        sendQuick(index, BROADCAST);
    }

    /**
     * One Quick Send tap, from the Quick Send tab (broadcast)
     * or the composer chooser (the open chat's destination:
     * directed chat = directed, Channel/All = broadcast).
     *
     * Stock vs edited (QuickTemplates): a slot whose text still
     * equals the stock default keeps the existing template
     * path — Bluetooth sub-op 3 (index only, the radio
     * prepends its own callsign) or, in Audio mode, the
     * composed "CALLSIGN template" broadcast text. An edited
     * slot has no index the radio knows, so it sends as plain
     * text through the normal chat composition: Bluetooth
     * directed sub-op 1 / broadcast sub-op 2 with NO app
     * identity prepended (the radio composes callsign/grid
     * itself), Audio mode "CALLSIGN text" with the usual
     * location append, exactly like a typed message.
     *
     * One deliberate exception: a stock template tapped inside
     * a directed chat also goes as plain directed text, because
     * sub-op 3 cannot carry a destination — it would broadcast
     * a message the operator aimed at one station and could
     * never earn the directed ACK/green check. The on-air text
     * is the same either way; only the addressing differs.
     * Feedback lands where the operator tapped: the bubble in
     * the open chat plus the header status (and the TX prompt
     * in manual-PTT Audio mode), never only on another tab.
     */
    private void sendQuick(int index, String dst) {
        if (index < 0 || index >= QuickTemplates.COUNT) return;
        String text = quickTemplates[index];
        boolean broadcast = BROADCAST.equals(dst);
        boolean stockIndex = QuickTemplates.sendKind(
                quickTemplates, index)
                == QuickTemplates.SendKind.STOCK_INDEX && broadcast;
        if (stockIndex) {
            SendRouter.Route route = SendRouter.route(
                    SendRouter.Entry.QUICK, connectionMode == 1);
            if (route.isBluetooth()) {
                sendViaMonkey(route, null, BROADCAST, index,
                        "Quick Send");
            } else if (audioEncryptionOn()) {
                // Words only; prefix carries callsign/grid.
                sendText(text, BROADCAST);
                setStatus("🔒 Quick Send queued: " + text + " — "
                        + txHint());
            } else {
                sendText(callsign + " " + text, BROADCAST);
                setStatus("Quick Send queued: " + text + " — "
                        + txHint());
            }
            return;
        }
        // Edited slot, or stock aimed at one station: plain
        // text through the one chat send path. In Monkey
        // Talkie mode sendText carries the text untouched (the
        // radio adds its identity); in Audio mode the app
        // composes callsign + text and appends location.
        if (connectionMode == 1 || audioEncryptionOn()) {
            // BT: radio composes identity. Audio+encryption:
            // readable prefix composes it. Either way the
            // template text is the words, nothing prepended.
            sendText(text, dst);
        } else {
            sendText(callsign + " " + text, dst);
            setStatus("Quick Send queued: " + text
                    + (broadcast ? "" : " to " + dst) + " — "
                    + txHint());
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
        m.quickIndex = quickIndex;
        // The radio encrypts (or not) with its own key; mark
        // the bubble only when STATUS says ENC is on.
        m.encrypted = radioStatus != null && radioStatus.encKnown
                && radioStatus.encOn;
        m.at = System.currentTimeMillis();
        String text;
        if (route == SendRouter.Route.BT_QUICK) {
            m.text = quickTemplates[quickIndex];
            // Template words as rawText too, so a not-sent
            // Quick Send can Resend (and survives restart).
            text = m.text;
        } else {
            text = rawText == null ? "" : rawText.trim();
            m.text = text;
        }
        m.rawText = text;
        if (route == SendRouter.Route.BT_DIRECTED) {
            m.ackEntry = ackTracker.register(dst, text, -1, m.at, m);
        }
        addOwnMessage(dst, m);
        executeBtSend(m, route, text, quickIndex, label);
    }

    /**
     * Run one Bluetooth send for an existing own-message row
     * (first send and Resend share this, v0.2.37): Resend
     * reuses the same row, so a failed part never duplicates
     * and split parts keep their order. Not connected =
     * visibly not sent with a Resend action on the row;
     * nothing is queued for later surprise TX.
     */
    private void executeBtSend(Msg m, SendRouter.Route route,
                               String text, int quickIndex,
                               String label) {
        executeBtSend(m, route, text, quickIndex, label, null);
    }

    private void executeBtSend(Msg m, SendRouter.Route route,
                               String text, int quickIndex,
                               String label, BtSendDone completion) {
        // The band scope pauses JL1 TX on the radio, so a
        // chat send stops the waterfall first (STOP rides
        // ahead of this send in the link queue). A beacon
        // is exempt: it queues on the radio and goes out
        // once the scope stops, instead of killing the
        // waterfall the operator is watching.
        if (!"Beacon".equals(label)) {
            stopBtScope("Waterfall stopped to send");
        }
        String dst = m.dst;
        if (!bt.isReady()) {
            m.status = "not sent — Monkey Talkie not connected (Settings)";
            m.failReason = "not sent — Monkey Talkie not connected";
            m.resend.markNotSent();
            ackTracker.fail(m.ackEntry, m.failReason);
            syncMessage(m);
            if (currentTab == 0) refreshChat();
            setStatus(label + " not sent — Monkey Talkie not connected"
                    + " — Resend on the message after reconnect");
            toast("Not connected — tap Resend on the message "
                    + "after reconnecting");
            if (completion != null) completion.onDone(false);
            return;
        }
        m.failReason = "";
        m.status = label + " via Monkey Talkie · waiting for radio…"
                + " · radio adds its own identity"
                + (m.encrypted ? " · 🔒 radio encryption" : "");
        syncMessage(m);
        if (currentTab == 0) refreshChat();
        setStatus(m.status);
        btConsole(route == SendRouter.Route.BT_QUICK
                ? "> JL1 Quick Send " + (quickIndex + 1) + ": "
                        + quickTemplates[quickIndex]
                : route == SendRouter.Route.BT_DIRECTED
                        ? "> JL1 send " + dst + ": " + text
                        : "> JL1 CQ: " + text);
        final boolean beaconSend = "Beacon".equals(label);
        FerriteClient.CommandCallback done = (status, output) ->
                ui.post(() -> {
                    String out = output == null ? "" : output.trim();
                    if (status == FerriteLink.STATUS_OK) {
                        // Radio accepted/queued it: Resend off.
                        m.resend.markSent();
                        m.failReason = "";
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
                        m.resend.markNotSent();
                        ackTracker.fail(m.ackEntry, m.failReason);
                        btConsole(out);
                        if (beaconSend && beacon != null) beacon.stop();
                    } else if (out.startsWith("No answer")) {
                        // Ambiguous: the radio may have queued
                        // it before the link went quiet. No
                        // Resend offer — resending could
                        // duplicate a message already on air.
                        m.status = out;
                        m.failReason = out;
                        m.resend.markSent();
                        ackTracker.fail(m.ackEntry, m.failReason);
                        btConsole("JL1 " + label + " refused ("
                                + FerriteLink.statusName(status) + "): "
                                + out);
                        if (beaconSend && beacon != null) beacon.stop();
                    } else {
                        // "Not sent — …" client texts and genuine
                        // radio refusals: never accepted, so
                        // Resend is safe and offered on the row.
                        boolean friendly = out.startsWith("Not sent")
                                || out.startsWith("not sent");
                        m.status = friendly ? out
                                : "not sent — radio refused: " + out;
                        m.failReason = m.status;
                        m.resend.markNotSent();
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
                    if (completion != null) {
                        completion.onDone(
                                status == FerriteLink.STATUS_OK);
                    }
                });
        switch (route) {
            case BT_DIRECTED: ferrite.jl1Send(dst, text, done); break;
            case BT_QUICK: ferrite.jl1Quick(quickIndex + 1, done); break;
            default: ferrite.jl1Cq(text, done); break;
        }
    }

    /**
     * Split composer message via Monkey Talkie (v0.2.38):
     * every part gets its row up front, in order, marked
     * waiting; the sequencer offers one part at a time and
     * the next part only goes to the radio after the
     * previous one was accepted. BUSY answers retry
     * automatically inside FerriteClient, so no part should
     * ever need a manual Resend just because the radio was
     * still transmitting the part before it.
     */
    private void sendSplitViaMonkey(java.util.List<String> parts,
                                    String dst) {
        SendRouter.Route route = SendRouter.route(
                BROADCAST.equals(dst)
                        ? SendRouter.Entry.CHAT_BROADCAST
                        : SendRouter.Entry.CHAT_DIRECTED, true);
        SplitChain chain = new SplitChain(parts, dst, route);
        for (int i = 0; i < parts.size(); i++) {
            Msg m = new Msg();
            m.from = effectiveIdentity();
            m.dst = dst;
            m.mine = true;
            m.viaBt = true;
            m.encrypted = radioStatus != null
                    && radioStatus.encKnown && radioStatus.encOn;
            m.at = System.currentTimeMillis();
            m.text = parts.get(i);
            m.rawText = parts.get(i);
            m.splitChain = chain;
            m.splitIndex = i;
            m.splitCount = parts.size();
            m.status = "part " + (i + 1) + "/" + parts.size()
                    + " · waiting — sends automatically in order";
            // Persisted as not-sent so a restart mid-chain
            // restores a Resend per remaining part; live, the
            // WAITING state keeps the button off this row.
            m.failReason = "not sent — waiting for part "
                    + (i + 1) + "/" + parts.size();
            m.resend.markWaiting();
            chain.msgs.add(m);
            addOwnMessage(dst, m);
        }
        if (currentTab == 0) refreshChat();
        offerSplitPart(chain);
    }

    /** Offer the chain's current part to the radio. */
    private void offerSplitPart(SplitChain chain) {
        int index = chain.sequencer.offerNext();
        if (index < 0) return;
        Msg m = chain.msgs.get(index);
        m.at = System.currentTimeMillis();
        m.failReason = "";
        if (chain.route == SendRouter.Route.BT_DIRECTED) {
            m.ackEntry = ackTracker.register(chain.dst,
                    chain.parts.get(index), -1, m.at, m);
        }
        executeBtSend(m, chain.route, chain.parts.get(index),
                -1, "JL1", accepted -> {
                    SplitSendSequencer.Action action =
                            chain.sequencer.onOutcome(index,
                                    accepted
                                            ? SplitSendSequencer
                                                    .Outcome.ACCEPTED
                                            : SplitSendSequencer
                                                    .Outcome.DEFINITIVE);
                    if (action == SplitSendSequencer.Action.OFFER) {
                        paceThenOfferSplitPart(chain, index);
                    } else if (action
                            == SplitSendSequencer.Action.DONE) {
                        setStatus("Sent as " + chain.parts.size()
                                + " messages via Monkey Talkie");
                    } else if (action
                            == SplitSendSequencer.Action.STOP) {
                        // Parts behind the failed one stay
                        // waiting; Resending the failed part
                        // continues the chain automatically.
                        for (int i = index + 1;
                                i < chain.msgs.size(); i++) {
                            Msg waiting = chain.msgs.get(i);
                            waiting.status = "part " + (i + 1)
                                    + "/" + chain.parts.size()
                                    + " · waiting — Resend part "
                                    + (index + 1)
                                    + " to continue";
                            syncMessage(waiting);
                        }
                        if (currentTab == 0) refreshChat();
                    }
                });
        if (chain.sequencer.isAwaiting()) {
            // Still in flight (a synchronous refusal already
            // wrote its own status + Resend state above).
            m.status = "part " + (index + 1) + "/"
                    + chain.parts.size()
                    + " · waiting for radio"
                    + " — sends automatically";
            syncMessage(m);
            if (currentTab == 0) refreshChat();
        }
    }

    /**
     * Pace the next split part on the previous part's
     * estimated airtime (v0.2.39): radio acceptance means
     * queued, not transmitted — offering the next part
     * immediately ran into the radio still sending part 1
     * (TX + ACK cycle + repeater relay) and, when the
     * busy/bad-frame budgets ran out, a manual Resend.
     * The waiting part shows "waiting for radio — sends
     * automatically" and carries no Resend; busy parking
     * in FerriteClient is the safety net behind the pace.
     */
    private void paceThenOfferSplitPart(SplitChain chain,
                                        int acceptedIndex) {
        int next = chain.sequencer.current();
        if (next < 0 || next >= chain.msgs.size()) {
            offerSplitPart(chain);
            return;
        }
        Msg waiting = chain.msgs.get(next);
        waiting.status = "part " + (next + 1) + "/"
                + chain.parts.size()
                + " · waiting for radio"
                + " — sends automatically";
        syncMessage(waiting);
        if (currentTab == 0) refreshChat();
        int prevBytes = chain.parts.get(acceptedIndex)
                .getBytes(java.nio.charset.StandardCharsets
                        .UTF_8).length;
        ui.postDelayed(() -> offerSplitPart(chain),
                SendRouter.splitPartPaceMs(prevBytes));
    }

    /**
     * Resend tap on a not-sent own message (v0.2.37): same
     * row, same destination/text (split parts resend
     * individually), same route as a fresh send. Only ever
     * from the user's tap — auto-reconnect never transmits.
     */
    private void resendNotSent(Msg m) {
        if (m == null || !m.resend.beginResend(m.mine,
                m.rawText != null && !m.rawText.isEmpty())) {
            return;
        }
        if (connectionMode != 1) {
            // Sent via BT originally; in Audio mode the words
            // go acoustically through the normal send path.
            m.resend.resendFailed();
            resendMessage(m);
            return;
        }
        m.at = System.currentTimeMillis();
        if (!BROADCAST.equals(m.dst) && m.quickIndex < 0) {
            m.ackEntry = ackTracker.register(m.dst, m.rawText,
                    -1, m.at, m);
        }
        SendRouter.Route route = m.quickIndex >= 0
                ? SendRouter.Route.BT_QUICK
                : BROADCAST.equals(m.dst)
                        ? SendRouter.Route.BT_CQ
                        : SendRouter.Route.BT_DIRECTED;
        setStatus("Resending to "
                + (BROADCAST.equals(m.dst) ? "Channel" : m.dst)
                + "…");
        // Split chain (v0.2.38): Resending the failed part
        // resumes the chain — once the radio accepts it,
        // the waiting parts follow automatically in order.
        final SplitChain chain = m.splitChain;
        final boolean chainRetry = chain != null
                && chain.sequencer.beginManualRetry(m.splitIndex);
        executeBtSend(m, route, m.rawText, m.quickIndex, "JL1",
                chainRetry ? accepted -> {
                    SplitSendSequencer.Action action =
                            chain.sequencer.onOutcome(m.splitIndex,
                                    accepted
                                            ? SplitSendSequencer
                                                    .Outcome.ACCEPTED
                                            : SplitSendSequencer
                                                    .Outcome.DEFINITIVE);
                    if (action == SplitSendSequencer.Action.OFFER) {
                        paceThenOfferSplitPart(chain,
                                m.splitIndex);
                    } else if (action
                            == SplitSendSequencer.Action.DONE) {
                        setStatus("Sent as " + chain.parts.size()
                                + " messages via Monkey Talkie");
                    }
                } : null);
        // executeBtSend marks NOT_SENT again when still
        // disconnected/refused, SENT when the radio queues.
        if (m.resend.state() == ResendState.State.RESENDING
                && !bt.isReady()) {
            m.resend.resendFailed();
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
        @Override public void onSendQueue(int waiting, int inFlight) {
            ui.post(() -> {
                if (waiting > 0) {
                    setStatus("JL1 via Monkey Talkie · queued ("
                            + waiting + " waiting)");
                }
            });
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
                if (!btAddress.isEmpty()
                        && !btAddress.equals(btReadyAddress)) {
                    btReadyAddress = btAddress;
                    prefs.edit().putString("btReadyAddress",
                            btReadyAddress).apply();
                }
                persistLogSeq(ferrite.lastDeliveredSeq());
                // Seen-before-disconnect/restart seqs go out
                // now (lowest priority, caps bit 64 only).
                readSyncFailures = 0;
                scheduleReadSyncFlush();
                // Not reset(): a session that dies seconds later
                // (radio resetting during a key-set) must keep
                // climbing the backoff ladder, not reconnect
                // every 2 s. Only a stable session resets it
                // (ReconnectBackoff.noteDisconnected).
                reconnectBackoff.noteReady(
                        System.currentTimeMillis());
                cancelReconnect();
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
                if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
                if (currentTab == TAB_BBS) showTab(TAB_BBS);
                probeBtScope();
            });
        }
        @Override public void onScopeEvent(
                FerriteLink.ScopeEvent event) {
            ui.post(() -> handleBtScopeEvent(event));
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
        @Override public void onHelloFailed() {
            ui.post(() -> {
                // HELLO unanswered for every bounded attempt
                // (e.g. radio still rebooting after a key-set
                // reset): drop the half-open transport and
                // reconnect ONCE via the backoff ladder, which
                // keeps climbing while sessions stay unstable.
                // Never became ready = stop, as before.
                reconnectBackoff.noteDisconnected(
                        System.currentTimeMillis());
                resetBtScopeForDisconnect();
                ferrite.onTransportDown();
                bt.disconnect();
                if (autoReconnectAllowed()) {
                    scheduleReconnect();
                } else if (!btManualDisconnect) {
                    btStatusText = "Not connected — radio did "
                            + "not answer HELLO";
                    setStatus(btStatusText);
                    BtForegroundService.stop(MainActivity.this);
                }
                if (btStatusView != null) {
                    btStatusView.setText(btStatusText);
                }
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
        @Override public void onBbsFrame(byte[] frame) {
            // Raw 0xC/0xD from the radio: BBS terminal only,
            // never a chat bubble or the event-log chats.
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport != null
                        && (bbsRadioSession.pending()
                                || bbsRadioSession.connected)) {
                    bbsRadioTransport.receive(frame);
                }
            }
        }
        @Override public void onJl1Status(FerriteLink.Jl1Status status) {
            ui.post(() -> {
                radioStatus = status;
                configurePsk();
                if (radioIdentityView != null) {
                    radioIdentityView.setText(radioIdentityText());
                }
                refreshBbsRadioIdentity();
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
        @Override public void onLogRecordSeen(
                FerriteLink.LogRecord record) {
            ui.post(() -> handleLogRecordSeen(record));
        }
        @Override public void onLogCursor(long cursor) {
            // Exact persist, decrease included (radio log
            // reset): the cursor must match the radio log
            // or every reconnect re-detects the reset.
            ui.post(() -> prefs.edit()
                    .putLong("btLastLogSeq", cursor).apply());
        }
        @Override public void onLogReset(long topSeq) {
            ui.post(() -> {
                // Seqs may be reused from here: stale pending
                // seqs must never mark a different record
                // read. Local read state itself is kept.
                if (!pendingSeen.isEmpty()) {
                    pendingSeen.clear();
                    persistPendingSeen();
                }
                readSyncFailures = 0;
                btConsole("Radio log reset (next seq " + topSeq
                        + ") — pending read-sync cleared, "
                        + "local read state kept");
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
        if (!record.isPart()) {
            // Seq-dedupe (v0.2.40): the same log record
            // fetched again (catch-up overlap, cursor persist
            // race, reset window) never becomes a second
            // bubble. Keyed on seq + sender + text, not seq
            // alone: after a radio log reset a reused seq
            // carrying a different message is genuinely new,
            // and the stale seq leaves the old bubble and the
            // pending set so it cannot mark the new record
            // read by mistake.
            String key = logMessageKey(jl1);
            for (Msg known : bubblesByLogSeq(record.seq)) {
                if (bubbleMatchesLogKey(known, key)) {
                    handleLogRecordSeen(record);
                    btConsole("debug: log seq " + record.seq
                            + " already shown — deduped");
                    return;
                }
                known.logSeqs.remove(
                        Long.valueOf(record.seq));
                syncMessage(known);
                if (pendingSeen.remove(record.seq)) {
                    persistPendingSeen();
                }
                btConsole("debug: log seq " + record.seq
                        + " reused for a different message "
                        + "(radio log reset?) — showing as new");
            }
        }
        if (record.isPart()) {
            if (btDupLongHeads.contains(jl1.from + "/" + record.id)) {
                // Continuation of a retransmitted long message:
                // already shown once, do not append it again.
                return;
            }
            Msg head = btLongMessages.get(jl1.from + "/" + record.id);
            if (head != null) {
                // Part records belong to the head bubble for
                // read-sync (head seq + part seqs).
                attachLogSeq(head, record.seq);
                head.text = head.text + jl1.text;
                // The completed text may only now reveal a
                // relay annotation / match the original
                // (v0.2.38): merge instead of leaving a
                // duplicate row with raw "[via …]" text.
                if (!mergeCompletedLongRelay(head)) {
                    syncMessage(head);
                    if (currentTab == 0) refreshChat();
                }
                return;
            }
            // Head never seen (app started mid-message): fall through
            // and show the fragment rather than dropping it.
        }
        // Radio-side decryption (v0.2.21): decrypted text
        // arrives as before; an undecryptable message arrives
        // as the locked placeholder text from the radio. Show
        // it as a locked bubble, never as gibberish.
        boolean btEncrypted = jl1.text.contains("🔒")
                || jl1.text.contains("Encrypted message");
        boolean btDecrypted = btEncrypted
                && !jl1.text.contains("Encrypted message");
        String btText = btEncrypted && !jl1.text.contains("🔒")
                ? "🔒 " + jl1.text : jl1.text;
        // Read-sync context for addIncoming: this record's
        // seq and radio unread flag decide badge vs seen.
        btIncomingSeq = record.seq;
        btIncomingRadioUnreadKnown = true;
        btIncomingRadioUnread = record.isUnread();
        Incoming in;
        try {
            in = addIncoming(jl1.from, jl1.dst, jl1.broadcast,
                    btText, null, null, false, -1,
                    btEncrypted, btDecrypted, "", null, "");
        } finally {
            btIncomingSeq = -1;
            btIncomingRadioUnreadKnown = false;
            btIncomingRadioUnread = false;
        }
        if (record.isLongHead()) {
            if (in.duplicate) {
                btDupLongHeads.add(jl1.from + "/" + record.id);
                while (btDupLongHeads.size() > 64) {
                    java.util.Iterator<String> it =
                            btDupLongHeads.iterator();
                    it.next();
                    it.remove();
                }
            } else {
                btLongMessages.put(jl1.from + "/" + record.id, in.msg);
            }
        }
        // Sound for received messages, never for ACKs or our own
        // callsign. The 2.5 s throttle in playRxSound makes a
        // catch-up batch (live == false) beep at most once; seed
        // history is never delivered, so it never beeps.
        if (!in.duplicate
                && (in.msg == null || !in.msg.mine)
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
                        if (m.relayCount > 0) {
                            station.viaRelay = true;
                            station.lastVia = m.relayVia;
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
        m.encrypted = (r.status != null && r.status.contains("🔒"))
                || Jl1Crypto.PLACEHOLDER.equals(r.text);
        m.unread = r.unread;
        m.logSeqs.addAll(r.logSeqList());
        // A restored read message was seen (app or radio):
        // a stale radio flag must never resurrect it.
        m.locallySeen = !r.unread && !r.mine;
        m.at = r.at;
        m.msgId = r.msgId;
        m.repeatCount = r.repeatCount;
        m.relayCount = r.relayCount;
        m.relayVia = r.relayVia;
        m.relayDetail = r.relayDetail;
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
        // Not-sent survives restart via the stored failure
        // reason, so Resend is still on the row (v0.2.37).
        m.resend.restore(m.failReason,
                m.ackEntry != null
                        && m.ackEntry.state
                                == AckTracker.State.ACKED);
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
        r.relayCount = Math.max(0, m.relayCount);
        r.relayVia = m.relayVia == null ? "" : m.relayVia;
        r.relayDetail = m.relayDetail == null ? "" : m.relayDetail;
        r.setLogSeqs(m.logSeqs);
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
        // The operator really sees this chat now (foreground
        // + Chats tab at every call site): unread clears
        // here and the log seqs queue for read-sync, so the
        // radio lamp goes out too. BLE delivery alone never
        // reaches this — only opening/foregrounding does.
        java.util.List<MessageHistory.Record> changed =
                history.markReadCollect(key);
        if (!changed.isEmpty()) {
            for (MessageHistory.Record r : changed) {
                Msg m = bubbleByHistoryId(r.id);
                if (m != null) {
                    m.unread = false;
                    m.locallySeen = true;
                }
                pendingSeen.addAll(r.logSeqList());
            }
            persistHistory();
            persistPendingSeen();
            scheduleReadSyncFlush();
        }
        syncUnread();
    }

    // ------------------------------------------------- read-sync
    // Seen in the app -> READ_SYNC to the radio (caps bit
    // 64); read on the radio -> LOG_UNREAD flag clears the
    // badge here. Pending seqs, history unread flags and
    // the log cursor all persist, so both restarts
    // reconcile without resurrecting or losing unread.
    // Old firmware: nothing is sent, no error shown, read
    // state stays local exactly as before.

    private void persistPendingSeen() {
        prefs.edit().putString("btPendingSeenSeqs",
                pendingSeen.encode()).apply();
    }

    /** Coalesced flush: a catch-up batch seen at once goes
     *  out as full batches, not one request per message. */
    private void scheduleReadSyncFlush() {
        if (readSyncFlushScheduled) return;
        readSyncFlushScheduled = true;
        ui.postDelayed(() -> {
            readSyncFlushScheduled = false;
            flushReadSync();
        }, 300);
    }

    private void flushReadSync() {
        if (readSyncInFlight || pendingSeen.isEmpty()
                || ferrite == null || !ferrite.isReady()
                || !ferrite.hasReadSync()
                || ferrite.hello() == null) {
            return;
        }
        long[] batch = ReadSync.nextBatch(pendingSeen,
                ferrite.hello().caps);
        if (batch.length == 0) return;
        readSyncInFlight = true;
        java.util.List<Long> sent = new ArrayList<>();
        for (long seq : batch) sent.add(seq);
        ferrite.jl1ReadSync(batch, (status, answer) ->
                ui.post(() -> {
                    readSyncInFlight = false;
                    if (status == FerriteLink.STATUS_OK) {
                        // Confirmed: these seqs are read on
                        // the radio (unknown/already-read
                        // seqs are no-ops there, also done).
                        pendingSeen.removeAll(sent);
                        persistPendingSeen();
                        readSyncFailures = 0;
                        if (!pendingSeen.isEmpty()) {
                            scheduleReadSyncFlush();
                        }
                    } else if (status
                            == FerriteLink.STATUS_REFUSED
                            && (ferrite == null
                                    || !ferrite.hasReadSync())) {
                        // Old firmware: keep pending silently,
                        // local behaviour unchanged.
                    } else {
                        // Busy/timeout/drop: seqs stay pending,
                        // bounded retry, never a storm and
                        // never a UI error. A reconnect flushes
                        // again via onReady.
                        readSyncFailures++;
                        if (readSyncFailures <= 5) {
                            ui.postDelayed(
                                    this::scheduleReadSyncFlush,
                                    30_000);
                        }
                    }
                }));
    }

    /** Bubbles carrying this log seq (usually zero or one;
     *  seq reuse after a radio reset can make it two). */
    private java.util.List<Msg> bubblesByLogSeq(long seq) {
        java.util.List<Msg> out = new ArrayList<>();
        for (Msg m : allMessages) {
            if (m.logSeqs.contains(seq)) out.add(m);
        }
        return out;
    }

    /**
     * Identity key of a log message: RP/via repeats key on
     * the origin + inner text, like the bubble they merge
     * into; everything else on sender + text.
     */
    private static String logMessageKey(FerriteLink.Jl1Log jl1) {
        RpRepeat.Parsed rp = RpRepeat.parse(jl1.text, jl1.from);
        if (rp != null) {
            return ReadSync.messageKey(rp.origin, rp.text);
        }
        RpRepeat.Parsed via =
                RpRepeat.parseVia(jl1.text, jl1.from);
        if (via != null) {
            return ReadSync.messageKey(via.origin, via.text);
        }
        return ReadSync.messageKey(jl1.from, jl1.text);
    }

    private static boolean bubbleMatchesLogKey(Msg m,
                                               String key) {
        if (ReadSync.keysMatch(
                ReadSync.messageKey(m.from, m.text), key)) {
            return true;
        }
        return m.rawText != null && !m.rawText.isEmpty()
                && ReadSync.keysMatch(ReadSync.messageKey(
                        m.from, m.rawText), key);
    }

    /**
     * Attach a log seq to an existing bubble (duplicate,
     * relay copy, continuation part). A bubble already seen
     * queues the new seq for read-sync at once, so the
     * radio lamp does not come back for the copy.
     */
    private void attachLogSeq(Msg m, long seq) {
        if (m == null || seq < 0 || m.mine) return;
        if (m.logSeqs.contains(seq)) return;
        m.logSeqs.add(seq);
        // This copy was already read on the radio: the
        // badge follows, same rule as reverse sync.
        if (btIncomingRadioUnreadKnown
                && ReadSync.clearUnreadFromRadioFlag(m.unread,
                        m.locallySeen, btIncomingRadioUnread)) {
            m.unread = false;
            m.locallySeen = true;
            MessageHistory.Record r = history.byId(m.historyId);
            if (r != null) r.unread = false;
            persistHistory();
            syncUnread();
        }
        syncMessage(m);
        if (!m.unread) {
            m.locallySeen = true;
            if (pendingSeen.add(seq)) {
                persistPendingSeen();
                scheduleReadSyncFlush();
            }
        }
    }

    /**
     * Reverse sync: a known record came back with its
     * unread flag (seed/catch-up/poll/duplicate push). Read
     * on the radio clears the badge; locally seen wins over
     * a still-set flag (never resurrect). Part records are
     * skipped: the head record's flag is authoritative.
     */
    private void handleLogRecordSeen(
            FerriteLink.LogRecord record) {
        if (record.isPart()) return;
        FerriteLink.Jl1Log jl1 =
                FerriteLink.parseJl1Log(record);
        if (jl1 == null || jl1.ack) return;
        String key = logMessageKey(jl1);
        for (Msg m : bubblesByLogSeq(record.seq)) {
            if (!bubbleMatchesLogKey(m, key)) {
                // Seq reused for another message: this flag
                // says nothing about the old bubble.
                continue;
            }
            if (ReadSync.clearUnreadFromRadioFlag(m.unread,
                    m.locallySeen, record.isUnread())) {
                m.unread = false;
                m.locallySeen = true;
                MessageHistory.Record r =
                        history.byId(m.historyId);
                if (r != null) r.unread = false;
                persistHistory();
                syncUnread();
                if (currentTab == 0) refreshChat();
                btConsole("Read on radio: " + jl1.from
                        + " (badge cleared)");
            }
        }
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
                    if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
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
        // Own send always lands in view (scroll policy) —
        // but only in the chat it belongs to, never as a
        // yank in an unrelated chat being read.
        if (dst.equals(currentChat)
                || UnreadChats.ALL.equals(currentChat)) {
            chatForceScrollBottom = true;
        }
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
                    + "💬 Chat");
        }
        for (Map.Entry<String, Button> e : chatPickerButtons.entrySet()) {
            e.getValue().setText(chatChipLabel(e.getKey()));
        }
        // Quiet count on the persistent notification (no sound).
        BtForegroundService.updateUnread(this, unread.total());
    }

    /**
     * Monkey avatar drawable for a sender identity: assigned
     * at random the first time the station is seen (unused
     * monkeys first), then fixed for that full identity —
     * SSID included, so the home station and its handheld
     * are different faces — and persisted immediately so a
     * restart keeps every monkey where it was.
     */
    private int avatarResId(String identity) {
        String id = identity == null ? "" : identity.trim();
        if (id.isEmpty()) id = effectiveIdentity();
        if (id.isEmpty()) id = callsign;
        boolean known = avatars.contains(id);
        int index = avatars.avatarFor(id);
        if (!known && avatars.contains(id)) {
            prefs.edit().putString("avatarMap",
                    avatars.encode()).apply();
        }
        switch (index) {
            case 0: return R.drawable.aap_avatar_00;
            case 1: return R.drawable.aap_avatar_01;
            case 2: return R.drawable.aap_avatar_02;
            case 3: return R.drawable.aap_avatar_03;
            case 4: return R.drawable.aap_avatar_04;
            case 5: return R.drawable.aap_avatar_05;
            case 6: return R.drawable.aap_avatar_06;
            case 7: return R.drawable.aap_avatar_07;
            case 8: return R.drawable.aap_avatar_08;
            case 9: return R.drawable.aap_avatar_09;
            case 10: return R.drawable.aap_avatar_10;
            case 11: return R.drawable.aap_avatar_11;
            case 12: return R.drawable.aap_avatar_12;
            case 13: return R.drawable.aap_avatar_13;
            case 14: return R.drawable.aap_avatar_14;
            case 15: return R.drawable.aap_avatar_15;
            case 16: return R.drawable.aap_avatar_16;
            case 17: return R.drawable.aap_avatar_17;
            case 18: return R.drawable.aap_avatar_18;
            case 19: return R.drawable.aap_avatar_19;
            case 20: return R.drawable.aap_avatar_20;
            case 21: return R.drawable.aap_avatar_21;
            case 22: return R.drawable.aap_avatar_22;
            case 23: return R.drawable.aap_avatar_23;
            case 24: return R.drawable.aap_avatar_24;
            case 25: return R.drawable.aap_avatar_25;
            case 26: return R.drawable.aap_avatar_26;
            case 27: return R.drawable.aap_avatar_27;
            case 28: return R.drawable.aap_avatar_28;
            case 29: return R.drawable.aap_avatar_29;
            case 30: return R.drawable.aap_avatar_30;
            case 31: return R.drawable.aap_avatar_31;
            case 32: return R.drawable.aap_avatar_32;
            case 33: return R.drawable.aap_avatar_33;
            case 34: return R.drawable.aap_avatar_34;
            case 35: return R.drawable.aap_avatar_35;
            case 36: return R.drawable.aap_avatar_36;
            case 37: return R.drawable.aap_avatar_37;
            case 38: return R.drawable.aap_avatar_38;
            default: return R.drawable.aap_avatar_39;
        }
    }

    /** Stable sender-name colour on the cream chat surface. */
    private static int nameColor(String identity) {
        String id = AvatarAssigner.key(identity);
        int hash = 0;
        for (int i = 0; i < id.length(); i++) {
            hash = hash * 31 + id.charAt(i);
        }
        return NAME_COLORS[(hash & 0x7fffffff)
                % NAME_COLORS.length];
    }

    /** Open a chat (or All messages) and clear its unread badge. */
    private void openChat(String key) {
        currentChat = key;
        markChatRead(key);
        showTab(0);
    }


    // ------------------------------------------------- relay / RP ↻
    // A repeated message (ext-trailer relay copy, or legacy
    // "RP -- ORIGIN: text") never becomes a second bubble and
    // never rings unread/sound again: the existing bubble —
    // own sent or received original — gains ↻ + count + who
    // repeated it, with hop/path detail behind the tap.

    /** Mark one bubble as repeated once more (v0.2.25). */
    private void noteRepeatOnBubble(Msg m, String via,
                                    String detail) {
        noteRepeatOnBubble(m, via, detail, true);
    }

    /**
     * Mark a repeat on the original bubble. The same repeat
     * heard again (retransmission of the RP/via frame, or
     * RP text that also carried a trailer) must not inflate
     * ↻ (v0.2.37 audit): identical via+detail signature as
     * the last counted repeat updates detail only. A
     * different repeater still counts.
     */
    private void noteRepeatOnBubble(Msg m, String via,
                                    String detail,
                                    boolean countIt) {
        if (m == null) return;
        String sig = (via == null ? "" : via.trim()
                .toUpperCase(Locale.US)) + "|"
                + (detail == null ? "" : detail.trim());
        if (countIt && !(m.relayCount > 0
                && sig.equals(m.lastRelaySig))) {
            m.relayCount++;
            m.lastRelaySig = sig;
        }
        if (via != null && !via.trim().isEmpty()) {
            String id = via.trim().toUpperCase(Locale.US);
            boolean known = false;
            for (String part : m.relayVia.split(",")) {
                if (part.trim().equals(id)) known = true;
            }
            if (!known) {
                m.relayVia = m.relayVia.isEmpty()
                        ? id : m.relayVia + ", " + id;
            }
        }
        if (detail != null && !detail.trim().isEmpty()) {
            m.relayDetail = detail.trim();
        }
        syncMessage(m);
    }

    /** "↻ ×2 via 19XX01" bubble sub-line, or "" when none. */
    private static String relayLabel(Msg m) {
        if (m == null || m.relayCount <= 0) return "";
        StringBuilder sb = new StringBuilder("↻");
        if (m.relayCount > 1) sb.append(" ×").append(m.relayCount);
        if (m.relayVia != null && !m.relayVia.isEmpty()) {
            sb.append(" via ").append(m.relayVia);
        }
        return sb.toString();
    }

    /**
     * The bubble a legacy RP repeat belongs to: newest match
     * on origin + normalised text, own sent messages included
     * (their raw typed text counts too). Null when the
     * original was never heard here.
     */
    private Msg findRepeatOriginal(RpRepeat.Parsed rp) {
        return findRepeatOriginalWindow(rp,
                System.currentTimeMillis(), -1);
    }

    /**
     * Repeat/echo original (v0.2.37 audit): pure finder in
     * RpRepeat — exact msgId first (with origin/dst/text
     * agreement), then newest origin+text+dst inside the
     * same 30-minute window for legacy RP, via annotation
     * and trailer alike. A repeat older than the window is
     * a new message, never a merge into days-old history.
     */
    private Msg findRepeatOriginalWindow(RpRepeat.Parsed rp,
                                         long now, int msgId) {
        return findRepeatOriginalWindow(rp, now, msgId, null);
    }

    private Msg findRepeatOriginalWindow(RpRepeat.Parsed rp,
                                         long now, int msgId,
                                         Msg exclude) {
        java.util.List<RpRepeat.Candidate> candidates =
                new ArrayList<>(allMessages.size());
        int excludeIndex = -1;
        for (Msg m : allMessages) {
            if (m == exclude) excludeIndex = candidates.size();
            candidates.add(new RpRepeat.Candidate(m.from,
                    m.dst, m.text, m.rawText, m.msgId, m.at));
        }
        int index = RpRepeat.findIndex(candidates, rp, now,
                msgId, excludeIndex);
        return index >= 0 ? allMessages.get(index) : null;
    }

    /**
     * A long BT log message just completed (head + part
     * records): only now does its full text exist, including
     * a trailing "[via CALL h1]" relay annotation that sat
     * in the continuation part. The head alone could not
     * match the original (truncated text, no annotation), so
     * it became its own row and the part was appended raw —
     * field 2026-12-28: own split part came back via the
     * repeater as a separate row "text GRID [via PD1XYZ h1]"
     * instead of ↻ on the original. Re-run the relay/echo
     * merge on the completed text: merge into the original
     * and remove the head row, or — original never heard —
     * strip the annotation and mark this row ↻. Returns
     * true when the head row was removed/merged.
     */
    private boolean mergeCompletedLongRelay(Msg head) {
        if (head == null || head.text == null) return false;
        long now = System.currentTimeMillis();
        RpRepeat.Parsed viaAnn =
                RpRepeat.parseVia(head.text, head.from);
        RpRepeat.Parsed rp = viaAnn == null
                ? RpRepeat.parse(head.text, head.from) : null;
        RpRepeat.Parsed parsed = viaAnn != null ? viaAnn : rp;
        if (parsed == null) {
            // Plain own echo in long form (grid suffix, no
            // annotation): collapse into the own original.
            if (!ChatRouting.sameStation(head.from,
                    effectiveIdentity())) {
                return false;
            }
            parsed = new RpRepeat.Parsed();
            parsed.origin = ChatRouting.stationKey(head.from);
            parsed.dst = head.dst == null ? "" : head.dst;
            parsed.text = head.text;
            Msg original = findRepeatOriginalWindow(parsed,
                    now, -1, head);
            if (original == null || !original.mine) return false;
            history.delete(head.historyId);
            removeBubble(head);
            syncUnread();
            persistHistory();
            if (currentTab == 0) refreshChat();
            return true;
        }
        Msg original = findRepeatOriginalWindow(parsed, now,
                -1, head);
        String via = viaAnn != null ? viaAnn.viaLabel()
                : parsed.via;
        if (original != null) {
            noteRepeatOnBubble(original, via,
                    "Repeated by " + parsed.via
                            + (parsed.hop > 0
                                    ? " (hop " + parsed.hop + ")"
                                    : "")
                            + ", origin " + parsed.origin);
            noteStationRelayed(parsed.origin, parsed.via,
                    heardGrid(parsed.text, ""));
            // The head row goes, its log seqs move to the
            // original: read-sync and seq-dedupe keep working
            // on the merged bubble, no unread confusion.
            for (Long seq : new ArrayList<>(head.logSeqs)) {
                attachLogSeq(original, seq);
            }
            history.delete(head.historyId);
            removeBubble(head);
            syncUnread();
            persistHistory();
            if (currentTab == 0) refreshChat();
            return true;
        }
        // Original never heard here: this row is the message,
        // attributed to the origin, annotation stripped,
        // marked ↻ via the repeater.
        head.from = parsed.origin;
        head.text = parsed.text;
        if (!parsed.dst.isEmpty()) head.dst = parsed.dst;
        head.mine = ChatRouting.sameStation(head.from,
                effectiveIdentity());
        noteRepeatOnBubble(head, via,
                "Repeated by " + parsed.via
                        + (parsed.hop > 0
                                ? " (hop " + parsed.hop + ")"
                                : "")
                        + ", origin " + parsed.origin
                        + "; original not heard here");
        noteStationRelayed(parsed.origin, parsed.via,
                heardGrid(parsed.text, ""));
        syncMessage(head);
        if (currentTab == 0) refreshChat();
        return false;
    }

    /**
     * Ext-trailer relay copy heard (Jl1Protocol onRepeat):
     * find the shown/own bubble by origin + destination +
     * message id and mark it ↻. No match (original missed,
     * history pruned) is a status note only — the relay copy
     * itself still arrives as a normal message through
     * onChatRelay when it is the first copy.
     */
    private void noteRelayRepeat(String from, String dst,
                                 int msgId,
                                 Jl1Ext.Trailer relay,
                                 Double snr) {
        // Originator rule: last-heard updates on the
        // originator (↻ via marking, no SNR overwrite); the
        // repeater gets no station/chat entry from a repeat.
        String originator = relay != null
                && !relay.origin.isEmpty() ? relay.origin : from;
        noteStationRelayed(originator,
                relay == null ? "" : relay.lastRelay, "");
        Msg found = null;
        for (int i = allMessages.size() - 1; i >= 0; i--) {
            Msg m = allMessages.get(i);
            if (m.msgId == msgId && msgId > 0
                    && ChatRouting.sameStation(m.from, from)
                    && (dst == null || BROADCAST.equals(dst)
                            || BROADCAST.equals(m.dst)
                            || Jl1Protocol.identityMatches(
                                    m.dst, dst))) {
                found = m;
                break;
            }
        }
        if (found == null) {
            btConsole("↻ relay copy of " + from + " msg "
                    + msgId + " heard (original not in chats)");
            return;
        }
        noteRepeatOnBubble(found,
                relay == null ? "" : relay.lastRelay,
                relayDetailWithSnr(
                        relay == null ? "" : relay.detail(),
                        snr));
        setStatus("↻ " + from + " repeated"
                + (relay != null && !relay.lastRelay.isEmpty()
                        ? " via " + relay.lastRelay : ""));
        if (currentTab == 0) refreshChat();
    }

    private Incoming addIncoming(String from, String dst, boolean broadcast,
                                 String text, Double snr) {
        return addIncoming(from, dst, broadcast, text, snr, null,
                false, -1, false, false, "", null, "");
    }

    /** Relay detail + the repeat copy's own RF SNR. */
    private static String relayDetailWithSnr(String detail,
                                             Double snr) {
        String d = detail == null ? "" : detail.trim();
        if (snr == null) return d;
        String snrText = "Repeat SNR " + String.format(
                Locale.US, "%.0f", snr) + " dB (repeater path)";
        return d.isEmpty() ? snrText : d + "\n" + snrText;
    }

    /** Originator grid from message/prefix text, or "". */
    private static String heardGrid(String text, String prefix) {
        Distance.Parsed heard = Distance.parse(text);
        if (heard == null && prefix != null
                && !prefix.isEmpty()) {
            heard = Distance.parse(prefix.trim());
        }
        return heard == null ? "" : heard.grid;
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
                                 int msgId, boolean encrypted,
                                 boolean decrypted, String prefix,
                                 Jl1Ext.Trailer relay,
                                 String relayVia) {
        long now = System.currentTimeMillis();
        // Legacy RP repeat (v0.2.25): "RP -- ORIGIN: text" from
        // a repeater. Match the original bubble (own sent or
        // received) on origin + normalised text and mark it ↻
        // instead of a duplicate bubble/unread/sound. Only a
        // repeat whose original was never heard becomes a
        // bubble, attributed to the origin and marked ↻.
        RpRepeat.Parsed rp = ack ? null
                : RpRepeat.parse(text, from);
        if (rp != null) {
            Msg original = findRepeatOriginal(rp);
            if (original != null) {
                noteRepeatOnBubble(original, rp.via,
                        relayDetailWithSnr(
                                "Repeated by " + rp.via
                                        + " (legacy RP, origin "
                                        + rp.origin + ")",
                                snr));
                // Originator rule: last-heard/PSK plot the
                // originator with its own grid; the repeater
                // (rp.via) gets no station entry from a repeat
                // and the repeat SNR does not overwrite the
                // originator's direct SNR.
                noteStationRelayed(rp.origin, rp.via,
                        heardGrid(rp.text, prefix));
                attachLogSeq(original, btIncomingSeq);
                Incoming in = new Incoming();
                in.msg = original;
                in.duplicate = true;
                if (currentTab == 0) refreshChat();
                return in;
            }
            // Original missed: show the repeat as the origin's
            // message (directed dst inside the RP wins), ↻ via
            // the repeater. Dedupe below then keys on the
            // origin + inner text, so further repeats collapse.
            from = rp.origin;
            if (!rp.dst.isEmpty()) {
                dst = rp.dst;
                broadcast = Jl1Protocol.isBroadcastIdentity(dst);
            }
            text = rp.text;
            msgId = -1;
            Incoming in = addIncoming(from, dst, broadcast, text,
                    snr, statusOverride, ack, msgId, encrypted,
                    decrypted, prefix, relay, rp.via);
            if (!in.duplicate && in.msg != null) {
                noteRepeatOnBubble(in.msg, rp.via,
                        relayDetailWithSnr(
                                "Repeated by " + rp.via
                                        + " (legacy RP, origin "
                                        + rp.origin
                                        + "; original not heard"
                                        + " here)",
                                snr));
            }
            return in;
        }
        // Firmware "[via CALL-1 h1]" annotation (v0.2.27): the
        // Bluetooth event log strips the ext trailer into this
        // text suffix, so no relay object arrives here. It is
        // still a repeat of the original bubble — own sent
        // included — and merges as ↻ via/hop on that bubble,
        // never as a separate left bubble (field bug
        // 2026-12-26). Only a repeat whose original was never
        // heard becomes a bubble, text annotation stripped.
        RpRepeat.Parsed viaAnn = ack ? null
                : RpRepeat.parseVia(text, from);
        if (viaAnn != null) {
            Msg original = findRepeatOriginalWindow(viaAnn, now,
                    msgId);
            if (original != null) {
                noteRepeatOnBubble(original, viaAnn.viaLabel(),
                        relayDetailWithSnr(
                                "Repeated by " + viaAnn.via
                                        + (viaAnn.hop > 0
                                                ? " (hop "
                                                        + viaAnn.hop
                                                        + ")"
                                                : "")
                                        + ", origin "
                                        + viaAnn.origin,
                                snr));
                noteStationRelayed(viaAnn.origin, viaAnn.via,
                        heardGrid(viaAnn.text, prefix));
                attachLogSeq(original, btIncomingSeq);
                Incoming in = new Incoming();
                in.msg = original;
                in.duplicate = true;
                if (currentTab == 0) refreshChat();
                return in;
            }
            Incoming in = addIncoming(from, dst, broadcast,
                    viaAnn.text, snr, statusOverride, ack, -1,
                    encrypted, decrypted, prefix, relay,
                    viaAnn.via);
            if (!in.duplicate && in.msg != null) {
                noteRepeatOnBubble(in.msg, viaAnn.viaLabel(),
                        relayDetailWithSnr(
                                "Repeated by " + viaAnn.via
                                        + (viaAnn.hop > 0
                                                ? " (hop "
                                                        + viaAnn.hop
                                                        + ")"
                                                : "")
                                        + ", origin " + viaAnn.origin
                                        + "; original not heard here",
                                snr));
            }
            return in;
        }
        // Ext-trailer relay copy (originator rule): chat
        // peer, station and PSK spot are the ORIGIN header
        // identity (the frame src a repeater preserves);
        // LAST_RELAY is relay detail only, never a station.
        boolean relayedCopy = relayVia != null
                && !relayVia.isEmpty();
        if (relay != null && relay.relayed()) {
            relayedCopy = true;
            if (relayVia == null || relayVia.isEmpty()) {
                relayVia = relay.lastRelay;
            }
            if (!relay.origin.isEmpty()) from = relay.origin;
        }
        // Relay copy / own echo merging (v0.2.27): a trailer
        // relay copy, or hearing our own station back, belongs
        // to the original bubble (own sent included — it was
        // never in the retransmission dedupe, and its text
        // differs by callsign/grid, which is why the repeat
        // used to land as a separate bubble). Merge as ↻ on
        // the original; a plain own echo just collapses.
        boolean ownEcho = ChatRouting.sameStation(from,
                effectiveIdentity());
        if (!ack && (relayedCopy || ownEcho)) {
            RpRepeat.Parsed probe = new RpRepeat.Parsed();
            probe.origin = ChatRouting.stationKey(from);
            probe.dst = dst == null ? "" : dst;
            probe.text = text;
            probe.via = relayVia == null ? "" : relayVia;
            Msg original = findRepeatOriginalWindow(probe, now,
                    msgId);
            if (original != null
                    && (original.mine || relayedCopy)) {
                if (relayedCopy) {
                    String via = relay != null
                            && !relay.lastRelay.isEmpty()
                            ? relay.lastRelay
                                    + (relay.hopCount > 0
                                            ? " h" + relay.hopCount
                                            : "")
                            : relayVia;
                    noteRepeatOnBubble(original, via,
                            relayDetailWithSnr(
                                    relay != null
                                            ? relay.detail()
                                            : "Repeated by "
                                                    + relayVia,
                                    snr));
                    noteStationRelayed(original.from,
                            relay != null
                                    && !relay.lastRelay.isEmpty()
                                    ? relay.lastRelay : relayVia,
                            heardGrid(text, prefix));
                }
                attachLogSeq(original, btIncomingSeq);
                Incoming in = new Incoming();
                in.msg = original;
                in.duplicate = true;
                if (currentTab == 0) refreshChat();
                return in;
            }
        }
        // Direct copy arriving AFTER its repeat copy
        // (v0.2.37 audit): the repeat became a bubble with
        // inner text; the direct original (callsign/grid
        // prefix and all) must merge into it, not duplicate.
        // Only bubbles already marked ↻ qualify, so a
        // genuine re-send still gets its own bubble via the
        // normal dedupe below.
        if (!ack && !relayedCopy) {
            RpRepeat.Parsed directProbe = new RpRepeat.Parsed();
            directProbe.origin = ChatRouting.stationKey(from);
            directProbe.dst = dst == null ? "" : dst;
            directProbe.text = text;
            Msg repeatBubble = findRepeatOriginalWindow(
                    directProbe, now, msgId);
            if (repeatBubble != null
                    && repeatBubble.relayCount > 0
                    && !repeatBubble.mine) {
                attachLogSeq(repeatBubble, btIncomingSeq);
                Incoming in = new Incoming();
                in.msg = repeatBubble;
                in.duplicate = true;
                noteStation(repeatBubble.from, snr,
                        heardGrid(text, prefix));
                if (currentTab == 0) refreshChat();
                return in;
            }
        }
        MessageDedupe.Result deduped =
                dedupe.note(from, dst, text, ack, msgId, now);
        String dedupeKey = MessageDedupe.key(from, dst, text, ack, msgId);
        Incoming in = new Incoming();
        if (deduped.duplicate) {
            Msg existing = dedupeBubbles.get(dedupeKey);
            if (existing != null) {
                existing.repeatCount = deduped.count;
                existing.at = now;
                if (snr != null && !relayedCopy) {
                    existing.snr = snr;
                }
                if (relay != null && relay.relayed()) {
                    // Relay copy collapsed by text dedupe (CQ /
                    // Bluetooth log): ↻ on the same bubble.
                    noteRepeatOnBubble(existing, relay.lastRelay,
                            relayDetailWithSnr(relay.detail(),
                                    snr));
                } else {
                    syncMessage(existing);
                }
                attachLogSeq(existing, btIncomingSeq);
                in.msg = existing;
                in.duplicate = true;
                // Still heard: keep the originator station
                // fresh, but no new bubble/unread/sound for a
                // retransmission. A relayed copy marks ↻ via
                // and never overwrites the direct SNR.
                if (relayedCopy) {
                    noteStationRelayed(existing.from, relayVia,
                            heardGrid(text, prefix));
                } else {
                    noteStation(existing.from, snr,
                            heardGrid(text, prefix));
                }
                if (currentTab == 0) refreshChat();
                return in;
            }
            // Bubble map lost the entry (should not happen): fall
            // through and show it rather than dropping a message.
        }
        ChatRouting.Route route = ChatRouting.route(from, dst,
                broadcast, effectiveIdentity());
        Msg m = new Msg();
        m.from = from == null || from.trim().isEmpty() ? "?"
                : ChatRouting.stationKey(from);
        m.dst = dst == null ? dst : ChatRouting.stationKey(dst);
        m.text = text;
        m.at = now;
        // A relayed first copy: the measured SNR is the
        // repeater's RF path, kept in the relay detail, not
        // shown as the originator's SNR.
        m.snr = relayedCopy ? null : snr;
        // Own station heard with no original bubble here
        // (sent from the radio itself): still our message,
        // right-hand bubble, never a stranger on the left.
        m.mine = ownEcho; m.ack = ack;
        m.encrypted = encrypted;
        if (relay != null && relay.relayed()) {
            // First copy heard arrived via a relay: show ↻ +
            // hop/relay detail on this bubble from the start.
            m.relayCount = 1;
            m.relayVia = relay.lastRelay;
            m.relayDetail = relayDetailWithSnr(
                    relay.detail(), snr);
        }
        m.status = (statusOverride != null ? statusOverride
                : route.status + (route.forMe
                        ? connectionMode == 0
                                ? " · ACK sent"
                                : " · radio ACKs automatically"
                        : ""))
                + (encrypted
                        ? decrypted ? " · 🔒 encrypted"
                                : " · 🔒 encrypted (no matching key)"
                        : "");
        m.chatKey = route.chatKey;
        m.msgId = msgId;
        m.alsoChannel = route.alsoChannel;
        chatFor(route.chatKey).add(m);
        if (route.alsoChannel) chatFor(BROADCAST).add(m);
        allMessages.add(m);
        dedupeBubbles.put(dedupeKey, m);
        // Prune oldest entries only (v0.2.37 audit): clearing
        // the whole map while MessageDedupe still remembers
        // turned the next duplicate into a new bubble.
        while (dedupeBubbles.size() > 512) {
            java.util.Iterator<String> it =
                    dedupeBubbles.keySet().iterator();
            it.next();
            it.remove();
        }
        // Seen = really seen (v0.2.40): foreground +
        // Chats tab + this chat/All/Channel open. BLE
        // delivery alone never makes a message read; a
        // record already read on the radio arrives without
        // a badge; own echo/ACK never unread.
        boolean visible = ReadSync.isVisible(activityResumed,
                currentTab == TAB_CHATS, route.chatKey,
                route.alsoChannel, currentChat);
        ReadSync.Arrival arrival = ReadSync.decideArrival(
                visible, ownEcho || ack,
                btIncomingRadioUnreadKnown,
                btIncomingRadioUnread);
        // Unread is a flag on the stored record (v0.2.17), so
        // the badge survives a restart and deletes stay exact.
        m.unread = arrival == ReadSync.Arrival.UNREAD;
        m.locallySeen = arrival == ReadSync.Arrival.SEEN_SYNC
                || arrival == ReadSync.Arrival.READ_ON_RADIO;
        if (btIncomingSeq >= 0 && !m.mine) {
            m.logSeqs.add(btIncomingSeq);
        }
        registerHistory(m);
        if (arrival == ReadSync.Arrival.SEEN_SYNC
                && btIncomingSeq >= 0 && !m.mine
                && pendingSeen.add(btIncomingSeq)) {
            persistPendingSeen();
            scheduleReadSyncFlush();
        }
        ensureChatChip(route.chatKey);
        syncUnread();
        // A grid sent with the message also places the station (and
        // feeds PSK Reporter), not just the distance label. The
        // station is auto-created: no manual adding needed.
        // Encrypted: grid/GPS sit in the readable prefix.
        // Relayed: plot the originator (m.from) with its own
        // grid; no repeater station, no SNR overwrite.
        if (relayedCopy) {
            noteStationRelayed(m.from, relayVia,
                    heardGrid(text, prefix));
        } else {
            noteStation(m.from, snr, heardGrid(text, prefix));
        }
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
        Button chip = chatChip(chatChipLabel(key), key.equals(currentChat));
        chip.setOnClickListener(v -> {
            if (StationTap.forChatChip(key, effectiveIdentity()).directed) {
                openStationChat(key);
            } else {
                openChat(key);
            }
        });
        // Same long-press-to-clear as the chips built with the
        // tab; a station that appears mid-session is no
        // second-class chip.
        chip.setOnLongClickListener(v -> {
            confirmClearChat(key);
            return true;
        });
        chatPickerButtons.put(key, chip);
        // Before the trailing "+ Station" and Clear chips, so
        // conversations stay grouped at the front of the bar.
        int at = Math.max(0, chatPickerLayout.getChildCount() - 2);
        chatPickerLayout.addView(chip, at);
        // A newly heard station announces itself: scroll its
        // chip (with the unread badge) into view instead of
        // leaving it cut off at the end of the bar.
        scrollChatChipIntoView(key);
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
        // Exact CALL-SSID, or the bare call as legacy alias
        // for my handheld identity; another SSID is not mine.
        return ChatRouting.addressedTo(dst, effectiveIdentity());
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
                && !ChatRouting.addressedTo(ackDst, me)) {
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
            m.resend.markAcked();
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
            m.resend.markAcked();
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
            m.resend.markAcked();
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

    /**
     * Direct hearing of a station (its own frame/beacon):
     * station entry per full CALL-SSID identity, direct SNR
     * and grid update, PSK spot (bare call) for this station.
     * A repeater heard this way — its own HELLO beacon, CQ or
     * chat — is a station in its own right.
     */
    private void noteStation(String identity, Double snr, String grid) {
        String key = ChatRouting.stationKey(identity);
        Station s = stations.get(key);
        if (s == null) { s = new Station(); s.identity = key; stations.put(key, s); }
        if (snr != null) s.snr = snr;
        if (grid != null && !grid.isEmpty()) s.grid = grid;
        s.viaRelay = false;
        s.lastVia = "";
        s.lastAt = System.currentTimeMillis();
        if (psk != null) {
            psk.heard(key, s.grid,
                    snr == null ? null : (int) Math.round(snr));
        }
        if (currentTab == 1) showTab(1);
    }

    /**
     * Relayed/RP hearing (originator rule): last-heard, grid
     * and the PSK spot plot the ORIGINATOR; the repeater
     * ({@code via}) gets no station entry, chat or spot from
     * a repeat, and the repeat copy's SNR (the repeater's RF
     * path) never overwrites the originator's direct SNR or
     * distance — it lives in the bubble's relay detail.
     */
    private void noteStationRelayed(String originator, String via,
                                    String grid) {
        String key = ChatRouting.stationKey(originator);
        if (key.isEmpty() || "?".equals(key)) return;
        // Own station is not a heard station (v0.2.37 audit).
        if (ChatRouting.sameStation(key, effectiveIdentity())) {
            return;
        }
        Station s = stations.get(key);
        if (s == null) { s = new Station(); s.identity = key; stations.put(key, s); }
        if (grid != null && !grid.isEmpty()) s.grid = grid;
        s.viaRelay = true;
        s.lastVia = via == null ? "" : ChatRouting.stationKey(via);
        s.lastAt = System.currentTimeMillis();
        if (psk != null) {
            // Spot = originator (bare call) with the
            // originator's grid; no SNR from the repeater path.
            psk.heard(key, s.grid, null);
        }
        if (currentTab == 1) showTab(1);
    }

    // ------------------------------------------------------------ UI shell
    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // Jungle banner header (operator mockup 2026-12-28,
        // cropped from his artwork): DX Jungle logo, wordmark
        // and the ape with headphones/microphone as the face.
        // FIT_CENTER on the banner's own near-black green, so
        // the whole logo stays visible on any screen width
        // and the letterbox blends into the header.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(HEADER_BG);
        ImageView banner = new ImageView(this);
        banner.setImageResource(R.drawable.jl1_banner);
        banner.setScaleType(ImageView.ScaleType.FIT_CENTER);
        banner.setContentDescription(
                "DX Jungle JL1 Chat — JungleLink radio chat "
                        + "by DXJungle.nl");
        header.addView(banner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(92)));
        // Dark status strip under the banner, like the
        // mockup's RX/frequency/Bluetooth bar — but only
        // real app data: state dot, the live status line
        // every setStatus() writes, and mode/frequency when
        // the radio has reported one. No invented signal
        // bars.
        LinearLayout strip = new LinearLayout(this);
        statusStrip = strip;
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(dp(14), dp(6), dp(14), dp(6));
        strip.setBackgroundColor(Color.parseColor("#101A12"));
        statusDot = text("●", 13, MUTED);
        strip.addView(statusDot);
        headerStatus = text("Starting…", 13, TEXT);
        headerStatus.setPadding(dp(8), 0, dp(8), 0);
        headerStatus.setMaxLines(1);
        headerStatus.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        strip.addView(headerStatus, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusRight = text("", 13, MUTED);
        statusRight.setTypeface(Typeface.DEFAULT_BOLD);
        statusRight.setMaxLines(1);
        statusRight.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        strip.addView(statusRight);
        // Tap the strip while disconnected (BT mode) to
        // reconnect now instead of waiting out the backoff;
        // with no remembered radio it opens Settings.
        strip.setOnClickListener(v -> {
            if (connectionMode != 1 || bt.isReady()) return;
            if (btAddress == null || btAddress.isEmpty()) {
                showTab(TAB_SETTINGS);
                return;
            }
            cancelReconnect();
            btConsole("Manual reconnect tap");
            connectMonkey(btName.isEmpty()
                    ? "Monkey Talkie" : btName, btAddress);
        });
        header.addView(strip);
        // Analogue VU strip (v0.2.37, Audio mode only): RX
        // and TX bars with the real levels, green normal,
        // yellow towards too loud, red at clipping. Tapping
        // the strip opens the full scope+waterfall overlay;
        // the old permanent 150dp scope panel is gone, so
        // the chat gets that space back. In Monkey Talkie
        // mode there is no phone audio: strip hidden.
        vuRow = new LinearLayout(this);
        vuRow.setOrientation(LinearLayout.HORIZONTAL);
        vuRow.setGravity(Gravity.CENTER_VERTICAL);
        vuRow.setPadding(dp(14), dp(3), dp(14), dp(5));
        vuRow.setBackgroundColor(Color.parseColor("#101A12"));
        vuRx = new VuBarView(this, "RX");
        vuTx = new VuBarView(this, "TX");
        LinearLayout.LayoutParams vuLp =
                new LinearLayout.LayoutParams(0, dp(26), 1f);
        vuRow.addView(vuRx, vuLp);
        LinearLayout.LayoutParams vuLp2 =
                new LinearLayout.LayoutParams(0, dp(26), 1f);
        vuLp2.leftMargin = dp(16);
        vuRow.addView(vuTx, vuLp2);
        TextView vuHint = text("  ⤢", 14, MUTED);
        vuRow.addView(vuHint);
        vuRow.setContentDescription(
                "Audio levels RX and TX. Tap for scope "
                        + "and waterfall");
        vuRow.setOnClickListener(v -> showScopeOverlay());
        header.addView(vuRow);
        // Band-scope waterfall entry (Monkey Talkie mode):
        // hidden until the LINK-84 probe answers Ok on this
        // session, so old firmware never sees a dead button.
        btScopeRow = new LinearLayout(this);
        btScopeRow.setOrientation(LinearLayout.HORIZONTAL);
        btScopeRow.setGravity(Gravity.CENTER_VERTICAL);
        btScopeRow.setPadding(dp(14), dp(5), dp(14), dp(7));
        btScopeRow.setBackgroundColor(Color.parseColor("#101A12"));
        TextView btScopeLabel = text(
                "📻 Waterfall — radio band scope", 13, MUTED);
        btScopeRow.addView(btScopeLabel,
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        btScopeRow.addView(text("⤢", 14, MUTED));
        btScopeRow.setContentDescription(
                "Radio band scope waterfall over Bluetooth. "
                        + "Tap to open");
        btScopeRow.setOnClickListener(v -> showBtScopeOverlay());
        btScopeRow.setVisibility(View.GONE);
        header.addView(btScopeRow);
        root.addView(header);

        // Scope + waterfall live in the tap-to-open overlay
        // (buildScopeOverlay), fed from the existing
        // capture/playback paths so the decoder is never
        // disturbed.
        scope = new AudioScopeView(this);
        scope.setLowEndMode(lowEndDevice);
        applyScopeVisibility();

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Dark bottom bar like the mockup: Chat / Stations /
        // BBS / Bananas / Settings, yellow for the open tab.
        // Bananas (v0.2.41) just shows a banana. Quick Send
        // has no tab any more — the composer's + opens the
        // templates — but its page stays reachable from the
        // chooser's Edit button, so the hidden button keeps
        // the tab indices (and BBS visibility) unchanged.
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(HEADER_BG);
        tabs.setPadding(0, dp(2), 0, dp(2));
        String[] names = {"💬 Chat", "📻 Stations",
                "Quick Send", "📋 BBS", "⚙ Settings",
                "🍌 Bananas"};
        tabButtons = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Button b = new Button(this);
            b.setText(names[i]);
            // Five visible tabs in Monkey Talkie mode:
            // keep labels whole on small screens.
            b.setTextSize(12);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(1), dp(8), dp(1), dp(8));
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setOnClickListener(v -> showTab(index));
            if (i == TAB_QUICK) b.setVisibility(View.GONE);
            tabButtons[i] = b;
            tabs.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(tabs);
        applyBbsTabVisibility();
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
                if (connectionMode != 0) return;
                if (scope != null) scope.setLevelAlert(stats, tx);
                // Real levels on the VU strip: raw pre-trim
                // RX, TX playback feed (v0.2.37).
                VuBarView bar = tx ? vuTx : vuRx;
                if (bar != null) bar.setLevel(stats);
            }
        });
        return root;
    }

    private void setStatus(String s) {
        if (headerStatus != null) headerStatus.setText(s);
        refreshStatusStrip();
    }

    /**
     * Status-strip dot + right label from real state only:
     * Monkey Talkie mode shows the Bluetooth link and the
     * radio-reported JL1 frequency when STATUS carried one;
     * Audio mode shows acoustic RX on/off and the modem
     * speed. Nothing is invented — no frequency or signal
     * strength the app does not actually have.
     */
    private void refreshStatusStrip() {
        if (statusDot == null || statusRight == null) return;
        if (connectionMode == 1) {
            boolean ready = bt != null && bt.isReady();
            statusDot.setTextColor(ready ? GREEN2 : AMBER);
            String right = ready ? "950 Pro · BT"
                    : reconnectRunnable != null
                            ? "↻ Reconnecting…"
                            : "Not connected — tap to reconnect";
            if (ready && radioStatus != null
                    && radioStatus.freq10Hz > 0) {
                right = String.format(Locale.US,
                        "%.3f MHz · ", radioStatus.freqMHz())
                        + right;
            }
            statusRight.setText(right);
        } else {
            statusDot.setTextColor(rxOn ? GREEN2 : MUTED);
            statusRight.setText((rxOn ? "RX · " : "RX off · ")
                    + SPEED_NAMES[speed]);
        }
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
            if (composerQuick != null) {
                // Keyboard closed: Quick comes back even when
                // the composer keeps focus (back gesture).
                composerQuick.setVisibility(
                        KeyboardInsets.isKeyboardVisible(ime.bottom)
                                ? View.GONE : View.VISIBLE);
            }
            if (KeyboardInsets.isKeyboardVisible(ime.bottom)
                    && chatScroll != null && chatNearBottom()) {
                // Chat list just shrank: keep the last message
                // in view — only when the operator was already
                // at the bottom, never yank a reader back.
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
            if (chatScroll != null && chatNearBottom()) {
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
    /**
     * VU strip only in Audio mode; switching to Monkey
     * Talkie also closes the waterfall overlay (no phone
     * audio there). The scope view itself lives inside the
     * overlay card.
     */
    private void applyScopeVisibility() {
        boolean audioMode =
                SendRouter.scopeVisible(connectionMode == 1);
        if (vuRow != null) {
            vuRow.setVisibility(audioMode
                    ? View.VISIBLE : View.GONE);
        }
        if (!audioMode) hideScopeOverlay();
        if (audioMode) {
            // Audio mode: no radio scope; stop + hide it.
            stopBtScope(null);
            if (btScopeOverlay != null) {
                btScopeOverlay.setVisibility(View.GONE);
            }
        }
        refreshBtScopeRow();
    }

    /** Entry strip only in BT mode, probed available, ready. */
    private void refreshBtScopeRow() {
        if (btScopeRow == null) return;
        boolean show = connectionMode == 1
                && Boolean.TRUE.equals(btScopeAvailable)
                && bt != null && bt.isReady();
        btScopeRow.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /**
     * LINK-84 probe after each ready session: an empty
     * SCOPE read opens nothing. Ok = waterfall entry
     * appears; UnknownType = this firmware has no scope,
     * entry stays hidden; anything else stays hidden and
     * is retried on the next session, never in a loop.
     * Lowest queue priority: chat/renew go first.
     */
    private void probeBtScope() {
        if (connectionMode != 1 || bt == null || !bt.isReady()) {
            return;
        }
        btScopeAvailable = null;
        refreshBtScopeRow();
        ferrite.scopeRead((status, head, reason) -> ui.post(() -> {
            if (status == FerriteLink.STATUS_OK && head != null) {
                btScopeAvailable = Boolean.TRUE;
                btScopeHead = head;
                btConsole("Radio band scope (waterfall) "
                        + "available over Bluetooth");
            } else if (status
                    == FerriteLink.STATUS_UNKNOWN_TYPE) {
                btScopeAvailable = Boolean.FALSE;
                btConsole("Radio firmware has no band scope "
                        + "(waterfall) — entry hidden");
            } else {
                btScopeAvailable = null;
                btConsole("Band scope probe not answered ("
                        + FerriteLink.statusName(status)
                        + ") — waterfall entry hidden for now");
            }
            refreshBtScopeRow();
            updateBtScopeUi();
        }));
    }

    private FrameLayout buildBtScopeOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(170, 4, 10, 6));
        overlay.setVisibility(View.GONE);
        overlay.setOnClickListener(v -> hideBtScopeOverlay());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(PANEL, dp(16), LINE));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        card.setOnClickListener(v -> { });
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("📻 Waterfall — radio band scope",
                16, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextSize(16);
        close.setAllCaps(false);
        close.setMinWidth(0);
        close.setMinimumWidth(0);
        close.setPadding(dp(14), dp(4), dp(14), dp(6));
        close.setTextColor(TEXT);
        close.setBackground(rounded(SECONDARY, dp(12),
                SECONDARY_BORDER));
        close.setContentDescription("Close waterfall");
        close.setOnClickListener(v -> hideBtScopeOverlay());
        titleRow.addView(close);
        card.addView(titleRow);
        // Honest warning first: this is the radio's scope,
        // and JL1 pauses while it runs.
        TextView warn = text(
                "⚠ Starting opens the scope screen on the "
                        + "radio. While it runs, JL1 receive and "
                        + "automatic transmit (ACK/repeat) pause "
                        + "on the radio. Sending a chat stops "
                        + "the waterfall first.",
                13, AMBER);
        warn.setPadding(0, dp(4), 0, dp(4));
        card.addView(warn);
        btScopeStatus = text("", 13, MUTED);
        card.addView(btScopeStatus);
        btScopeView = new ScopeWaterfallView(this);
        LinearLayout.LayoutParams viewLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(360));
        viewLp.topMargin = dp(8);
        card.addView(btScopeView, viewLp);
        // Step choices (contract: tuning steps from 5 kHz).
        LinearLayout stepRow = new LinearLayout(this);
        stepRow.setOrientation(LinearLayout.HORIZONTAL);
        stepRow.setGravity(Gravity.CENTER_VERTICAL);
        stepRow.setPadding(0, dp(8), 0, 0);
        stepRow.addView(text("Step ", 13, MUTED));
        int[] steps = {500, 625, 1250, 2500};
        String[] stepNames = {"5", "6.25", "12.5", "25"};
        for (int i = 0; i < steps.length; i++) {
            final int step = steps[i];
            Button b = new Button(this);
            b.setText(stepNames[i] + " kHz");
            b.setTextSize(12);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(8), dp(6), dp(8), dp(6));
            b.setTextColor(TEXT);
            b.setBackground(rounded(SECONDARY, dp(12),
                    SECONDARY_BORDER));
            b.setOnClickListener(v -> {
                btScopeStep10Hz = step;
                if (btScopeWantRunning) startBtScope();
                updateBtScopeUi();
            });
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f);
            lp.leftMargin = dp(6);
            stepRow.addView(b, lp);
        }
        card.addView(stepRow);
        btScopeToggle = actionButton("▶ Start waterfall");
        btScopeToggle.setOnClickListener(v -> {
            if (btScopeWantRunning) {
                stopBtScope("Waterfall stopped");
            } else {
                startBtScope();
            }
        });
        card.addView(btScopeToggle);
        FrameLayout.LayoutParams cardLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER);
        cardLp.setMargins(dp(14), dp(24), dp(14), dp(24));
        overlay.addView(card, cardLp);
        return overlay;
    }

    private void showBtScopeOverlay() {
        if (connectionMode != 1 || btScopeOverlay == null
                || !Boolean.TRUE.equals(btScopeAvailable)) {
            return;
        }
        btScopeOverlay.setVisibility(View.VISIBLE);
        btScopeOverlay.bringToFront();
        // Refresh the head (running on radio? joined?) at
        // lowest priority; opening alone starts nothing.
        ferrite.scopeRead((status, head, reason) -> ui.post(() -> {
            if (status == FerriteLink.STATUS_OK && head != null) {
                btScopeHead = head;
            }
            updateBtScopeUi();
        }));
        updateBtScopeUi();
    }

    private void hideBtScopeOverlay() {
        // Leaving the view stops our scope (JL1 resumes).
        stopBtScope(null);
        if (btScopeOverlay != null) {
            btScopeOverlay.setVisibility(View.GONE);
        }
    }

    private void startBtScope() {
        if (connectionMode != 1 || bt == null || !bt.isReady()) {
            setBtScopeStatus("Monkey Talkie not connected");
            return;
        }
        btScopeWantRunning = true;
        setBtScopeStatus("Starting waterfall on the radio…");
        updateBtScopeUi();
        // Centre on the radio-reported JL1 frequency when
        // known, else 0 = the radio's active slot. Bars 60
        // is full resolution at normal Bluetooth pacing.
        long centre = radioStatus != null
                && radioStatus.freq10Hz > 0
                ? radioStatus.freq10Hz : 0;
        ferrite.scopeStart(centre, btScopeStep10Hz, 60,
                (status, head, reason) -> ui.post(() -> {
                    if (status == FerriteLink.STATUS_OK
                            && head != null) {
                        btScopeHead = head;
                        if (btScopeView != null) {
                            btScopeView.setHead(head);
                        }
                        setBtScopeStatus(head.running()
                                && head.yours()
                                ? "Waterfall running — JL1 "
                                        + "receive/transmit "
                                        + "paused on the radio"
                                : "Scope state: " + scopeHeadText());
                        scheduleBtScopeKeepalive();
                    } else {
                        btScopeWantRunning = false;
                        setBtScopeStatus("Waterfall not started: "
                                + (reason == null
                                        || reason.isEmpty()
                                        ? FerriteLink
                                                .statusName(status)
                                        : reason));
                    }
                    updateBtScopeUi();
                }));
    }

    /**
     * Stop our scope if wanted/running. {@code note} goes
     * to the status line when non-null. Safe to call when
     * nothing runs (no frame is sent then).
     */
    private void stopBtScope(String note) {
        cancelBtScopeKeepalive();
        if (!btScopeWantRunning) return;
        btScopeWantRunning = false;
        if (note != null) setBtScopeStatus(note);
        updateBtScopeUi();
        if (connectionMode == 1 && bt != null && bt.isReady()) {
            ferrite.scopeStop((status, head, reason) ->
                    ui.post(() -> {
                        if (head != null) btScopeHead = head;
                        if (status != FerriteLink.STATUS_OK) {
                            btConsole("Waterfall stop answered "
                                    + FerriteLink
                                            .statusName(status)
                                    + (reason == null
                                            || reason.isEmpty()
                                            ? "" : ": " + reason)
                                    + " — the radio closes it "
                                    + "itself after 10 s quiet");
                        }
                        updateBtScopeUi();
                    }));
        }
    }

    private void scheduleBtScopeKeepalive() {
        cancelBtScopeKeepalive();
        if (!btScopeWantRunning) return;
        btScopeKeepalive = () -> {
            if (!btScopeWantRunning) return;
            // Empty read = keepalive + head refresh. The
            // subscribe renew also counts as session
            // traffic, so this never needs to jump the
            // queue ahead of chat.
            ferrite.scopeRead((status, head, reason) ->
                    ui.post(() -> {
                        if (status == FerriteLink.STATUS_OK
                                && head != null) {
                            btScopeHead = head;
                            if (!head.running()
                                    || !head.yours()) {
                                btScopeWantRunning = false;
                                setBtScopeStatus(
                                        "Waterfall stopped on "
                                                + "the radio");
                            }
                            updateBtScopeUi();
                        }
                    }));
            scheduleBtScopeKeepalive();
        };
        ui.postDelayed(btScopeKeepalive, 5000);
    }

    private void cancelBtScopeKeepalive() {
        if (btScopeKeepalive != null) {
            ui.removeCallbacks(btScopeKeepalive);
            btScopeKeepalive = null;
        }
    }

    private void handleBtScopeEvent(
            FerriteLink.ScopeEvent event) {
        if (event == null || event.head == null) return;
        btScopeHead = event.head;
        if (!btScopeWantRunning) {
            // Late event after STOP: reflect state, draw
            // nothing, never auto-restart.
            updateBtScopeUi();
            return;
        }
        if (!event.head.running()) {
            // BACK/PTT on the radio or quiet timeout.
            btScopeWantRunning = false;
            cancelBtScopeKeepalive();
            setBtScopeStatus("Waterfall stopped on the radio "
                    + "— JL1 receive/transmit resumed");
            updateBtScopeUi();
            return;
        }
        if (btScopeView != null
                && btScopeOverlay != null
                && btScopeOverlay.getVisibility()
                        == View.VISIBLE) {
            if (event.hasSweep()) {
                btScopeView.pushSweep(event);
            } else {
                btScopeView.setHead(event.head);
            }
        }
        updateBtScopeUi();
    }

    private void resetBtScopeForDisconnect() {
        // The radio closes a link-opened scope itself on
        // session end; locally forget everything and
        // re-probe on the next ready session.
        cancelBtScopeKeepalive();
        btScopeWantRunning = false;
        btScopeAvailable = null;
        btScopeHead = null;
        if (btScopeOverlay != null) {
            btScopeOverlay.setVisibility(View.GONE);
        }
        refreshBtScopeRow();
    }

    private String scopeHeadText() {
        FerriteLink.ScopeHead h = btScopeHead;
        if (h == null) return "unknown";
        if (!h.running()) return "not running";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%.3f MHz",
                h.centreMHz()));
        sb.append(" · span ").append(String.format(Locale.US,
                "%.0f kHz", h.spanKHz()));
        sb.append(" · ").append(h.bars).append(" bars");
        if (h.listening()) {
            sb.append(" · listening ")
                    .append(String.format(Locale.US, "%.3f MHz",
                            h.listen10Hz * 10.0 / 1_000_000.0))
                    .append(h.squelchOpen() ? " (open)" : "");
        }
        if (!h.yours()) {
            sb.append(" · scope already running on radio");
        }
        return sb.toString();
    }

    private void setBtScopeStatus(String text) {
        if (btScopeStatus != null) btScopeStatus.setText(text);
    }

    private void updateBtScopeUi() {
        if (btScopeToggle != null) {
            btScopeToggle.setText(btScopeWantRunning
                    ? "■ Stop waterfall"
                    : "▶ Start waterfall");
        }
        if (btScopeStatus != null && btScopeHead != null
                && btScopeWantRunning) {
            btScopeStatus.setText("Waterfall running — JL1 "
                    + "paused on the radio · " + scopeHeadText());
        } else if (btScopeStatus != null
                && !btScopeWantRunning && btScopeHead != null
                && btScopeHead.running()
                && !btScopeHead.yours()) {
            btScopeStatus.setText(
                    "Scope already running on the radio — "
                            + "Start joins it. " + scopeHeadText());
        }
        refreshBtScopeRow();
    }

    /**
     * Full scope+waterfall overlay (v0.2.37): dimmed
     * backdrop, big card with the existing AudioScopeView
     * (CW colours, clipping banner). Tap beside the card
     * (or ✕, or Back) closes it; the chat underneath —
     * scroll position, composer, keyboard — is untouched
     * and incoming messages keep landing behind it.
     */
    private FrameLayout buildScopeOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(
                Color.argb(170, 4, 10, 6));
        overlay.setVisibility(View.GONE);
        overlay.setOnClickListener(v -> hideScopeOverlay());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(PANEL, dp(16), LINE));
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        // Taps on the card itself do not close it.
        card.setOnClickListener(v -> { });
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(
                "📻 Audio scope + waterfall", 16, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextSize(16);
        close.setAllCaps(false);
        close.setMinWidth(0);
        close.setMinimumWidth(0);
        close.setPadding(dp(14), dp(4), dp(14), dp(6));
        close.setTextColor(TEXT);
        close.setBackground(rounded(SECONDARY, dp(12),
                SECONDARY_BORDER));
        close.setContentDescription("Close waterfall");
        close.setOnClickListener(v -> hideScopeOverlay());
        titleRow.addView(close);
        card.addView(titleRow);
        card.addView(text("Tap beside this panel to go back "
                + "to the chat. Red banner = clipping, "
                + "turn the audio down.", 13, MUTED));
        if (scope != null) {
            LinearLayout.LayoutParams scopeLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(430));
            scopeLp.topMargin = dp(8);
            card.addView(scope, scopeLp);
        }
        FrameLayout.LayoutParams cardLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER);
        cardLp.setMargins(dp(14), dp(24), dp(14), dp(24));
        overlay.addView(card, cardLp);
        return overlay;
    }

    private void showScopeOverlay() {
        if (connectionMode != 0 || scopeOverlay == null) {
            return;
        }
        scopeOverlay.setVisibility(View.VISIBLE);
        scopeOverlay.bringToFront();
        if (scope != null) scope.invalidate();
    }

    private void hideScopeOverlay() {
        if (scopeOverlay != null) {
            scopeOverlay.setVisibility(View.GONE);
        }
    }

    /**
     * BBS tab exists only in Monkey Talkie (Bluetooth) mode
     * (v0.2.25): BBS via radio goes through the radio, and
     * the internet login/grants flow lives inside that same
     * tab. In Audio mode the tab is hidden entirely; sitting
     * on it while switching to Audio lands back on Chats.
     */
    private void applyBbsTabVisibility() {
        if (tabButtons != null
                && tabButtons.length > TAB_BBS) {
            tabButtons[TAB_BBS].setVisibility(
                    connectionMode == 1
                            ? View.VISIBLE : View.GONE);
        }
        if (connectionMode != 1 && currentTab == TAB_BBS) {
            showTab(TAB_CHATS);
        }
    }

    private void showTab(int tab) {
        if (tab == TAB_BBS && connectionMode != 1) {
            tab = TAB_CHATS; // BBS is Bluetooth-mode only
        }
        currentTab = tab;
        if (tab == 0) markChatRead(currentChat);
        for (int i = 0; i < tabButtons.length; i++) {
            tabButtons[i].setTextColor(i == tab ? YELLOW : MUTED);
            tabButtons[i].setTypeface(i == tab
                    ? Typeface.DEFAULT_BOLD
                    : Typeface.DEFAULT);
        }
        content.removeAllViews();
        switch (tab) {
            case 0: content.addView(buildChatsTab()); break;
            case 1: content.addView(buildStationsTab()); break;
            case 2: content.addView(buildQuickTab()); break;
            case TAB_BBS: content.addView(buildBbsTab()); break;
            case TAB_BANANAS:
                content.addView(buildBananasTab()); break;
            default: content.addView(buildSettingsTab()); break;
        }
        updateUnreadBadges();
    }

    /**
     * Bananas (v0.2.41): the bottom-bar extra the
     * operator asked for. It shows a banana. That is all it
     * does — no radio, no settings, no hidden function.
     * Keep things Monkey Proof. 🍌
     */
    private View buildBananasTab() {
        LinearLayout page = page();
        page.setBackgroundColor(CREAM);
        page.setGravity(Gravity.CENTER);
        TextView banana = text("🍌", 150, INK);
        banana.setGravity(Gravity.CENTER);
        banana.setContentDescription("A banana");
        page.addView(banana, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView caption = text("Bananas", 22, INK);
        caption.setGravity(Gravity.CENTER);
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(caption, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sub = text(
                "DX Jungle · dxjungle.nl — keep things "
                        + "Monkey Proof", 13, INK_MUTED);
        sub.setGravity(Gravity.CENTER);
        page.addView(sub, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return page;
    }

    // ------------------------------------------------------------ Chats tab
    private View buildChatsTab() {
        LinearLayout page = page();
        // Light cream chat surface (mockup); the chips bar,
        // message rows and composer sit on it, edge to edge.
        page.setBackgroundColor(CREAM);
        page.setPadding(0, 0, 0, 0);
        // Conversation picker (MeshCore-style list, compact
        // chips row). Horizontally scrollable: every heard
        // station/conversation stays reachable by swiping the
        // bar, however many chips there are (field photo
        // 2026-12-25: All messages/Channel/19XX51 squeezed and
        // cut off — the row sat in a vertical ScrollView, so
        // the chips were compressed to the screen width instead
        // of scrolling sideways). Chips keep their natural
        // width (single line, wrap-content), unread badges and
        // long-press-to-clear ride along unchanged, and the
        // selected chip is scrolled into view below.
        LinearLayout picker = new LinearLayout(this);
        chatPickerLayout = picker;
        picker.setOrientation(LinearLayout.HORIZONTAL);
        picker.setPadding(dp(10), dp(8), dp(2), dp(8));
        HorizontalScrollView pickerScroll =
                new HorizontalScrollView(this);
        chatPickerScroll = pickerScroll;
        pickerScroll.setHorizontalScrollBarEnabled(false);
        pickerScroll.setHorizontalFadingEdgeEnabled(true);
        pickerScroll.addView(picker, new HorizontalScrollView
                .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        chatPickerButtons.clear();
        java.util.List<String> pickerKeys = new ArrayList<>();
        pickerKeys.add(UnreadChats.ALL);
        pickerKeys.addAll(chats.keySet());
        for (String key : pickerKeys) {
            Button b = chatChip(chatChipLabel(key), key.equals(currentChat));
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
        Button newChat = chatChip("+ Station", false);
        newChat.setOnClickListener(v -> promptNewChat());
        picker.addView(newChat);
        Button clearChat = chatChip(UnreadChats.ALL.equals(currentChat)
                ? "\uD83D\uDDD1 Clear all" : "\uD83D\uDDD1 Clear chat",
                false);
        clearChat.setOnClickListener(v ->
                confirmClearChat(currentChat));
        picker.addView(clearChat);
        page.addView(pickerScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        chatScroll = new ScrollView(this);
        chatList = new LinearLayout(this);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatList.setPadding(dp(12), dp(8), dp(12), dp(8));
        chatScroll.addView(chatList);
        // (Re)opening the chat page — tab return or chat
        // switch — starts at the newest message.
        chatForceScrollBottom = true;
        chatNewBelow = 0;
        chatScroll.setOnScrollChangeListener(
                (v, x, y, oldX, oldY) -> {
                    // Reader scrolled back down themselves:
                    // nothing is waiting below any more.
                    if (chatNewBelow > 0 && chatNearBottom()) {
                        chatNewBelow = 0;
                        updateChatNewBelowPill();
                    }
                });
        FrameLayout chatFrame = new FrameLayout(this);
        chatFrame.addView(chatScroll, new FrameLayout
                .LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        // Subtle pill over the list bottom while scrolled
        // back with new messages underneath; tap = jump.
        chatNewBelowButton = new Button(this);
        chatNewBelowButton.setAllCaps(false);
        chatNewBelowButton.setSingleLine(true);
        chatNewBelowButton.setTextSize(13);
        chatNewBelowButton.setTypeface(Typeface.DEFAULT_BOLD);
        chatNewBelowButton.setTextColor(YELLOW_TEXT);
        chatNewBelowButton.setBackground(rounded(YELLOW, dp(18),
                CREAM_LINE));
        chatNewBelowButton.setPadding(dp(16), dp(6), dp(16),
                dp(6));
        chatNewBelowButton.setContentDescription(
                "New messages below — tap to jump to them");
        chatNewBelowButton.setVisibility(View.GONE);
        chatNewBelowButton.setOnClickListener(v -> {
            chatNewBelow = 0;
            updateChatNewBelowPill();
            if (chatScroll != null) {
                chatScroll.post(() -> chatScroll
                        .fullScroll(View.FOCUS_DOWN));
            }
        });
        FrameLayout.LayoutParams pillLp = new FrameLayout
                .LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        pillLp.bottomMargin = dp(10);
        chatFrame.addView(chatNewBelowButton, pillLp);
        page.addView(chatFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        composerCounter = text("", 12, INK_MUTED);
        composerCounter.setGravity(android.view.Gravity.END);
        composerCounter.setPadding(dp(10), dp(4), dp(14), 0);
        composerCounter.setVisibility(View.GONE);
        page.addView(composerCounter);
        // Composer like the mockup: round + on the left
        // (Quick Send templates), white pill text field,
        // yellow Send on the right. The + hides while typing
        // so the field gets the width on a small screen;
        // Send never moves (2026-12-25 keyboard rule).
        LinearLayout composerRow = new LinearLayout(this);
        composerRow.setGravity(Gravity.CENTER_VERTICAL);
        composerRow.setPadding(dp(10), dp(6), dp(10), dp(10));
        Button quick = new Button(this);
        quick.setText("+");
        quick.setTextSize(20);
        quick.setAllCaps(false);
        quick.setSingleLine(true);
        quick.setMinWidth(0);
        quick.setMinimumWidth(0);
        quick.setPadding(dp(14), dp(4), dp(14), dp(6));
        quick.setTextColor(INK);
        quick.setTypeface(Typeface.DEFAULT_BOLD);
        quick.setBackground(rounded(CREAM_PANEL, dp(22),
                CREAM_LINE));
        quick.setContentDescription(
                "Quick Send — pick a template for this chat");
        quick.setOnClickListener(v -> showQuickChooser());
        LinearLayout.LayoutParams quickLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLp.rightMargin = dp(8);
        composerQuick = quick;
        composerRow.addView(quick, quickLp);
        composer = new EditText(this);
        composer.setHint(UnreadChats.ALL.equals(currentChat)
                || BROADCAST.equals(currentChat)
                ? "Message to all stations…" : "Message to " + currentChat + "…");
        composer.setTextColor(INK);
        composer.setHintTextColor(INK_MUTED);
        composer.setBackground(rounded(CREAM_PANEL, dp(22),
                CREAM_LINE));
        composer.setPadding(dp(16), dp(10), dp(16), dp(10));
        composer.setOnFocusChangeListener((v, hasFocus) -> {
            // Typing: hide the + so the text field gets the
            // full width; Send always stays. The + returns
            // when focus leaves or the keyboard closes
            // (2026-12-25).
            if (composerQuick != null) {
                composerQuick.setVisibility(hasFocus
                        ? View.GONE : View.VISIBLE);
            }
            if (hasFocus && chatScroll != null
                    && chatNearBottom()) {
                chatScroll.postDelayed(() ->
                        chatScroll.fullScroll(View.FOCUS_DOWN), 250);
            }
        });
        composer.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(
                            CharSequence s, int a, int b, int c) {
                        updateComposerCounter();
                    }
                    @Override public void afterTextChanged(
                            android.text.Editable s) { }
                });
        composerRow.addView(composer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button send = new Button(this);
        send.setText("Send");
        send.setAllCaps(false);
        send.setSingleLine(true);
        send.setMinWidth(0);
        send.setMinimumWidth(0);
        send.setPadding(dp(18), dp(10), dp(18), dp(10));
        send.setTextColor(YELLOW_TEXT);
        send.setTypeface(Typeface.DEFAULT_BOLD);
        send.setBackground(rounded(YELLOW, dp(22)));
        send.setOnClickListener(v -> sendComposerText());
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = dp(8);
        composerRow.addView(send, sendLp);
        page.addView(composerRow);

        refreshChat();
        // The selected conversation starts in view, even when
        // its chip sits far down the scrollable bar.
        scrollChatChipIntoView(currentChat);
        return page;
    }

    private void promptNewChat() {
        EditText input = new EditText(this);
        input.setHint("Callsign, e.g. PD1XYZ or PD1XYZ-7");
        input.setInputType(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        new AlertDialog.Builder(this)
                .setTitle("Directed chat")
                .setMessage("Messages to a station ask for an ACK.")
                .setView(input)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open", (d, w) -> {
                    String call = Jl1Protocol.normalizeIdentity(
                            input.getText().toString());
                    if (call.isEmpty()
                            || Jl1Protocol.isBroadcastIdentity(
                                    call)) {
                        toast("Not a station identity — use a"
                                + " callsign, optionally with an"
                                + " APRS SSID -0 to -15"
                                + " (e.g. PD1XYZ-7)");
                        return;
                    }
                    openStationChat(call);
                })
                .show();
    }

    /**
     * Scroll the chips bar so one conversation chip is fully
     * in view (selected on open; a brand-new heard station on
     * arrival, so its unread badge is seen instead of hiding
     * off-screen). No-op when the picker is not on screen.
     */
    private void scrollChatChipIntoView(String key) {
        if (chatPickerScroll == null || chatPickerLayout == null) {
            return;
        }
        Button chip = chatPickerButtons.get(key);
        if (chip == null) return;
        chatPickerScroll.post(() -> {
            if (chip.getParent() != chatPickerLayout) return;
            int target = Math.max(0, chip.getLeft() - dp(12));
            chatPickerScroll.smoothScrollTo(target, 0);
        });
    }

    /**
     * Quick Send chooser behind the composer's ⚡ Quick button:
     * all 16 templates (favourite starred, edited slots
     * marked), one tap sends to the open chat — directed in a
     * station chat, broadcast in Channel/All messages — via
     * sendQuick, so stock/edited and Audio/Bluetooth behaviour
     * is identical to the Quick Send tab. The title names the
     * destination, and the bubble + header status give the
     * feedback right here in Chats.
     */
    private void showQuickChooser() {
        final String dst = UnreadChats.ALL.equals(currentChat)
                ? BROADCAST : currentChat;
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(4), dp(16), dp(12));
        list.addView(text(BROADCAST.equals(dst)
                ? "Sends to Channel (all stations)."
                : "Sends directed to " + dst + " (asks for an "
                        + "ACK).", 13, MUTED));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("⚡ Quick Send → "
                        + (BROADCAST.equals(dst) ? "Channel" : dst))
                .setView(scroll)
                // Quick Send has no bottom tab any more (the
                // composer's + is its home); editing, the
                // favourite and reset live on its page, one
                // tap from here.
                .setNeutralButton("✎ Edit templates",
                        (d, w) -> showTab(TAB_QUICK))
                .setNegativeButton("Cancel", null)
                .create();
        for (int i = 0; i < QuickTemplates.COUNT; i++) {
            final int index = i;
            Button b = actionButton(String.format(Locale.US,
                    "%02d  %s%s%s", i + 1, quickTemplates[i],
                    i == favourite ? "  ★" : "",
                    QuickTemplates.isStock(quickTemplates, i)
                            ? "" : "  (edited)"));
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> {
                dialog.dismiss();
                sendQuick(index, dst);
            });
            list.addView(b);
        }
        dialog.show();
    }

    /**
     * Group-chat rows like the mockup (v0.2.36): round
     * monkey avatar left, sender identity in colour + time
     * next to it, message text underneath — so in Channel
     * every message says who sent it, however many stations
     * are active (field finding 2026-12-27). Own messages
     * get the same row with your own monkey and identity;
     * the ACK check / retry state / RP-\u21bb stay on the
     * row, and tap/long-press still opens the details
     * (grid, GPS, distance, SNR, exact on-air text). In All
     * messages the destination rides along in the identity
     * line instead of a separate grouping header.
     */
    /** True when the chat view sits (nearly) at the bottom. */
    private boolean chatNearBottom() {
        if (chatScroll == null || chatList == null) return true;
        return ChatScrollPolicy.isNearBottom(
                chatScroll.getScrollY(), chatScroll.getHeight(),
                chatList.getHeight(),
                dp(ChatScrollPolicy.NEAR_BOTTOM_DP));
    }

    private void updateChatNewBelowPill() {
        if (chatNewBelowButton == null) return;
        if (chatNewBelow > 0) {
            chatNewBelowButton.setText(
                    ChatScrollPolicy.indicatorLabel(chatNewBelow));
            chatNewBelowButton.setVisibility(View.VISIBLE);
            chatNewBelowButton.bringToFront();
        } else {
            chatNewBelowButton.setVisibility(View.GONE);
        }
    }

    private void refreshChat() {
        if (chatList == null) return;
        // Scroll policy (v0.2.41): capture where the
        // operator is BEFORE the rebuild. The old code
        // full-scrolled on every render, so any incoming
        // message, ACK tick or catch-up burst yanked a
        // reader back to the last message.
        final boolean sameChat =
                currentChat.equals(chatRenderedKey);
        final int prevCount = chatRenderedCount;
        final boolean nearBottomBefore = chatNearBottom();
        final int scrollYBefore = chatScroll == null
                ? 0 : chatScroll.getScrollY();
        final boolean forceBottom = chatForceScrollBottom
                || !sameChat;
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
                    15, INK_MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(16));
            chatList.addView(empty);
        }
        boolean allView = UnreadChats.ALL.equals(currentChat);
        SimpleDateFormat timeFmt =
                new SimpleDateFormat("HH:mm", Locale.US);
        for (Msg m : list) {
            String identity = m.from == null
                    || m.from.trim().isEmpty()
                    ? effectiveIdentity() : m.from.trim();
            if (identity.isEmpty()) identity = callsign;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(dp(2), dp(7), dp(2), dp(7));
            ImageView avatar = new ImageView(this);
            avatar.setImageResource(avatarResId(identity));
            avatar.setContentDescription(
                    "Monkey avatar of " + identity);
            LinearLayout.LayoutParams avatarLp =
                    new LinearLayout.LayoutParams(dp(46), dp(46));
            avatarLp.rightMargin = dp(10);
            row.addView(avatar, avatarLp);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            String name = m.mine
                    ? identity + " (you)" : identity;
            if (allView) {
                name += "  \u2192  " + (BROADCAST.equals(m.dst)
                        ? "Channel" : m.dst);
            }
            TextView nameView = text(name, 15,
                    nameColor(identity));
            nameView.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(nameView);
            TextView timeView = text(
                    timeFmt.format(new Date(m.at)), 12,
                    INK_MUTED);
            timeView.setPadding(dp(8), 0, 0, 0);
            head.addView(timeView);
            if (m.unread && !m.mine) {
                TextView dot = text(" \u25cf", 11, RED);
                head.addView(dot);
            }
            col.addView(head);
            String clean = MessageDisplay.cleanText(m.text, m.from, m.ack);
            TextView body = text(clean, 16, INK);
            body.setPadding(0, dp(1), 0, 0);
            col.addView(body);
            if (m.encrypted
                    && !clean.contains("Encrypted message")) {
                col.addView(text("\uD83D\uDD12 encrypted", 11,
                        INK_MUTED));
            }
            // Repeated via relay/RP (v0.2.25): \u21bb + count
            // + via on the one row; hop/path detail behind
            // the tap. Never a second row.
            String relay = relayLabel(m);
            if (!relay.isEmpty()) {
                col.addView(text(relay, 11,
                        Color.parseColor("#3F7A1E")));
            }
            // ACK state on the sent row itself (v0.2.15):
            // pending \u2026, green check, or the failure
            // reason. An ACK never appears as its own row.
            if (m.mine && m.ackEntry != null
                    && m.ackEntry.state == AckTracker.State.ACKED) {
                col.addView(text("\u2713 delivered", 12,
                        Color.parseColor("#3F7A1E")));
            } else if (m.mine && m.ackEntry != null
                    && m.ackEntry.state
                            == AckTracker.State.GAVE_UP) {
                col.addView(text("\u26a0 " + AckRetry
                        .gaveUpLabel(m.ackEntry.maxAttempts > 0
                                ? m.ackEntry.maxAttempts
                                : ackAttempts), 12,
                        Color.parseColor("#B45309")));
            } else if (m.mine && m.resend.state()
                    == ResendState.State.WAITING) {
                // Split part behind the one in flight
                // (v0.2.38): sends automatically in order,
                // no Resend button to overtake with.
                col.addView(text("… " + (m.status == null
                        ? "waiting" : m.status), 11, INK_MUTED));
            } else if (m.mine && m.failReason != null
                    && !m.failReason.isEmpty()) {
                col.addView(text("\u26a0 " + m.failReason, 12,
                        Color.parseColor("#B45309")));
            }
            // Resend on the row itself (v0.2.37): a message
            // the radio never accepted (not connected, link
            // dropped, refusal) gets a tap target here, not
            // only behind the details. User tap only —
            // auto-reconnect never retransmits.
            if (m.resend.canResend(m.mine,
                    m.rawText != null && !m.rawText.isEmpty())) {
                Button resend = creamButton(
                        "↻ Resend", true);
                resend.setTextSize(13);
                resend.setContentDescription(
                        "Resend this message");
                LinearLayout.LayoutParams resendLp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams
                                        .WRAP_CONTENT,
                                ViewGroup.LayoutParams
                                        .WRAP_CONTENT);
                resendLp.topMargin = dp(4);
                resend.setLayoutParams(resendLp);
                resend.setOnClickListener(v -> {
                    resend.setEnabled(false);
                    resend.setText("Resending…");
                    resendNotSent(m);
                    if (currentTab == 0) refreshChat();
                });
                col.addView(resend);
            } else if (m.mine && m.resend.state()
                    == ResendState.State.RESENDING) {
                col.addView(text("… resending", 11, INK_MUTED));
            }
            if (m.mine && m.ackEntry != null
                    && m.ackEntry.state == AckTracker.State.PENDING
                    && (m.failReason == null
                            || m.failReason.isEmpty())) {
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
                col.addView(text(pendingLabel, 11, INK_MUTED));
            }
            row.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setContentDescription(identity + ": " + clean
                    + ". Tap for details.");
            row.setOnClickListener(v -> showMessageDetails(m));
            row.setOnLongClickListener(v -> {
                showMessageDetails(m);
                return true;
            });
            chatList.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        int newCount = sameChat
                ? Math.max(0, list.size() - prevCount) : 0;
        chatRenderedKey = currentChat;
        chatRenderedCount = list.size();
        chatForceScrollBottom = false;
        ChatScrollPolicy.Action action = ChatScrollPolicy
                .decide(nearBottomBefore, forceBottom, newCount);
        if (action == ChatScrollPolicy.Action.SCROLL_TO_BOTTOM) {
            chatNewBelow = 0;
            updateChatNewBelowPill();
            if (chatScroll != null) {
                chatScroll.post(() -> chatScroll
                        .fullScroll(View.FOCUS_DOWN));
            }
        } else {
            if (action == ChatScrollPolicy.Action
                    .KEEP_POSITION_NEW_BELOW) {
                chatNewBelow += newCount;
            }
            updateChatNewBelowPill();
            if (chatScroll != null) {
                // The rebuild may have clamped scrollY while
                // the list was empty; put the reader back
                // exactly where they were.
                chatScroll.post(() -> chatScroll
                        .scrollTo(0, scrollYBefore));
            }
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
        if (m.relayCount > 0) {
            sb.append("↻ Repeated ").append(m.relayCount)
                    .append("x");
            if (m.relayVia != null && !m.relayVia.isEmpty()) {
                sb.append(" via ").append(m.relayVia);
            }
            sb.append('\n');
            if (m.relayDetail != null
                    && !m.relayDetail.isEmpty()) {
                sb.append(m.relayDetail).append('\n');
            }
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
                .append(fmt.format(new Date(station.lastAt)))
                .append(station.viaRelay
                        ? " (↻ via " + (station.lastVia.isEmpty()
                                ? "repeater" : station.lastVia)
                                + " — originator plotted, SNR/"
                                + "distance are direct-path only)"
                        : "")
                .append('\n');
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
        TextView body = text(sb.toString().trim(), 15, INK);
        body.setPadding(dp(20), dp(16), dp(20), dp(4));
        // Cream popup like the chat (v0.2.37) with Chat,
        // Ping and Close in the view itself, so the ping
        // feedback (waiting / PONG / timeout) can update
        // in place instead of the dialog closing on tap.
        LinearLayout popup = new LinearLayout(this);
        popup.setOrientation(LinearLayout.VERTICAL);
        popup.setBackgroundColor(CREAM);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(16), dp(20), 0);
        ImageView avatar = new ImageView(this);
        avatar.setImageResource(avatarResId(station.identity));
        avatar.setContentDescription(
                "Monkey avatar of " + station.identity);
        LinearLayout.LayoutParams avatarLp =
                new LinearLayout.LayoutParams(dp(48), dp(48));
        avatarLp.rightMargin = dp(12);
        head.addView(avatar, avatarLp);
        TextView title = text(station.identity, 20,
                nameColor(station.identity));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        popup.addView(head);
        popup.addView(body);
        pingPopupIdentity = station.identity;
        boolean ownStation = ChatRouting.sameStation(
                station.identity, effectiveIdentity());
        pingStatusView = text(connectionMode == 1
                ? "Ping is audio-mode only: the Monkey "
                        + "Talkie link has no ping operation "
                        + "(that would need new firmware)."
                : ownStation
                        ? "That is your own station."
                        : pingTracker.isPending(station.identity)
                                ? "📡 Ping sent — waiting for "
                                        + "PONG from "
                                        + station.identity + "…"
                                : "Ping sends a directed PING "
                                        + "and waits for PONG.",
                14, INK_MUTED);
        pingStatusView.setPadding(dp(20), dp(6), dp(20), dp(4));
        popup.addView(pingStatusView);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(dp(14), dp(8), dp(14), dp(14));
        Button chat = creamButton("💬 Chat", true);
        Button ping = creamButton("📡 Ping", false);
        pingButton = ping;
        ping.setEnabled(connectionMode == 0 && !ownStation
                && !pingTracker.isPending(station.identity));
        Button close = creamButton("Close", false);
        LinearLayout.LayoutParams btnLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp.rightMargin = dp(8);
        buttons.addView(chat, btnLp);
        LinearLayout.LayoutParams btnLp2 =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp2.rightMargin = dp(8);
        buttons.addView(ping, btnLp2);
        buttons.addView(close, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        popup.addView(buttons);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(popup)
                .create();
        dialog.setOnDismissListener(d -> {
            pingStatusView = null;
            pingButton = null;
            pingPopupIdentity = "";
        });
        chat.setOnClickListener(v -> {
            dialog.dismiss();
            openStationChat(station.identity);
        });
        ping.setOnClickListener(v ->
                pingStation(station.identity));
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    /** Cream card like the chat rows (v0.2.37 Stations). */
    private LinearLayout creamCard() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(rounded(CREAM_PANEL, dp(14),
                CREAM_LINE));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    /** Section title on cream: dark jungle green. */
    private TextView creamSectionTitle(String s) {
        TextView t = text(s, 18,
                Color.parseColor("#14532D"));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(14), 0, dp(6));
        return t;
    }

    /** Full-width cream action button (Stations/Quick). */
    private Button creamActionButton(String label,
                                     boolean primary) {
        Button b = creamButton(label, primary);
        b.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /** Cream-surface button: yellow primary, white secondary. */
    private Button creamButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setTextColor(primary ? YELLOW_TEXT : INK);
        if (primary) b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(primary ? rounded(YELLOW, dp(14))
                : rounded(CREAM_PANEL, dp(14), CREAM_LINE));
        return b;
    }

    // ------------------------------------------------------------ Stations
    private View buildStationsTab() {
        ScrollView scroll = new ScrollView(this);
        // Same cream surface as the chat (v0.2.37).
        scroll.setBackgroundColor(CREAM);
        LinearLayout page = page();
        page.setBackgroundColor(CREAM);
        scroll.addView(page);
        page.addView(creamSectionTitle("Heard stations"));
        page.addView(text("Tap a station to chat with it right "
                + "away; long-press for details and ping.",
                13, INK_MUTED));
        if (stations.isEmpty()) {
            page.addView(text("Nobody heard yet. Stations appear here when a JL1 "
                    + "frame is decoded.", 15, INK_MUTED));
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        for (Station s : stations.values()) {
            LinearLayout row = creamCard();
            TextView name = text(s.identity, 17,
                    nameColor(s.identity));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            String distance = distanceLabel(Distance.parseGrid(s.grid));
            String detail = "Last " + fmt.format(new Date(s.lastAt))
                    + (s.viaRelay ? " · ↻ via "
                            + (s.lastVia.isEmpty()
                                    ? "repeater" : s.lastVia)
                            : "")
                    + (s.snr != null ? " · SNR " + String.format(Locale.US, "%.0f", s.snr) + " dB" : "")
                    + (s.grid.isEmpty() ? "" : " · " + s.grid)
                    + (distance.isEmpty() ? "" : " · 📍 " + distance);
            // Same monkey as in the chats, so a station is
            // recognisable at a glance in both places.
            LinearLayout stationRow = new LinearLayout(this);
            stationRow.setOrientation(LinearLayout.HORIZONTAL);
            stationRow.setGravity(Gravity.CENTER_VERTICAL);
            ImageView avatar = new ImageView(this);
            avatar.setImageResource(avatarResId(s.identity));
            avatar.setContentDescription(
                    "Monkey avatar of " + s.identity);
            LinearLayout.LayoutParams avatarLp =
                    new LinearLayout.LayoutParams(dp(44), dp(44));
            avatarLp.rightMargin = dp(10);
            stationRow.addView(avatar, avatarLp);
            LinearLayout stationCol = new LinearLayout(this);
            stationCol.setOrientation(LinearLayout.VERTICAL);
            stationCol.addView(name);
            stationCol.addView(text(detail, 13, INK_MUTED));
            stationRow.addView(stationCol,
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f));
            row.addView(stationRow);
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
        Button hello = creamActionButton(
                "Send HELLO (broadcast)", true);
        hello.setOnClickListener(v -> sendHello());
        page.addView(hello);
        Button cq = creamActionButton("Send CQ", false);
        cq.setOnClickListener(v -> sendCq());
        page.addView(cq);
        // Periodic HELLO beacon: one now, then every 5 minutes
        // (JungleLink Studio's default), through the same route
        // as the HELLO button. Stops on toggle-off, Bluetooth
        // disconnect and connection-mode switch; a refused or
        // impossible send stops it too. Never double-sends.
        boolean beaconOn = beacon != null && beacon.isOn();
        Button beaconButton = creamActionButton(beaconOn
                ? "Beacon: ON (HELLO every 5 min) — tap to stop"
                : "Beacon: OFF — tap to send HELLO every 5 min",
                beaconOn);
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
                13, INK_MUTED));
        return scroll;
    }

    // ------------------------------------------------------------ Quick Send
    /**
     * Quick Send tab: tap a template to send it to the channel,
     * ✎ edits that slot's text, long-press sets the favourite.
     * Edited slots are marked "(edited)" and send as plain
     * text (see sendQuick); resetting a slot to its stock
     * default restores the template-index path for it. The
     * same edited set feeds the composer's ⚡ Quick chooser.
     */
    private View buildQuickTab() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(CREAM);
        LinearLayout page = page();
        page.setBackgroundColor(CREAM);
        scroll.addView(page);
        page.addView(creamSectionTitle("⚡ Quick Send templates"));
        page.addView(text("Opened from the + in the composer; "
                + "tap Chat below to go back to the chats.",
                13, INK_MUTED));
        page.addView(text(connectionMode == 1
                ? "Tap sends the template through the Monkey Talkie "
                        + "over Bluetooth; the radio puts its own "
                        + "callsign in front, e.g. \"QRV VOICE\" goes "
                        + "out as the radio's callsign + QRV VOICE. "
                        + "✎ edits a template, long-press sets your "
                        + "favourite."
                : "Tap sends to the channel with your callsign in front, "
                        + "e.g. \"" + callsign + " QRV VOICE\". "
                        + "✎ edits a template, long-press sets your "
                        + "favourite.",
                14, INK_MUTED));
        Button fav = creamActionButton("★ Favourite: "
                + (connectionMode == 1 ? "" : callsign + " ")
                + quickTemplates[favourite], true);
        fav.setOnClickListener(v -> sendQuick(favourite));
        page.addView(fav);
        for (int i = 0; i < QuickTemplates.COUNT; i++) {
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button b = creamActionButton(String.format(Locale.US,
                    "%02d  %s%s%s", i + 1, quickTemplates[i],
                    i == favourite ? "  ★" : "",
                    QuickTemplates.isStock(quickTemplates, i)
                            ? "" : "  (edited)"), false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> sendQuick(index));
            b.setOnLongClickListener(v -> {
                favourite = index;
                prefs.edit().putInt("favourite", favourite).apply();
                toast("Favourite: " + quickTemplates[index]);
                showTab(2);
                return true;
            });
            row.addView(b, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button edit = new Button(this);
            edit.setText("✎");
            edit.setTextSize(16);
            edit.setAllCaps(false);
            edit.setMinWidth(0);
            edit.setMinimumWidth(0);
            edit.setPadding(dp(16), dp(8), dp(16), dp(8));
            edit.setTextColor(INK);
            edit.setBackground(rounded(CREAM_PANEL, dp(12),
                    CREAM_LINE));
            edit.setContentDescription("Edit template "
                    + (index + 1) + ": " + quickTemplates[index]);
            edit.setOnClickListener(v -> editQuickTemplate(index));
            LinearLayout.LayoutParams editLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            editLp.leftMargin = dp(8);
            editLp.topMargin = dp(8);
            row.addView(edit, editLp);
            page.addView(row);
        }
        if (QuickTemplates.anyEdited(quickTemplates)) {
            Button resetAll = creamActionButton(
                    "↺ Reset all templates to defaults",
                    false);
            resetAll.setTextColor(RED);
            resetAll.setOnClickListener(v ->
                    new AlertDialog.Builder(this)
                            .setTitle("Reset all templates?")
                            .setMessage("All 16 Quick Send "
                                    + "templates go back to the "
                                    + "stock texts. Your favourite "
                                    + "slot stays the favourite.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Reset all",
                                    (d, w) -> {
                                        quickTemplates =
                                                QuickTemplates
                                                        .defaults();
                                        saveQuickTemplates();
                                        toast("Templates reset to "
                                                + "defaults");
                                        showTab(2);
                                    })
                            .show());
            page.addView(resetAll);
        }
        return scroll;
    }

    /** Persist the edited template set (one prefs string). */
    private void saveQuickTemplates() {
        prefs.edit().putString("quickTemplates",
                QuickTemplates.encode(quickTemplates)).apply();
    }

    /**
     * Edit one Quick Send slot. Save validates (non-empty, max
     * QuickTemplates.MAX_BYTES UTF-8 bytes — the callsign/grid
     * is composed around it on air, 64 bytes total, and an
     * emoji counts as 4 bytes) and keeps the dialog
     * open with the reason when the text is not acceptable; a
     * long-but-legal text saves with a warning. Reset returns
     * this slot to its stock default, which also restores the
     * template-index send path for it.
     */
    private void editQuickTemplate(int index) {
        EditText input = new EditText(this);
        input.setText(quickTemplates[index]);
        input.setSelection(input.getText().length());
        input.setSingleLine(true);
        input.setTextColor(TEXT);
        input.setBackground(rounded(TILE, dp(10), LINE));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(4));
        body.addView(input);
        body.addView(text("Default: "
                + QuickTemplates.DEFAULTS[index]
                + "\nMax " + QuickTemplates.MAX_BYTES
                + " bytes on air — the callsign (and grid) is "
                + "added around it (64 bytes total), and an "
                + "emoji counts as 4 bytes, so keep it short.",
                13, MUTED));
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(String.format(Locale.US,
                        "Edit template %02d", index + 1))
                .setView(body)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null);
        if (!QuickTemplates.isStock(quickTemplates, index)) {
            builder.setNeutralButton("Reset to default", (d, w) -> {
                quickTemplates = QuickTemplates.resetSlot(
                        quickTemplates, index);
                saveQuickTemplates();
                toast("Template " + (index + 1) + " reset: "
                        + quickTemplates[index]);
                showTab(2);
            });
        }
        AlertDialog dialog = builder.create();
        dialog.show();
        // Own Save handling: an invalid text must not dismiss
        // the dialog and lose what the operator typed.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String text = input.getText().toString();
                    QuickTemplates.Validation validation =
                            QuickTemplates.validate(text);
                    if (validation != QuickTemplates.Validation.OK) {
                        toast(QuickTemplates
                                .validationMessage(validation));
                        return;
                    }
                    quickTemplates = QuickTemplates.withSlot(
                            quickTemplates, index, text);
                    saveQuickTemplates();
                    dialog.dismiss();
                    toast(QuickTemplates.isLong(text)
                            ? "Saved — long template: with "
                                    + "callsign/grid it may pass "
                                    + "64 bytes on air (emoji = 4)"
                            : "Template " + (index + 1)
                                    + " saved: "
                                    + quickTemplates[index]);
                    showTab(2);
                });
    }

    // ------------------------------------------------------------ Settings
    /**
     * Settings → Encryption (v0.2.21). One section, two key
     * homes, never mixed: Audio mode uses the app key (derived
     * key only in prefs, passphrase never stored); Monkey
     * Talkie mode uses the key in the radio (set via binary
     * JL1 sub-op 4, state read from the STATUS extension) and
     * the app does not encrypt app-side there.
     */
    private void buildEncryptionSection(LinearLayout page) {
        page.addView(sectionTitle("Encryption 🔒"));
        TextView warning = text(
                "⚠ WARNING: Encrypted traffic may not be allowed"
                + " on amateur, PMR or CB bands in many"
                + " countries. It is your responsibility to"
                + " check your local rules before switching"
                + " this on. Your callsign/identification stays"
                + " readable (header + prefix), both sides need"
                + " the same key, and a lost key means the"
                + " messages stay unreadable."
                + "\n\n⚠ WAARSCHUWING: Versleuteld verkeer is op"
                + " amateur-, PMR- of CB-banden in veel landen"
                + " mogelijk niet toegestaan. Het is jouw"
                + " verantwoordelijkheid om de lokale regels te"
                + " controleren voordat je dit aanzet. Je"
                + " callsign/identificatie blijft leesbaar"
                + " (header + prefix), beide kanten hebben"
                + " dezelfde sleutel nodig, en een verloren"
                + " sleutel betekent dat de berichten"
                + " onleesbaar blijven.",
                14, AMBER);
        warning.setPadding(dp(12), dp(10), dp(12), dp(10));
        warning.setBackground(rounded(TILE, dp(10), AMBER));
        page.addView(warning);
        page.addView(text(
                "⚠ Key derivation changed (8192 PBKDF2 rounds, "
                + "aligned with the fixed Monkey Talkie firmware): "
                + "a key set with an older build/firmware (50000 "
                + "rounds) no longer matches. Re-set the same "
                + "passphrase on BOTH sides (app key and/or radio "
                + "key) before using encryption."
                + "\n\n⚠ De sleutelafleiding is veranderd (8192 "
                + "PBKDF2-rondes, gelijk aan de herstelde Monkey "
                + "Talkie-firmware): een sleutel die met een "
                + "oudere build/firmware is gezet (50000 rondes) "
                + "past niet meer. Zet dezelfde passphrase opnieuw "
                + "aan BEIDE kanten (app-sleutel en/of "
                + "porto-sleutel) voordat je versleuteling "
                + "gebruikt.", 14, AMBER));

        if (connectionMode == 0) {
            page.addView(text("Audio mode: the app encrypts"
                    + " chat, CQ and Quick Send words with the"
                    + " app key below. Callsign/grid prefix and"
                    + " header stay readable; HELLO/beacon stay"
                    + " plain. Incoming encrypted messages open"
                    + " with the app key; without the matching"
                    + " key you see 🔒 Encrypted message."
                    + " Encrypted text is limited to about "
                    + Jl1Crypto.maxWordsBytes(encPrefix(false))
                    + " bytes with your current prefix (emoji"
                    + " count as 4 bytes) — longer messages are"
                    + " refused, never cut off.", 14, MUTED));
            Button toggle = actionButton(encEnabled
                    ? "App encryption: ON — tap to turn off"
                    : "App encryption: OFF — tap to turn on");
            toggle.setOnClickListener(v -> {
                if (!encEnabled && encKey == null) {
                    toast("Set an app key first (below), then"
                            + " turn encryption on");
                    return;
                }
                encEnabled = !encEnabled;
                prefs.edit().putBoolean("encEnabled", encEnabled)
                        .apply();
                setStatus(encEnabled
                        ? "🔒 App encryption on (Audio mode)"
                        : "App encryption off");
                showTab(TAB_SETTINGS);
            });
            page.addView(toggle);
            page.addView(text(encKey == null
                    ? "App key: not set"
                    : "App key: set (passphrase is not stored;"
                            + " only the derived key is kept on"
                            + " this phone)", 13, MUTED));
            EditText passInput = maskedPassphraseInput(
                    "Passphrase — same on both sides");
            page.addView(passInput);
            Button setKey = actionButton(encDeriving
                    ? "Deriving app key…" : "Set app key");
            setKey.setEnabled(!encDeriving);
            setKey.setOnClickListener(v -> {
                if (encDeriving) return;
                String pass = passInput.getText().toString();
                if (pass.isEmpty()) {
                    toast("Type a passphrase first");
                    return;
                }
                passInput.setText("");
                encDeriving = true;
                setKey.setEnabled(false);
                setKey.setText("Deriving app key…");
                setStatus("🔒 Deriving app key…");
                // PBKDF2 (Jl1Crypto.PBKDF2_ITERATIONS rounds)
                // ALWAYS off the UI thread: on an old phone the
                // derivation would freeze the UI (and risk an
                // ANR) if it ran here. One derivation at a
                // time; the button stays disabled until done.
                new Thread(() -> {
                    byte[] key = Jl1Crypto.deriveKey(pass);
                    ui.post(() -> {
                        encDeriving = false;
                        encKey = key;
                        prefs.edit().putString("encKeyHex",
                                Jl1Crypto.toHex(key)).apply();
                        synchronized (session) {
                            session.setEncryptionKey(encKey);
                        }
                        toast("🔒 App key set");
                        setStatus("🔒 App key set — turn app"
                                + " encryption on above to send"
                                + " encrypted");
                        showTab(TAB_SETTINGS);
                    });
                }, "jl1-kdf").start();
            });
            page.addView(setKey);
            if (encKey != null) {
                Button clearKey = actionButton("Clear app key");
                clearKey.setOnClickListener(v ->
                        new AlertDialog.Builder(this)
                                .setTitle("Clear app key?")
                                .setMessage("Encrypted messages"
                                        + " can no longer be read"
                                        + " or sent in Audio mode"
                                        + " until you set the same"
                                        + " passphrase again."
                                        + " Encryption turns off.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Clear key",
                                        (d, w) -> {
                                            encKey = null;
                                            encEnabled = false;
                                            prefs.edit()
                                                    .remove("encKeyHex")
                                                    .putBoolean(
                                                            "encEnabled",
                                                            false)
                                                    .apply();
                                            synchronized (session) {
                                                session.setEncryptionKey(
                                                        null);
                                            }
                                            toast("App key cleared");
                                            showTab(TAB_SETTINGS);
                                        })
                                .show());
                page.addView(clearKey);
            }
        } else {
            page.addView(text("Monkey Talkie mode: encryption"
                    + " and the key live in the radio — the app"
                    + " does not encrypt app-side and the app"
                    + " key is not used here. Set the radio key"
                    + " below; the passphrase goes over Bluetooth"
                    + " to the radio, which keeps only the"
                    + " derived key. The app does not store it.",
                    14, MUTED));
            String radioEnc = !bt.isReady()
                    ? "Radio ENC: unknown — connect the Monkey"
                            + " Talkie first"
                    : radioStatus == null
                            ? "Radio ENC: unknown — waiting for"
                                    + " radio status"
                            : "Radio ENC: "
                                    + radioStatus.encLine()
                                            .replace("radio ENC ",
                                                    "");
            page.addView(text(radioEnc, 15, TEXT));
            boolean radioOn = radioStatus != null
                    && radioStatus.encKnown && radioStatus.encOn;
            Button toggle = actionButton(radioOn
                    ? "Radio encryption: ON — tap to turn off"
                    : "Radio encryption: OFF/unknown — tap to"
                            + " turn on");
            toggle.setOnClickListener(v -> {
                if (!bt.isReady()) {
                    toast("Connect the Monkey Talkie first"
                            + " (Settings → Connection)");
                    return;
                }
                boolean target = !radioOn;
                new AlertDialog.Builder(this)
                        .setTitle(target
                                ? "Turn radio encryption ON?"
                                : "Turn radio encryption OFF?")
                        .setMessage("This changes the encryption"
                                + " setting in the Monkey Talkie"
                                + " itself (key in the radio is"
                                + " kept). Both sides need the"
                                + " same key to read each other."
                                + " Check your local rules — see"
                                + " the warning above.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton(target ? "Turn ON"
                                        : "Turn OFF",
                                (d, w) -> setRadioEncryption(
                                        target, null))
                        .show();
            });
            page.addView(toggle);
            EditText passInput = maskedPassphraseInput(
                    "Passphrase for the radio — same on both sides");
            page.addView(passInput);
            Button setRadioKey = actionButton(ferrite.isSettingKey()
                    ? "Setting key in radio…" : "Set key in radio");
            setRadioKey.setEnabled(!ferrite.isSettingKey());
            setRadioKey.setOnClickListener(v -> {
                if (!bt.isReady()) {
                    toast("Connect the Monkey Talkie first"
                            + " (Settings → Connection)");
                    return;
                }
                String pass = passInput.getText().toString();
                if (pass.isEmpty()) {
                    toast("Type a passphrase first");
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Set key in radio?")
                        .setMessage("The passphrase is sent over"
                                + " Bluetooth to the Monkey"
                                + " Talkie and stored there as a"
                                + " derived key; the app does not"
                                + " keep it. Radio encryption"
                                + " turns ON with this key. The"
                                + " other side needs the same"
                                + " passphrase.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Set key in radio",
                                (d, w) -> {
                                    passInput.setText("");
                                    setRadioEncryption(true, pass);
                                })
                        .show();
            });
            page.addView(setRadioKey);
            page.addView(text(encKey == null
                    ? "App key: not set (only used in Audio"
                            + " mode)"
                    : "App key: set for Audio mode — not used"
                            + " in Monkey Talkie mode", 13, MUTED));
        }
    }

    /** Masked passphrase field, styled like the other inputs. */
    private EditText maskedPassphraseInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setBackground(rounded(TILE, dp(10), LINE));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        return input;
    }

    /**
     * Binary JL1 sub-op 4 to the radio, then re-read STATUS so
     * Settings shows the radio's own ENC state (never a guess).
     * passphrase null/empty keeps the key in the radio.
     *
     * <p>With a passphrase this is the long key-set: fixed
     * firmware answers sub-op 4 immediately and derives in
     * chunks; FerriteClient polls STATUS and shows
     * "setting key… %" until deriving clears (capped by
     * KEY_SET_TIMEOUT_MS), then this callback re-reads STATUS
     * once. Field bug 2026-12-25: the radio reset during the
     * old derivation; on interruption the app reconnects once
     * and checks ENC — never resends the passphrase.
     * FerriteClient owns that recovery; here an interrupted
     * key-set only reports and refreshes.
     */
    private void setRadioEncryption(boolean on, String passphrase) {
        boolean keySet = passphrase != null
                && !passphrase.isEmpty();
        if (ferrite.isSettingKey()) {
            toast("Already setting key in radio… "
                    + "wait for it to finish");
            return;
        }
        setStatus(keySet
                ? "🔒 Setting key in radio… this can take a "
                        + "while (radio derives the key) — "
                        + "keep the phone close"
                : "Setting radio encryption…");
        ferrite.jl1SetEncryption(on, passphrase, (status, output) ->
                ui.post(() -> {
                    if (status
                            == FerriteClient
                                    .STATUS_KEY_SET_INTERRUPTED) {
                        // Radio reset / still deriving: recovery
                        // (one reconnect + one ENC check) is
                        // already armed in FerriteClient. Do not
                        // queue a STATUS now and do not resend.
                        String msg = output == null
                                || output.trim().isEmpty()
                                ? "Key-set interrupted — will "
                                        + "check the radio ENC "
                                        + "state after reconnect"
                                : output.trim();
                        toast(msg);
                        setStatus(msg);
                        if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
                        return;
                    }
                    if (status == FerriteLink.STATUS_OK) {
                        toast(on ? "🔒 Radio encryption on"
                                : "Radio encryption off");
                        setStatus(on
                                ? "🔒 Radio encryption on (key in"
                                        + " radio)"
                                : "Radio encryption off");
                    } else {
                        String msg = "Radio encryption not set: "
                                + (output == null
                                        || output.trim().isEmpty()
                                        ? FerriteLink.statusName(
                                                status)
                                        : output.trim());
                        toast(msg);
                        setStatus(msg);
                    }
                    ferrite.jl1Status((s2, o2) -> ui.post(() -> {
                        if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
                    }));
                }));
    }

    // ------------------------------------------------------------ BBS tab
    /**
     * BBS tab, two clearly separate clients (v0.2.24):
     * 1. BBS via JL1 radio (gateway) — primary: visitor in
     *    the public JungleBBS room through a gateway
     *    station (a member's JungleLink Studio + radio at
     *    the home station), frames over JL1, one-use HTTPS
     *    grants from the login below. Public only, no
     *    private mail, ENC must be off. See BbsRadio.
     * 2. BBS via internet — the v0.2.23 internet client:
     *    log in with the DX Jungle website account and
     *    drive the full BBS terminal (B/M/O/L/H/Q, AREA,
     *    READ, POST, SEND …). Server default
     *    https://dxjungle.nl; a home server works too.
     *    Signal Reporter uses the same login.
     */
    private View buildBbsTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ape = new ImageView(this);
        ape.setImageResource(R.drawable.aap_thumb);
        titleRow.addView(ape, new LinearLayout.LayoutParams(
                dp(40), dp(40)));
        TextView title = text(" JungleBBS", 20, GREEN);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(title);
        page.addView(titleRow);
        page.addView(text("Public room via JL1 radio, or the "
                + "full BBS via internet — two separate "
                + "clients · by DXJungle.nl 🍌",
                13, MUTED));

        buildRadioBbsSection(page);

        page.addView(sectionTitle(
                "🌐 BBS via internet (separate)"));
        page.addView(text("The full JungleBBS over the "
                + "internet — bulletins, mail, who is on. "
                + "Separate from the radio room above: the "
                + "public room needs no login at all. This "
                + "login is only for the internet BBS (and "
                + "the optional legacy grant route).", 13, MUTED));
        page.addView(sectionTitle("Server"));
        EditText serverInput = bbsField(
                prefs.getString("bbsServer",
                        BbsClient.DEFAULT_BASE_URL),
                "https://dxjungle.nl");
        serverInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        page.addView(serverInput);
        TextView cleartextWarning = text("", 13, AMBER);
        page.addView(cleartextWarning);
        Runnable refreshWarning = () -> {
            String normalized = BbsClient.normalizeBaseUrl(
                    serverInput.getText().toString());
            if (normalized == null) {
                cleartextWarning.setText("⚠ That server "
                        + "address does not look right yet.");
            } else if (BbsClient.isCleartext(normalized)) {
                cleartextWarning.setText("⚠ Plain HTTP: your "
                        + "password crosses the network "
                        + "unencrypted. Only use this for your "
                        + "own home server on your LAN"
                        + (BbsClient.isLocalHost(normalized)
                                ? "." : " — this address is not "
                                        + "on a local network!"));
            } else {
                cleartextWarning.setText("");
            }
        };
        serverInput.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence s, int a, int b, int c) { }
                    @Override public void onTextChanged(
                            CharSequence s, int a, int b, int c) {
                        refreshWarning.run();
                    }
                    @Override public void afterTextChanged(
                            android.text.Editable s) { }
                });
        refreshWarning.run();
        page.addView(text("Home server? Switch it on, then "
                + "enter its address here, e.g. "
                + "http://192.168.1.10:8080 — same DX Jungle "
                + "login as the website.", 13, MUTED));

        page.addView(text("Username", 13, MUTED));
        EditText userInput = bbsField(
                prefs.getString("bbsUser", ""), "DX Jungle username");
        page.addView(userInput);
        page.addView(text("Password", 13, MUTED));
        boolean remember = prefs.getBoolean("bbsRemember", false)
                && bbsSecrets.hasRemembered();
        EditText passInput = bbsField(
                remember ? bbsSecrets.remembered() : "",
                "DX Jungle password");
        passInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        page.addView(passInput);
        CheckBox rememberBox = new CheckBox(this);
        rememberBox.setText("Remember password on this phone "
                + "(encrypted, Android Keystore)");
        rememberBox.setTextColor(TEXT);
        rememberBox.setChecked(remember);
        rememberBox.setOnCheckedChangeListener((v, checked) -> {
            if (!checked) {
                bbsSecrets.clear();
                prefs.edit().putBoolean("bbsRemember", false)
                        .apply();
            }
        });
        page.addView(rememberBox);

        LinearLayout loginRow = new LinearLayout(this);
        loginRow.setOrientation(LinearLayout.HORIZONTAL);
        bbsLoginButton = actionButton(bbsClient != null
                && bbsClient.hasSession()
                ? "Reconnect" : "Login");
        bbsLoginButton.setOnClickListener(v -> bbsLogin(
                serverInput.getText().toString(),
                userInput.getText().toString(),
                passInput.getText().toString(),
                rememberBox.isChecked()));
        LinearLayout.LayoutParams loginLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        loginLp.rightMargin = dp(8);
        loginRow.addView(bbsLoginButton, loginLp);
        Button logout = actionButton("Logout");
        logout.setOnClickListener(v -> bbsLogout(passInput,
                rememberBox));
        loginRow.addView(logout, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(loginRow);

        bbsStatusView = text(bbsStatusText, 14, GREEN2);
        bbsStatusView.setPadding(0, dp(8), 0, dp(4));
        page.addView(bbsStatusView);

        // Quick commands + Signal Reporter.
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] quick = {"B", "M", "O", "L", "H", "Q"};
        String[] quickLabels = {"B", "M", "O", "L", "H", "Q"};
        for (int i = 0; i < quick.length; i++) {
            final String cmd = quick[i];
            Button b = chip(quickLabels[i], false);
            b.setOnClickListener(v -> bbsSendCommand(cmd));
            quickRow.addView(b);
        }
        page.addView(quickRow);
        page.addView(text("B bulletins · M mail · O who is on "
                + "· L last callers · H help · Q bye", 12, MUTED));
        Button reporter = actionButton("📡 Signal Reporter "
                + "(latest PSK spots)");
        reporter.setOnClickListener(v -> bbsSignalReporter());
        page.addView(reporter);

        // Terminal: monospace, bounded scrollback.
        bbsTerminalScroll = new ScrollView(this);
        bbsTerminalScroll.setBackground(rounded(TILE, dp(10), LINE));
        bbsTerminalView = text(bbsTerminal.length() == 0
                ? "JungleBBS terminal — log in to connect.\n"
                        + "Commands: B M U O L F N G S H Q, "
                        + "AREA, LIST, READ <id>, POST, "
                        + "REPLY <id>, SEND. While writing, "
                        + "a line with just . saves, "
                        + "/cancel aborts."
                : bbsTerminal.toString(), 13, TEXT);
        bbsTerminalView.setTypeface(Typeface.MONOSPACE);
        bbsTerminalView.setTextIsSelectable(true);
        bbsTerminalView.setPadding(dp(10), dp(8), dp(10), dp(8));
        bbsTerminalScroll.addView(bbsTerminalView);
        LinearLayout.LayoutParams termLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(320));
        termLp.topMargin = dp(8);
        page.addView(bbsTerminalScroll, termLp);
        bbsTerminalScroll.post(() -> bbsTerminalScroll
                .fullScroll(View.FOCUS_DOWN));

        bbsPromptView = text(bbsPrompt, 13, AMBER);
        bbsPromptView.setTypeface(Typeface.MONOSPACE);
        page.addView(bbsPromptView);

        LinearLayout cmdRow = new LinearLayout(this);
        cmdRow.setOrientation(LinearLayout.HORIZONTAL);
        cmdRow.setGravity(Gravity.CENTER_VERTICAL);
        bbsCommandInput = bbsField("", "BBS command, e.g. B");
        bbsCommandInput.setSingleLine(true);
        bbsCommandInput.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_ACTION_SEND);
        bbsCommandInput.setOnEditorActionListener((v, actionId,
                event) -> {
            bbsSendCommandFromInput();
            return true;
        });
        LinearLayout.LayoutParams cmdLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cmdLp.rightMargin = dp(8);
        cmdRow.addView(bbsCommandInput, cmdLp);
        Button send = chip("Send", true);
        send.setOnClickListener(v -> bbsSendCommandFromInput());
        cmdRow.addView(send);
        page.addView(cmdRow);

        page.addView(text("Internet client for the JungleBBS "
                + "on dxjungle.nl / your home server. The "
                + "radio client above is separate: public "
                + "room only, through a gateway station. "
                + "Credits: DX Jungle · DXJungle.nl", 12, MUTED));
        return scroll;
    }

    // -------------------------------------- BBS via JL1 radio
    /**
     * Radio section of the BBS tab (v0.2.24): gateway field
     * (login@CALL accepted), own TX identity, Connect via
     * radio, terminal, command input + LIST/HELP/POST/MORE/
     * BYE quick buttons. Public room only; ENC must be off.
     */
    private void buildRadioBbsSection(LinearLayout page) {
        page.addView(sectionTitle(
                "📻 BBS via Monkey Talkie (gateway)"));
        page.addView(text("Public room via the ether — "
                + "offgrid, no login needed. Connect goes "
                + "straight over JL1 radio to a gateway "
                + "station (a member's JungleLink Studio + "
                + "radio at the home station, gateway "
                + "switched on): the room sees your station "
                + "and you can read and leave messages "
                + "(POST). Your Monkey Talkie keys itself "
                + "on its JL1 frequency (usually 434.750 FM, "
                + "same as the gateway). Everything is "
                + "public — anyone listening can read it; "
                + "no private mail, and your callsign is a "
                + "claim, not a login. ENC must be off.",
                13, MUTED));
        bbsRadioIdentityView = text("", 14, GREEN2);
        page.addView(bbsRadioIdentityView);
        refreshBbsRadioIdentity();
        if (connectionMode == 1 && bt.isReady()
                && !ferrite.hasJl1Bbs()) {
            page.addView(text("⚠ This Monkey Talkie firmware "
                    + "is too old for BBS via radio: update "
                    + "it to a JL1 Chat Edition with JL1 BBS "
                    + "frames (caps bit 16), then reconnect. "
                    + "Nothing is sent meanwhile.", 14, AMBER));
        }
        page.addView(text("Gateway radio ID / DX Jungle ID "
                + "(e.g. login@19XX01)", 13, MUTED));
        bbsRadioGatewayInput = bbsField(
                prefs.getString("bbsRadioGateway", ""),
                "login@19XX01");
        bbsRadioGatewayInput.setSingleLine(true);
        page.addView(bbsRadioGatewayInput);
        bbsLegacyGrantBox = new CheckBox(this);
        bbsLegacyGrantBox.setText("Legacy online grant "
                + "instead (optional, needs internet "
                + "login below)");
        bbsLegacyGrantBox.setTextColor(TEXT);
        bbsLegacyGrantBox.setChecked(prefs.getBoolean(
                "bbsLegacyGrant", false));
        bbsLegacyGrantBox.setOnCheckedChangeListener(
                (v, checked) -> {
                    // Toggling the route mid-connect used to
                    // leave a public session pending under a
                    // ticked legacy box (confusing state).
                    // The box is disabled while pending (see
                    // refreshBbsRadioUi); this guard covers
                    // any race: revert, do not persist.
                    if (bbsRadioSession.pending()
                            || bbsPublicSession.active()
                            || bbsRadioBusy) {
                        boolean keep = prefs.getBoolean(
                                "bbsLegacyGrant", !checked);
                        if (bbsLegacyGrantBox.isChecked()
                                != keep) {
                            bbsLegacyGrantBox
                                    .setChecked(keep);
                        }
                        return;
                    }
                    prefs.edit().putBoolean(
                            "bbsLegacyGrant", checked)
                            .apply();
                });
        page.addView(bbsLegacyGrantBox);
        LinearLayout connectRow = new LinearLayout(this);
        connectRow.setOrientation(LinearLayout.HORIZONTAL);
        bbsRadioConnectButton = actionButton(
                bbsRadioSession.connected
                        ? "Disconnect (BYE)"
                        : "Connect via Monkey Talkie");
        bbsRadioConnectButton.setOnClickListener(v -> {
            if (bbsPublicSession.connected()) {
                bbsPublicCommand("BYE");
            } else if (bbsRadioSession.connected) {
                bbsRadioRequest("close", "");
            } else if (bbsLegacyGrant()) {
                bbsRadioRequest("connect", "");
            } else {
                bbsPublicConnect();
            }
        });
        LinearLayout.LayoutParams connectLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        connectLp.rightMargin = dp(8);
        connectRow.addView(bbsRadioConnectButton, connectLp);
        bbsGatewaysButton = actionButton("Active gateways");
        bbsGatewaysButton.setOnClickListener(
                v -> bbsRadioListGateways());
        connectRow.addView(bbsGatewaysButton,
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        page.addView(connectRow);

        bbsRadioStatusView = text(bbsRadioStatusText, 14,
                GREEN2);
        bbsRadioStatusView.setPadding(0, dp(8), 0, dp(4));
        page.addView(bbsRadioStatusView);

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] quick = {"LIST", "HELP", "POST", "MORE",
                "BYE"};
        bbsRadioQuickButtons.clear();
        for (String cmd : quick) {
            Button b = chip(cmd, false);
            b.setOnClickListener(v -> {
                // Public room: POST <text> is one command,
                // so prefill instead of sending bare POST.
                if ("POST".equals(cmd)
                        && bbsPublicSession.connected()
                        && bbsRadioCommandInput != null) {
                    bbsRadioCommandInput.setText("POST ");
                    bbsRadioCommandInput.setSelection(5);
                    bbsRadioCommandInput.requestFocus();
                    setBbsRadioStatus("Type your message "
                            + "after POST, then Send — it "
                            + "stays in the public room");
                } else {
                    bbsRadioCommand(cmd);
                }
            });
            bbsRadioQuickButtons.put(cmd, b);
            quickRow.addView(b);
        }
        page.addView(quickRow);
        page.addView(text("LIST bulletins · POST new message "
                + "(subject, lines, single . saves, /cancel "
                + "aborts) · READ <id> · REPLY <id> · AREA "
                + "GENERAL · MORE next part · BYE disconnect",
                12, MUTED));

        bbsRadioTerminalScroll = new ScrollView(this);
        bbsRadioTerminalScroll.setBackground(
                rounded(TILE, dp(10), LINE));
        bbsRadioTerminalView = text(
                bbsRadioTerminal.length() == 0
                        ? "JUNGLE PUBLIC ROOM — not connected "
                                + "yet, no login needed.\n"
                                + "1. Gateway station on, same "
                                + "frequency, ENC off.\n"
                                + "2. Enter the gateway ID "
                                + "(login@19XX01-1) and tap "
                                + "Connect via Monkey Talkie.\n"
                                + "3. LIST / READ / POST — leave "
                                + "a message for the station."
                        : bbsRadioTerminal.toString(),
                13, TEXT);
        bbsRadioTerminalView.setTypeface(Typeface.MONOSPACE);
        bbsRadioTerminalView.setTextIsSelectable(true);
        bbsRadioTerminalView.setPadding(dp(10), dp(8),
                dp(10), dp(8));
        bbsRadioTerminalScroll.addView(bbsRadioTerminalView);
        LinearLayout.LayoutParams termLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(280));
        termLp.topMargin = dp(8);
        page.addView(bbsRadioTerminalScroll, termLp);
        bbsRadioTerminalScroll.post(() -> bbsRadioTerminalScroll
                .fullScroll(View.FOCUS_DOWN));

        bbsRadioPromptView = text(bbsRadioSession.prompt, 13,
                AMBER);
        bbsRadioPromptView.setTypeface(Typeface.MONOSPACE);
        page.addView(bbsRadioPromptView);

        LinearLayout cmdRow = new LinearLayout(this);
        cmdRow.setOrientation(LinearLayout.HORIZONTAL);
        cmdRow.setGravity(Gravity.CENTER_VERTICAL);
        bbsRadioCommandInput = bbsField("",
                "BBS command, e.g. LIST");
        bbsRadioCommandInput.setSingleLine(true);
        bbsRadioCommandInput.setImeOptions(
                android.view.inputmethod.EditorInfo
                        .IME_ACTION_SEND);
        bbsRadioCommandInput.setOnEditorActionListener(
                (v, actionId, event) -> {
                    bbsRadioCommandFromInput();
                    return true;
                });
        LinearLayout.LayoutParams cmdLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cmdLp.rightMargin = dp(8);
        cmdRow.addView(bbsRadioCommandInput, cmdLp);
        Button send = chip("Send", true);
        send.setOnClickListener(
                v -> bbsRadioCommandFromInput());
        cmdRow.addView(send);
        page.addView(cmdRow);
        refreshBbsRadioUi();
    }

    /** Own TX identity for BBS via radio ("" = unknown). */
    private String bbsRadioIdentity() {
        if (connectionMode == 1) {
            return radioStatus != null
                    && radioStatus.identityKnown
                    ? Jl1Protocol.normalizeIdentity(
                            radioStatus.identity)
                    : "";
        }
        return Jl1Protocol.normalizeIdentity(callsign);
    }

    private void refreshBbsRadioIdentity() {
        if (bbsRadioIdentityView == null) return;
        String identity = bbsRadioIdentity();
        String mode = connectionMode == 1
                ? "Monkey Talkie (Bluetooth)"
                : "Audio (phone mic/speaker)";
        String enc = "";
        if (connectionMode == 1) {
            enc = radioStatus != null && radioStatus.encKnown
                    ? (radioStatus.encOn
                            ? "\n⚠ ENC is ON in the radio — "
                                    + "BBS needs ENC off "
                                    + "(public room)"
                            : " · ENC off ✓")
                    : " · ENC state unknown (radio refuses "
                            + "BBS while ENC is on)";
        } else if (encEnabled) {
            enc = "\n⚠ ENC is ON — BBS via radio needs "
                    + "ENC off (public room)";
        }
        bbsRadioIdentityView.setText("Your TX identity: "
                + (identity.isEmpty()
                        ? (connectionMode == 1
                                ? "unknown — connect the "
                                        + "Monkey Talkie"
                                : "not set — Settings → "
                                        + "Callsign")
                        : identity)
                + " · " + mode + enc);
    }

    /**
     * Why BBS via radio cannot start now, or "" when it
     * can. Every refusal is shown where the user tapped.
     */
    /** Legacy online-grant route explicitly ticked? */
    private boolean bbsLegacyGrant() {
        return bbsLegacyGrantBox != null
                ? bbsLegacyGrantBox.isChecked()
                : prefs.getBoolean("bbsLegacyGrant", false);
    }

    /**
     * Why BBS via radio cannot start now, or "" when it
     * can. The public offgrid room (default) never needs
     * an internet login/grant/pairing — only Monkey
     * Talkie mode, connected radio, BBS caps, ENC off and
     * a known TX identity (BbsPublic.blockReason). The
     * login check exists only on the explicit legacy
     * grant route.
     */
    private String bbsRadioBlockReason() {
        boolean encOn = connectionMode == 1
                ? radioStatus != null && radioStatus.encKnown
                        && radioStatus.encOn
                : encEnabled;
        String block = BbsPublic.blockReason(
                connectionMode == 1,
                connectionMode == 1 && bt.isReady(),
                connectionMode == 1 && ferrite.hasJl1Bbs(),
                encOn, bbsRadioIdentity());
        if (!block.isEmpty()) return block;
        if (bbsLegacyGrant()
                && (bbsClient == null
                        || !bbsClient.isLoggedIn())) {
            return "Legacy grant route: log in first "
                    + "(BBS tab, internet section below) — "
                    + "or untick it and use the public "
                    + "room, which needs no login.";
        }
        return "";
    }

    /** "● Connected · gateway 19XX01 · session …" state line. */
    private String bbsRadioStateLine() {
        BbsLink.State state =
                bbsRadioSession.state(bbsRadioTimedOut);
        StringBuilder sb = new StringBuilder(state.label());
        if (bbsPublicSession.active()) {
            sb.append(" · Public room · no login needed");
            if (!bbsPublicSession.station().isEmpty()) {
                sb.append(" · station ")
                        .append(bbsPublicSession.station());
            }
        }
        if (!bbsRadioSession.gateway.isEmpty()
                && (bbsRadioSession.connected
                        || bbsRadioSession.pending())) {
            sb.append(" · gateway ")
                    .append(bbsRadioSession.gateway);
        }
        if (bbsRadioSession.connected
                && !bbsPublicSession.active()
                && !bbsRadioSession.link.isEmpty()) {
            sb.append(" · session ")
                    .append(bbsRadioSession.link.length() > 8
                            ? bbsRadioSession.link.substring(0, 8)
                                    + "…"
                            : bbsRadioSession.link);
        }
        if (bbsRadioSession.more) sb.append(" · MORE ready");
        return sb.toString();
    }

    private void setBbsRadioStatus(String status) {
        bbsRadioStatusText = status;
        if (bbsRadioStatusView != null) {
            bbsRadioStatusView.setText(bbsRadioStateLine()
                    + "\n" + status);
        }
    }

    private void bbsRadioAppend(String text) {
        if (text == null || text.isEmpty()) return;
        if (bbsRadioTerminal.length() > 0
                && bbsRadioTerminal.charAt(
                        bbsRadioTerminal.length() - 1)
                        != '\n') {
            bbsRadioTerminal.append('\n');
        }
        bbsRadioTerminal.append(text);
        if (bbsRadioTerminal.length() > 60000) {
            bbsRadioTerminal.delete(0,
                    bbsRadioTerminal.length() - 50000);
        }
        if (bbsRadioTerminalView != null) {
            bbsRadioTerminalView.setText(
                    bbsRadioTerminal.toString());
            if (bbsRadioTerminalScroll != null) {
                bbsRadioTerminalScroll.post(
                        () -> bbsRadioTerminalScroll
                                .fullScroll(View.FOCUS_DOWN));
            }
        }
    }

    private void refreshBbsRadioUi() {
        boolean pending = bbsRadioSession.pending()
                || bbsRadioBusy;
        boolean routeLocked = pending
                || bbsPublicSession.active()
                || bbsRadioSession.connected;
        if (bbsLegacyGrantBox != null) {
            bbsLegacyGrantBox.setEnabled(!routeLocked);
            bbsLegacyGrantBox.setAlpha(
                    routeLocked ? 0.45f : 1f);
        }
        if (bbsGatewaysButton != null) {
            bbsGatewaysButton.setEnabled(!routeLocked);
            bbsGatewaysButton.setAlpha(
                    routeLocked ? 0.45f : 1f);
        }
        if (bbsRadioConnectButton != null) {
            bbsRadioConnectButton.setText(
                    bbsRadioSession.connected
                            ? "Disconnect (BYE)"
                            : pending
                                    ? "Connecting…"
                                    : "Connect via Monkey Talkie");
            bbsRadioConnectButton.setEnabled(!pending
                    || bbsRadioSession.connected);
        }
        // Quick commands follow the session: LIST/HELP/POST/
        // BYE need a live link, MORE only when the gateway
        // said there is a next part, nothing while waiting.
        for (java.util.Map.Entry<String, Button> e
                : bbsRadioQuickButtons.entrySet()) {
            boolean enabled = bbsRadioSession.connected
                    && !pending
                    && (!"MORE".equals(e.getKey())
                            || bbsRadioSession.more
                            || bbsPublicSession.active());
            e.getValue().setEnabled(enabled);
            e.getValue().setAlpha(enabled ? 1f : 0.45f);
        }
        if (bbsRadioCommandInput != null) {
            bbsRadioCommandInput.setEnabled(
                    bbsRadioSession.connected && !pending);
            bbsRadioCommandInput.setHint(
                    bbsRadioSession.connected
                            ? "BBS command, e.g. LIST"
                            : "Connect via Monkey Talkie first");
        }
        if (bbsRadioPromptView != null) {
            bbsRadioPromptView.setText(bbsRadioSession.connected
                    ? bbsRadioSession.prompt
                            + (bbsRadioSession.more
                                    ? "  (MORE = next part)" : "")
                    : "");
        }
        if (bbsRadioStatusView != null) {
            bbsRadioStatusView.setText(bbsRadioStateLine()
                    + "\n" + bbsRadioStatusText);
        }
        refreshBbsRadioIdentity();
    }

    /** Forget the radio visit (mode/identity/logout/stop). */
    private void resetBbsRadio(String why) {
        bbsTxPollGen++;
        synchronized (bbsRadioLock) {
            if (bbsRadioTransport != null) {
                bbsRadioTransport.cancel();
            }
            bbsRadioTransport = null;
            bbsRadioTransportKey = "";
            boolean wasActive = bbsRadioSession.connected
                    || bbsRadioSession.pending()
                    || bbsPublicSession.active();
            bbsRadioSession.reset();
            bbsPublicSession.reset();
            if (wasActive && why != null && !why.isEmpty()) {
                ui.post(() -> {
                    setBbsRadioStatus(why);
                    bbsRadioAppend("— " + why + " —");
                    refreshBbsRadioUi();
                });
            }
        }
    }

    /**
     * Transport for the current mode + TX identity, created
     * on demand. Audio: 180-byte fragments through the TX
     * queue (manual PTT/VOX as chat). Bluetooth: sub-op 5
     * frames through the radio, which ACKs incoming 0xC
     * itself; fragment size follows the BLE MTU (32 bytes
     * below MTU 100 — field 2026-12-26: MTU 23, 64-byte
     * fragments garbled over Bluetooth on every attempt).
     */
    private BbsRadio.Transport bbsRadioTransport() {
        String identity = bbsRadioIdentity();
        int fragSize = connectionMode == 1
                ? BbsRadio.fragmentSizeForMtu(bt.mtu())
                : BbsRadio.MAX_FRAGMENT;
        String key = connectionMode + "|" + identity
                + "|" + fragSize;
        synchronized (bbsRadioLock) {
            if (bbsRadioTransport != null
                    && key.equals(bbsRadioTransportKey)) {
                return bbsRadioTransport;
            }
            final boolean btMode = connectionMode == 1;
            BbsRadio.Transport transport =
                    new BbsRadio.Transport(identity,
                            fragSize,
                            (frame, type, dst, msgId,
                                    fragIndex) -> {
                                if (btMode) {
                                    sendBbsFrameBt(frame, type,
                                            dst, msgId,
                                            fragIndex);
                                } else {
                                    sendBbsFrameAudio(frame,
                                            type, dst, msgId,
                                            fragIndex);
                                }
                            },
                            new BbsRadio.Transport.Events() {
                                @Override public void onMessage(
                                        String from, int type,
                                        String text,
                                        int msgId) {
                                    ui.post(() ->
                                            bbsRadioReceived(
                                                    from, type,
                                                    text));
                                }
                                @Override public void onDelivery(
                                        int msgId, boolean ok) {
                                    if (ok) {
                                        ui.post(() ->
                                                bbsTxDelivered());
                                    }
                                }
                                @Override
                                public void onDeliveryFailed(
                                        int msgId, int fragIndex,
                                        int fragCount,
                                        int attempts) {
                                    ui.post(() ->
                                            bbsTxDeliveryFailed(
                                                    fragIndex,
                                                    fragCount,
                                                    attempts));
                                }
                                @Override
                                public void onAckFragment(
                                        int msgId, int fragIndex,
                                        int fragCount) {
                                    ui.post(() ->
                                            bbsTxAckFragment(
                                                    fragIndex,
                                                    fragCount));
                                }
                                @Override public void onProgress(
                                        int msgId, int fragIndex,
                                        int fragCount,
                                        int attempt,
                                        int maxAttempts) {
                                    ui.post(() ->
                                            bbsTxProgress(
                                                    fragIndex,
                                                    fragCount,
                                                    attempt,
                                                    maxAttempts));
                                }
                            });
            transport.setAckInbound(!btMode);
            bbsRadioTransport = transport;
            bbsRadioTransportKey = key;
            return transport;
        }
    }

    private String txHintBbs() {
        return connectionMode == 1
                ? "radio keys itself"
                : txHint();
    }

    // ---- BBS TX honesty (v0.2.28): status + terminal per
    // fragment/attempt. Link STATUS_OK = TX-queue
    // acceptance only; tx-status byte 0/1/2/3/4 and the
    // gateway ACK (0xD) are reported as separate stages.
    // Text builders live in BbsRadio (host-tested).

    /** Label one outbound BBS message for TX reporting. */
    private void bbsTxBegin(String label, String gateway,
                            boolean publicRoom) {
        bbsTxLabel = label;
        bbsTxGateway = gateway;
        bbsTxPublicRoom = publicRoom;
        bbsTxOutcome = BbsRadio.TX_OUTCOME_UNKNOWN;
        bbsTxRefusedReason = "";
        bbsTxLastReported = -2;
        bbsTxPollGen++;
    }

    private void bbsTxProgress(int fragIndex, int fragCount,
                               int attempt,
                               int maxAttempts) {
        bbsTxFragIndex = fragIndex;
        bbsTxFragCount = fragCount;
        bbsTxAttempt = attempt;
        bbsTxOutcome = BbsRadio.TX_OUTCOME_UNKNOWN;
        bbsTxRefusedReason = "";
        bbsTxLastReported = -2;
        bbsTxPollGen++; // previous attempt's poll is stale
        String text = BbsRadio.txHandingText(bbsTxLabel,
                fragIndex, fragCount, attempt, maxAttempts,
                bbsTxGateway);
        bbsRadioAppend("· " + text);
        if (bbsRadioSession.pending()) {
            setBbsRadioStatus(text);
        }
        refreshBbsRadioUi();
    }

    private void bbsTxAckFragment(int fragIndex,
                                  int fragCount) {
        bbsTxPollGen++;
        String text = BbsRadio.txAckFragmentText(bbsTxLabel,
                fragIndex, fragCount, bbsTxGateway);
        bbsRadioAppend("· " + text);
        if (bbsRadioSession.pending()) {
            setBbsRadioStatus(text);
        }
    }

    private void bbsTxDelivered() {
        bbsTxPollGen++;
        String text = bbsTxLabel + ": all fragments ACKed"
                + " by gateway " + bbsTxGateway
                + " (0xD) — waiting for the gateway reply";
        bbsRadioAppend("· " + text);
        if (bbsRadioSession.pending()) {
            setBbsRadioStatus(text);
        }
        refreshBbsRadioUi();
    }

    private void bbsTxDeliveryFailed(int fragIndex,
                                     int fragCount,
                                     int attempts) {
        bbsTxPollGen++;
        String text = BbsRadio.txDeliveryFailedText(
                bbsTxLabel, fragIndex, fragCount, attempts,
                bbsTxGateway, bbsTxPublicRoom, bbsTxOutcome,
                bbsTxRefusedReason);
        bbsRadioAppend("⚠ " + text);
        boolean endsConnect = bbsPublicSession.active()
                && !bbsPublicSession.connected()
                && BbsRadio.deliveryFailureEndsConnect(
                        fragIndex, fragCount, bbsTxOutcome);
        if (endsConnect) {
            // No WELCOME can still arrive (partial CONNECT
            // or nothing queued): end the attempt now
            // instead of sitting in "Connecting…" until
            // the 180 s session timeout.
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport != null) {
                    bbsRadioTransport.cancel();
                }
            }
            bbsPublicSession.reset();
            bbsRadioSession.reset();
            setBbsRadioStatus(text);
        } else if (bbsRadioSession.pending()) {
            // Final fragment may have arrived (ACK lost):
            // keep waiting for the reply/timeout, say so.
            setBbsRadioStatus(text + " Waiting for a reply"
                    + " or timeout — check the room before"
                    + " posting again.");
        } else {
            setBbsRadioStatus(text);
        }
        refreshBbsRadioUi();
    }

    /**
     * Poll STATUS tx-status after queue acceptance until
     * sent/acked/failed or ~18 s (inside the 20 s ACK
     * timeout). Read-only: ARQ timers/behaviour untouched.
     * Older firmware without the append byte: say so once
     * and stop polling.
     */
    private void bbsTxPollStart() {
        final int gen = ++bbsTxPollGen;
        final long deadline =
                System.currentTimeMillis() + 18000;
        ui.postDelayed(() -> bbsTxPoll(gen, deadline), 600);
    }

    private void bbsTxPoll(final int gen,
                           final long deadline) {
        if (gen != bbsTxPollGen
                || !bbsRadioSession.pending()) {
            return;
        }
        ferrite.jl1Status((status, text) -> ui.post(() -> {
            if (gen != bbsTxPollGen
                    || !bbsRadioSession.pending()) {
                return;
            }
            FerriteLink.Jl1Status st =
                    ferrite.lastJl1Status();
            if (status != FerriteLink.STATUS_OK
                    || st == null) {
                if (System.currentTimeMillis() < deadline) {
                    ui.postDelayed(
                            () -> bbsTxPoll(gen, deadline),
                            1000);
                }
                return;
            }
            if (!st.txStatusKnown) {
                bbsRadioAppend("· "
                        + BbsRadio.txStatusUnknownText(
                                bbsTxLabel, bbsTxFragIndex,
                                bbsTxFragCount, bbsTxAttempt,
                                BbsRadio.MAX_ATTEMPTS,
                                bbsTxGateway));
                return; // old firmware: nothing to poll
            }
            int tx = st.txStatus;
            bbsTxOutcome = tx == FerriteLink.JL1_TX_ACKED
                    ? BbsRadio.TX_OUTCOME_ACKED
                    : tx == FerriteLink.JL1_TX_SENT_OK
                    ? BbsRadio.TX_OUTCOME_SENT_OK
                    : tx == FerriteLink.JL1_TX_FAILED
                    ? BbsRadio.TX_OUTCOME_FAILED_IN_RADIO
                    : tx == FerriteLink.JL1_TX_SENDING
                    ? BbsRadio.TX_OUTCOME_SENDING
                    : BbsRadio.TX_OUTCOME_IDLE;
            if (tx != bbsTxLastReported) {
                bbsTxLastReported = tx;
                String line = BbsRadio.txStatusText(
                        bbsTxLabel, bbsTxFragIndex,
                        bbsTxFragCount, bbsTxAttempt,
                        BbsRadio.MAX_ATTEMPTS, bbsTxGateway,
                        tx);
                bbsRadioAppend("· " + line);
                setBbsRadioStatus(line);
            }
            if (tx == FerriteLink.JL1_TX_ACKED
                    || tx == FerriteLink.JL1_TX_FAILED) {
                return;
            }
            if (System.currentTimeMillis() < deadline) {
                ui.postDelayed(
                        () -> bbsTxPoll(gen, deadline), 1000);
            } else {
                bbsRadioAppend("· " + bbsTxLabel
                        + " fragment " + (bbsTxFragIndex + 1)
                        + "/" + bbsTxFragCount
                        + ": tx-status polling ended (last "
                        + FerriteLink.jl1TxStatusName(tx)
                        + " " + tx + ") — still waiting for"
                        + " gateway ACK (0xD) from "
                        + bbsTxGateway);
            }
        }));
    }

    /** Audio TX: same queue/dialog as chat frames. */
    private void sendBbsFrameAudio(byte[] frame, int type,
                                   String dst, int msgId,
                                   int fragIndex) {
        TxItem item = new TxItem();
        item.samples = Jl1Modem.modulate(frame, speed);
        item.type = type;
        item.dst = dst;
        item.msgId = msgId;
        item.onPlayed = () -> {
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport != null) {
                    bbsRadioTransport.noteTransmitted(msgId,
                            fragIndex);
                }
            }
            ui.post(() -> {
                bbsTxOutcome = BbsRadio.TX_OUTCOME_SENT_OK;
                String text = bbsTxLabel + " fragment "
                        + (fragIndex + 1) + "/"
                        + bbsTxFragCount
                        + ": played via audio — waiting for"
                        + " gateway ACK (0xD) from "
                        + bbsTxGateway;
                bbsRadioAppend("· " + text);
                if (bbsRadioSession.pending()) {
                    setBbsRadioStatus(text);
                }
            });
        };
        item.onCancelled = () -> {
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport != null) {
                    bbsRadioTransport.noteSendFailed(msgId,
                            fragIndex);
                }
            }
            ui.post(() -> {
                bbsTxOutcome = BbsRadio.TX_OUTCOME_REFUSED;
                bbsTxRefusedReason = "TX cancelled";
                String text = BbsRadio.txRefusedText(
                        bbsTxLabel, fragIndex, bbsTxFragCount,
                        bbsTxAttempt, BbsRadio.MAX_ATTEMPTS,
                        "TX cancelled");
                bbsRadioAppend("⚠ " + text);
                setBbsRadioStatus(text);
            });
        };
        ui.post(() -> {
            txQueue.add(item);
            pumpTxQueue();
        });
    }

    /**
     * Bluetooth TX: raw BBS frame through the radio.
     * STATUS_OK from the link is TX-queue acceptance only
     * (noteTransmitted starts the ACK timer there, as
     * before); RF truth comes from the tx-status poll and
     * the gateway ACK. Bad-frame = garbled over Bluetooth,
     * nothing queued, nothing transmitted.
     */
    private void sendBbsFrameBt(byte[] frame, int type,
                                String dst, int msgId,
                                int fragIndex) {
        // BBS frames are JL1 TX too: stop the waterfall
        // (which pauses JL1 on the radio) before sending.
        stopBtScope("Waterfall stopped to send");
        Jl1Protocol.Frame decoded =
                Jl1Protocol.decodeFrame(frame);
        if (decoded == null) {
            // Was a silent return: transport waited for a
            // transmission that never happened, no timer,
            // no retry — a hang. Count it as a failed
            // attempt instead.
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport != null) {
                    bbsRadioTransport.noteSendFailed(msgId,
                            fragIndex);
                }
            }
            ui.post(() -> {
                bbsTxOutcome = BbsRadio.TX_OUTCOME_REFUSED;
                bbsTxRefusedReason =
                        "internal frame decode failed";
                String text = BbsRadio.txRefusedText(
                        bbsTxLabel, fragIndex, bbsTxFragCount,
                        bbsTxAttempt, BbsRadio.MAX_ATTEMPTS,
                        bbsTxRefusedReason);
                bbsRadioAppend("⚠ " + text);
                setBbsRadioStatus(text);
            });
            return;
        }
        ferrite.jl1BbsFrame(type, dst, msgId,
                decoded.fragIndex, decoded.fragCount,
                decoded.flags, decoded.payload,
                (status, text) -> ui.post(() -> {
                    synchronized (bbsRadioLock) {
                        if (bbsRadioTransport == null) return;
                        if (status
                                == FerriteLink.STATUS_OK) {
                            bbsRadioTransport
                                    .noteTransmitted(msgId,
                                            fragIndex);
                        } else {
                            bbsRadioTransport
                                    .noteSendFailed(msgId,
                                            fragIndex);
                        }
                    }
                    if (fragIndex < 0) return; // ACK frame
                    if (status == FerriteLink.STATUS_OK) {
                        bbsTxOutcome =
                                BbsRadio.TX_OUTCOME_ACCEPTED;
                        String line =
                                BbsRadio.txAcceptedText(
                                        bbsTxLabel, fragIndex,
                                        decoded.fragCount,
                                        bbsTxAttempt,
                                        BbsRadio.MAX_ATTEMPTS,
                                        bbsTxGateway);
                        bbsRadioAppend("· " + line);
                        if (bbsRadioSession.pending()) {
                            setBbsRadioStatus(line);
                        }
                        bbsTxPollStart();
                    } else {
                        boolean garbled = status
                                == FerriteLink
                                        .STATUS_BAD_FRAME
                                || (text != null && (text
                                        .contains("garbled")
                                        || text.contains(
                                                "bad-frame")));
                        bbsTxOutcome = garbled
                                ? BbsRadio
                                        .TX_OUTCOME_GARBLED
                                : BbsRadio
                                        .TX_OUTCOME_REFUSED;
                        bbsTxRefusedReason = text == null
                                ? FerriteLink.statusName(
                                        status)
                                : text;
                        String line = garbled
                                ? BbsRadio.txFragmentLabel(
                                        bbsTxLabel, fragIndex,
                                        decoded.fragCount,
                                        bbsTxAttempt,
                                        BbsRadio.MAX_ATTEMPTS)
                                        + ": Bluetooth frame"
                                        + " arrived garbled"
                                        + " (bad-frame 0x80) —"
                                        + " not queued on the"
                                        + " radio, not"
                                        + " transmitted; move"
                                        + " closer to the radio"
                                        + " / reconnect"
                                        + (bbsTxAttempt
                                                < BbsRadio
                                                        .MAX_ATTEMPTS
                                                ? "; ARQ retry"
                                                        + " follows"
                                                : "; no attempts"
                                                        + " left")
                                : BbsRadio.txRefusedText(
                                        bbsTxLabel, fragIndex,
                                        decoded.fragCount,
                                        bbsTxAttempt,
                                        BbsRadio.MAX_ATTEMPTS,
                                        bbsTxRefusedReason);
                        bbsRadioAppend("⚠ " + line);
                        if (bbsRadioSession.pending()) {
                            setBbsRadioStatus(line);
                        }
                        refreshBbsRadioUi();
                    }
                }));
    }

    private void bbsRadioCommandFromInput() {
        if (bbsRadioCommandInput == null) return;
        String command =
                bbsRadioCommandInput.getText().toString();
        bbsRadioCommandInput.setText("");
        bbsRadioCommand(command);
    }

    /** Typed/quick command -> public room or legacy. */
    private void bbsRadioCommand(String raw) {
        String command = BbsRadio.cleanCommand(raw);
        if (command.isEmpty()) return;
        if (bbsPublicSession.active()) {
            bbsPublicCommand(command);
            return;
        }
        String operation =
                BbsRadio.operationForCommand(command);
        bbsRadioRequest(operation,
                "command".equals(operation) ? command : "");
    }

    // -------------------------------- public offgrid room
    /**
     * Connect straight over the air (v0.2.26): CONNECT
     * JSON via BbsRadio.Transport to the gateway, no
     * internet login, grant or pairing anywhere in this
     * path. Identity is the claimed CALL-7 from the radio.
     */
    private void bbsPublicConnect() {
        if (bbsRadioBusy || bbsRadioSession.pending()
                || bbsPublicSession.active()) {
            setBbsRadioStatus("BBS via radio is busy — "
                    + "waiting for the radio reply");
            return;
        }
        String block = bbsRadioBlockReason();
        if (!block.isEmpty()) {
            setBbsRadioStatus(block);
            bbsRadioAppend("⚠ " + block);
            toast("BBS via radio: see status");
            return;
        }
        String typed = bbsRadioGatewayInput == null
                ? prefs.getString("bbsRadioGateway", "")
                : bbsRadioGatewayInput.getText().toString();
        String gateway = BbsRadio.parseGatewayInput(typed);
        if (gateway.isEmpty()) {
            setBbsRadioStatus("Enter the gateway ID, "
                    + "e.g. login@19XX01-1");
            return;
        }
        if (Jl1Protocol.sameStation(gateway,
                bbsRadioIdentity())) {
            setBbsRadioStatus("Gateway and your TX "
                    + "identity must differ — use a "
                    + "different radio ID at each station");
            return;
        }
        prefs.edit().putString("bbsRadioGateway",
                typed.trim()).apply();
        String json = bbsPublicSession.beginConnect(
                bbsRadioIdentity(), gateway,
                System.currentTimeMillis());
        if (json == null) {
            setBbsRadioStatus("Gateway ID not usable: "
                    + gateway);
            return;
        }
        bbsRadioSession.gateway = gateway;
        bbsRadioSession.beginPending("public-connect",
                "connect", System.currentTimeMillis());
        bbsRadioTimedOut = false;
        bbsTxBegin("CONNECT", gateway, true);
        bbsRadioAppend("> CONNECT " + gateway
                + " (public room, no login, MTU "
                + bt.mtu() + ", "
                + BbsRadio.fragmentSizeForMtu(bt.mtu())
                + "-byte fragments)");
        if (!bbsPublicSend(json)) return;
        // Status/terminal per fragment come from the
        // transport events; do not claim "sent" here.
        refreshBbsRadioUi();
    }

    /** One public-room command (LIST/READ/POST/MORE/BYE). */
    private void bbsPublicCommand(String command) {
        if (!bbsPublicSession.connected()) {
            setBbsRadioStatus("Not connected yet — "
                    + "waiting for the gateway welcome");
            return;
        }
        if (bbsPublicSession.pending()) {
            setBbsRadioStatus("Waiting for the radio "
                    + "reply to "
                    + bbsPublicSession.pendingCommand()
                    + "…");
            return;
        }
        // MORE always goes out: with nothing pending the
        // gateway answers "(no more)" itself.
        String json = bbsPublicSession.buildCommand(
                command, System.currentTimeMillis());
        if (json == null) {
            setBbsRadioStatus("Command not sent (empty, "
                    + "too long, or session busy)");
            return;
        }
        bbsRadioSession.beginPending("public-cmd",
                BbsPublic.Session.isBye(command)
                        ? "close" : "command",
                System.currentTimeMillis());
        String word = command.trim().split("\\s+")[0]
                .toUpperCase(java.util.Locale.ROOT);
        bbsTxBegin(word, bbsPublicSession.gateway(), true);
        bbsRadioAppend("> " + command);
        if (!bbsPublicSend(json)) return;
        refreshBbsRadioUi();
    }

    /** Send one public-room JSON; false + status on error. */
    private boolean bbsPublicSend(String json) {
        try {
            synchronized (bbsRadioLock) {
                bbsRadioTransport().send(
                        bbsPublicSession.gateway(), json,
                        BbsRadio.TYPE_REQUEST);
            }
            return true;
        } catch (RuntimeException e) {
            resetBbsRadio("");
            setBbsRadioStatus("Could not send via radio: "
                    + e.getMessage());
            bbsRadioAppend("⚠ " + e.getMessage());
            refreshBbsRadioUi();
            return false;
        }
    }

    /** Mirror public state into the shared radio UI state. */
    private void bbsPublicMirror() {
        bbsRadioSession.gateway =
                bbsPublicSession.gateway();
        bbsRadioSession.connected =
                bbsPublicSession.connected();
        bbsRadioSession.more = bbsPublicSession.more();
        bbsRadioSession.prompt = "PUBLIC >";
        if (!bbsPublicSession.pending()) {
            bbsRadioSession.clearPending();
        }
        if (!bbsPublicSession.active()) {
            bbsRadioSession.connected = false;
            bbsRadioSession.more = false;
            bbsRadioSession.clearPending();
        }
    }

    /** Complete 0xC for the public room: welcome/resp/error. */
    private void bbsPublicReceived(String from,
                                   String wire) {
        BbsPublic.Result r = bbsPublicSession.onMessage(
                from, wire, System.currentTimeMillis());
        if (r.kind == BbsPublic.Kind.IGNORED) {
            return; // wrong sid/ctr/gateway: never show
        }
        bbsTxPollGen++;
        bbsPublicMirror();
        bbsRadioTimedOut = false;
        if (r.kind == BbsPublic.Kind.WELCOME) {
            if (!r.text.isEmpty()) bbsRadioAppend(r.text);
            setBbsRadioStatus("Public room · gateway "
                    + bbsPublicSession.gateway()
                    + (r.station.isEmpty() ? ""
                            : " · station " + r.station)
                    + " · no login needed — LIST, READ, "
                    + "POST to leave a message");
        } else if (r.kind == BbsPublic.Kind.RESP) {
            if (!r.text.isEmpty()) bbsRadioAppend(r.text);
            setBbsRadioStatus(r.bye
                    ? "Disconnected from the public room"
                    : "Public room · gateway "
                            + bbsPublicSession.gateway()
                            + " · no login needed"
                            + (r.more
                                    ? " · MORE for next part"
                                    : ""));
        } else { // ERROR
            String msg = r.text.isEmpty()
                    ? "Gateway error: " + r.code
                    : r.text;
            bbsRadioAppend("⚠ " + msg);
            setBbsRadioStatus("unknown_session".equals(r.code)
                    ? "Gateway forgot this session — "
                            + "tap Connect again"
                    : "busy".equals(r.code)
                            && !r.sessionAlive
                            ? "Gateway busy — try Connect "
                                    + "again in a moment"
                            : msg + (r.sessionAlive
                                    ? " (still connected)"
                                    : ""));
        }
        refreshBbsRadioUi();
    }

    private void bbsRadioListGateways() {
        // Optional online lookup; never required to
        // connect to the public room. Never during a
        // pending/active radio session: its result used to
        // overwrite the Connecting status ("1 active
        // gateway — tap Connect" while already connecting).
        if (bbsRadioSession.pending()
                || bbsPublicSession.active()
                || bbsRadioSession.connected) {
            bbsRadioAppend("— active-gateway lookup skipped:"
                    + " radio session in progress —");
            return;
        }
        if (bbsClient == null || !bbsClient.isLoggedIn()) {
            // Optional online lookup only; connecting to
            // the public room never needs this login.
            setBbsRadioStatus("Active-gateway lookup is "
                    + "optional and online (login below). "
                    + "To connect offgrid, just type the "
                    + "gateway ID, e.g. login@19XX01-1, "
                    + "and tap Connect — no login needed.");
            return;
        }
        if (bbsRadioBusy) return;
        bbsRadioBusy = true;
        setBbsRadioStatus("Fetching active gateways…");
        BbsClient client = bbsClient;
        new Thread(() -> {
            try {
                java.util.List<BbsClient.Gateway> gateways =
                        client.radioGateways();
                ui.post(() -> {
                    bbsRadioBusy = false;
                    if (bbsRadioSession.pending()
                            || bbsPublicSession.active()) {
                        refreshBbsRadioUi();
                        return;
                    }
                    if (gateways.isEmpty()) {
                        setBbsRadioStatus("No active gateway "
                                + "right now — the home "
                                + "station must switch its "
                                + "Studio gateway on");
                        bbsRadioAppend("— no active BBS "
                                + "gateway —");
                    } else {
                        StringBuilder sb = new StringBuilder(
                                "Active gateways:");
                        for (BbsClient.Gateway g : gateways) {
                            sb.append("\n  login@")
                                    .append(g.identity);
                            if (!g.username.isEmpty()) {
                                sb.append(" (")
                                        .append(g.username)
                                        .append(")");
                            }
                        }
                        bbsRadioAppend(sb.toString());
                        setBbsRadioStatus(gateways.size()
                                + " active gateway(s) — tap "
                                + "Connect via Monkey Talkie");
                    }
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsRadioBusy = false;
                    setBbsRadioStatus(e.getMessage());
                    bbsRadioAppend("⚠ " + e.getMessage());
                });
            }
        }, "bbs-radio-gateways").start();
    }

    /**
     * One radio operation: grant over HTTPS, request JSON
     * over JL1, response verified over HTTPS before it is
     * shown. One pending operation at a time.
     */
    private void bbsRadioRequest(String operation,
                                 String command) {
        if (bbsRadioBusy || bbsRadioSession.pending()) {
            setBbsRadioStatus("BBS via radio is busy — "
                    + "waiting for the radio reply");
            toast("BBS via radio is busy");
            return;
        }
        String block = bbsRadioBlockReason();
        if (!block.isEmpty()) {
            setBbsRadioStatus(block);
            bbsRadioAppend("⚠ " + block);
            toast("BBS via radio: see status");
            return;
        }
        final String gatewayInput;
        if ("connect".equals(operation)) {
            String typed = bbsRadioGatewayInput == null
                    ? prefs.getString("bbsRadioGateway", "")
                    : bbsRadioGatewayInput.getText()
                            .toString();
            gatewayInput = BbsRadio.parseGatewayInput(typed);
            if (gatewayInput.isEmpty()) {
                setBbsRadioStatus("Enter the gateway ID, "
                        + "e.g. login@19XX01");
                return;
            }
            if (gatewayInput.equals(bbsRadioIdentity())) {
                setBbsRadioStatus("Gateway and your TX "
                        + "identity must differ — use a "
                        + "different radio ID at each station");
                return;
            }
            prefs.edit()
                    .putString("bbsRadioGateway", typed.trim())
                    .apply();
        } else {
            if (!bbsRadioSession.connected) {
                setBbsRadioStatus("Not connected via radio "
                        + "— tap Connect via Monkey Talkie first");
                toast("Connect via Monkey Talkie first");
                return;
            }
            if ("more".equals(operation)
                    && !bbsRadioSession.more) {
                setBbsRadioStatus("No more output — LIST, "
                        + "READ <id> or POST");
                return;
            }
            gatewayInput = bbsRadioSession.gateway;
        }
        final String cleaned = BbsRadio.cleanCommand(command);
        try {
            if (cleaned.getBytes("UTF-8").length
                    > BbsRadio.MAX_COMMAND_BYTES) {
                setBbsRadioStatus("Command too long (max "
                        + BbsRadio.MAX_COMMAND_BYTES
                        + " bytes)");
                return;
            }
        } catch (java.io.UnsupportedEncodingException e) {
            return;
        }
        // BBS tab is Monkey Talkie mode only (block reason
        // above); the radio keys itself, no audio RX to start.
        final String identity = bbsRadioIdentity();
        final String link = "connect".equals(operation)
                ? "" : bbsRadioSession.link;
        bbsRadioBusy = true;
        bbsRadioTimedOut = false;
        setBbsRadioStatus("Fetching one-use grant…");
        refreshBbsRadioUi();
        BbsClient client = bbsClient;
        new Thread(() -> {
            try {
                // Refresh CSRF + see who is actually on.
                client.radioGateways();
                BbsClient.Grant grant = client.radioGrant(
                        identity, gatewayInput, operation,
                        link, cleaned);
                ui.post(() -> {
                    bbsRadioBusy = false;
                    bbsRadioSendGranted(grant, operation,
                            cleaned);
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsRadioBusy = false;
                    setBbsRadioStatus(e.getMessage());
                    bbsRadioAppend("⚠ " + e.getMessage());
                    refreshBbsRadioUi();
                    if (e.kind
                            == BbsClient.Kind.SESSION_EXPIRED) {
                        bbsHandleError(e);
                    }
                });
            }
        }, "bbs-radio-grant").start();
    }

    /** Grant in hand: send the request JSON over JL1. */
    private void bbsRadioSendGranted(BbsClient.Grant grant,
                                     String operation,
                                     String command) {
        String link = "connect".equals(operation)
                ? "" : bbsRadioSession.link;
        String json = BbsRadio.buildRequestJson(grant.request,
                grant.token, operation, command, link);
        // The token lives only in this JSON on the radio;
        // it is never printed, logged or stored.
        bbsRadioSession.gateway = grant.gateway;
        bbsRadioSession.beginPending(grant.request, operation,
                System.currentTimeMillis());
        String txLabel = "connect".equals(operation)
                ? "CONNECT (legacy grant)"
                : "more".equals(operation) ? "MORE"
                : "close".equals(operation) ? "BYE"
                : command.trim().split("\\s+")[0]
                        .toUpperCase(java.util.Locale.ROOT);
        bbsTxBegin(txLabel, grant.gateway, false);
        bbsRadioAppend("> " + ("connect".equals(operation)
                ? "CONNECT " + grant.gateway
                : "more".equals(operation) ? "MORE"
                : "close".equals(operation) ? "BYE"
                : command));
        try {
            synchronized (bbsRadioLock) {
                bbsRadioTransport().send(grant.gateway, json,
                        BbsRadio.TYPE_REQUEST);
            }
        } catch (RuntimeException e) {
            bbsRadioSession.clearPending();
            setBbsRadioStatus("Could not send via radio: "
                    + e.getMessage());
            bbsRadioAppend("⚠ " + e.getMessage());
            refreshBbsRadioUi();
            return;
        }
        refreshBbsRadioUi();
    }

    /** Complete 0xC message: verify receipt, then show. */
    private void bbsRadioReceived(String from, int type,
                                  String wire) {
        if (type != BbsRadio.TYPE_RESPONSE) return;
        if (bbsPublicSession.active()) {
            bbsPublicReceived(from, wire);
            return;
        }
        BbsRadio.Response response =
                BbsRadio.parseResponse(wire);
        if (response == null
                || !bbsRadioSession.accepts(from, response)) {
            // Not ours / not the pending request: ignore,
            // never show unverified BBS text.
            return;
        }
        setBbsRadioStatus("Radio reply received — verifying "
                + "receipt…");
        bbsRadioVerify(wire, response, 0);
    }

    private void bbsRadioVerify(String wire,
                                BbsRadio.Response response,
                                int attempt) {
        BbsClient client = bbsClient;
        if (client == null) return;
        bbsRadioBusy = true;
        new Thread(() -> {
            try {
                boolean verified = client.radioVerify(
                        response.request, wire);
                ui.post(() -> {
                    bbsRadioBusy = false;
                    if (!bbsRadioSession.pending()) return;
                    if (!verified) {
                        setBbsRadioStatus("⚠ Unverified BBS "
                                + "response ignored — "
                                + "waiting for timeout, then "
                                + "reconnect");
                        bbsRadioAppend("⚠ unverified radio "
                                + "response ignored");
                        return;
                    }
                    bbsRadioSession.applyVerified(response);
                    bbsRadioTimedOut = false;
                    bbsRadioAppend(response.text);
                    setBbsRadioStatus(response.error
                            ? response.text
                            : response.closed
                                    ? "Disconnected from "
                                            + "BBS via radio"
                                    : "Connected via radio to "
                                            + bbsRadioSession
                                                    .gateway
                                            + (response.more
                                                    ? " · MORE "
                                                            + "for "
                                                            + "next "
                                                            + "part"
                                                    : ""));
                    refreshBbsRadioUi();
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsRadioBusy = false;
                    if (attempt < 2
                            && bbsRadioSession.pending()) {
                        setBbsRadioStatus("Receipt check "
                                + "failed (" + e.getMessage()
                                + ") — retrying…");
                        ui.postDelayed(() -> bbsRadioVerify(
                                wire, response, attempt + 1),
                                5000);
                    } else {
                        setBbsRadioStatus("Receipt check "
                                + "failed: " + e.getMessage()
                                + " — reply not shown");
                    }
                });
            }
        }, "bbs-radio-verify").start();
    }

    /** Retry timers + operation deadline (1 s tick). */
    private void bbsRadioTick() {
        synchronized (bbsRadioLock) {
            if (bbsRadioTransport != null) {
                bbsRadioTransport.tick();
            }
        }
        if (bbsPublicSession.tickTimedOut(
                System.currentTimeMillis())) {
            resetBbsRadio("");
            bbsRadioTimedOut = true;
            setBbsRadioStatus("No radio reply from the "
                    + "gateway — session ended. Check "
                    + "frequency/gateway, then tap Connect "
                    + "again (no login needed).");
            bbsRadioAppend("⚠ timeout — reconnect to "
                    + "the public room");
            refreshBbsRadioUi();
            return;
        }
        if (!bbsPublicSession.active()
                && bbsRadioSession.pendingTimedOut(
                        System.currentTimeMillis())) {
            String op = bbsRadioSession.pendingOperation();
            resetBbsRadio("");
            bbsRadioTimedOut = true;
            setBbsRadioStatus("No verified radio reply — "
                    + "result uncertain. Check the BBS "
                    + "(LIST) before posting again, then "
                    + "reconnect.");
            bbsRadioAppend("⚠ timeout during " + op
                    + " — check the BBS before posting "
                    + "again");
            refreshBbsRadioUi();
        }
    }

    private EditText bbsField(String value, String hint) {
        EditText input = new EditText(this);
        input.setText(value);
        input.setHint(hint);
        input.setHintTextColor(MUTED);
        input.setTextColor(TEXT);
        input.setBackground(rounded(TILE, dp(10), LINE));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        input.setLayoutParams(lp);
        return input;
    }

    private void setBbsStatus(String status) {
        bbsStatusText = status;
        if (bbsStatusView != null) bbsStatusView.setText(status);
    }

    /** Append to the bounded terminal scrollback (UI thread). */
    private void bbsAppend(String text) {
        if (text == null || text.isEmpty()) return;
        if (bbsTerminal.length() > 0
                && bbsTerminal.charAt(bbsTerminal.length() - 1)
                        != '\n') {
            bbsTerminal.append('\n');
        }
        bbsTerminal.append(text);
        if (bbsTerminal.length() > 60000) {
            bbsTerminal.delete(0, bbsTerminal.length() - 50000);
        }
        if (bbsTerminalView != null) {
            bbsTerminalView.setText(bbsTerminal.toString());
            if (bbsTerminalScroll != null) {
                bbsTerminalScroll.post(() -> bbsTerminalScroll
                        .fullScroll(View.FOCUS_DOWN));
            }
        }
    }

    private void bbsShowResult(BbsClient.Result result) {
        if (result.clear) {
            bbsTerminal.setLength(0);
            if (bbsTerminalView != null) {
                bbsTerminalView.setText("");
            }
        }
        bbsAppend(result.text);
        bbsPrompt = result.prompt;
        if (bbsPromptView != null) {
            bbsPromptView.setText(bbsPrompt);
        }
        if (result.disconnected) {
            stopBbsHeartbeat();
            setBbsStatus("Disconnected from the BBS (Q/BYE). "
                    + "Login to reconnect.");
            if (bbsLoginButton != null) {
                bbsLoginButton.setText("Login");
            }
        }
    }

    private void bbsLogin(String server, String user,
                          String password, boolean remember) {
        if (bbsBusy) {
            toast("BBS is busy — one moment");
            return;
        }
        String normalized = BbsClient.normalizeBaseUrl(server);
        if (normalized == null) {
            setBbsStatus("That server address does not look "
                    + "right. Use https://dxjungle.nl or your "
                    + "home server address.");
            return;
        }
        if (user.trim().isEmpty() || password.isEmpty()) {
            setBbsStatus("Enter your DX Jungle username and "
                    + "password.");
            return;
        }
        if (BbsClient.isCleartext(normalized)) {
            new AlertDialog.Builder(this)
                    .setTitle("Plain HTTP server")
                    .setMessage("This server uses http://, so "
                            + "your password is sent "
                            + "unencrypted"
                            + (BbsClient.isLocalHost(normalized)
                                    ? " over your local network."
                                    : " over the internet — "
                                            + "anyone on the path "
                                            + "can read it!")
                            + "\n\nOnly continue for your own "
                            + "home server. Use https:// "
                            + "whenever the server offers it.")
                    .setPositiveButton("Login anyway",
                            (d, w) -> bbsLoginNow(normalized, user,
                                    password, remember))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        bbsLoginNow(normalized, user, password, remember);
    }

    private void bbsLoginNow(String normalized, String user,
                             String password, boolean remember) {
        bbsBusy = true;
        setBbsStatus("Logging in to " + normalized + " …");
        new Thread(() -> {
            try {
                BbsClient client = new BbsClient(normalized);
                client.login(user, password);
                BbsClient.Result started = client.start();
                ui.post(() -> {
                    bbsBusy = false;
                    bbsClient = client;
                    prefs.edit()
                            .putString("bbsServer", normalized)
                            .putString("bbsUser", user.trim())
                            .putBoolean("bbsRemember", remember)
                            .apply();
                    if (remember) {
                        if (!bbsSecrets.remember(password)) {
                            toast("Could not store the password "
                                    + "encrypted — not "
                                    + "remembered");
                        }
                    } else {
                        bbsSecrets.clear();
                    }
                    setBbsStatus("Connected to JungleBBS at "
                            + normalized + " as " + user.trim());
                    if (bbsLoginButton != null) {
                        bbsLoginButton.setText("Reconnect");
                    }
                    bbsAppend("— connected to " + normalized
                            + " —");
                    bbsShowResult(started);
                    startBbsHeartbeat();
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsBusy = false;
                    setBbsStatus(e.getMessage());
                    bbsAppend("⚠ " + e.getMessage());
                });
            }
        }, "bbs-login").start();
    }

    private void bbsLogout(EditText passInput,
                           CheckBox rememberBox) {
        stopBbsHeartbeat();
        // Internet logout ends only the legacy grant
        // route; a public offgrid room session has no
        // login and keeps running.
        if (!bbsPublicSession.active()) {
            resetBbsRadio("Logged out — BBS via radio "
                    + "disconnected");
        }
        BbsClient client = bbsClient;
        bbsClient = null;
        bbsPrompt = "";
        if (bbsPromptView != null) bbsPromptView.setText("");
        // Credentials clear on logout: remembered password,
        // the field, and the in-memory cookie/session.
        bbsSecrets.clear();
        prefs.edit().putBoolean("bbsRemember", false).apply();
        if (passInput != null) passInput.setText("");
        if (rememberBox != null) rememberBox.setChecked(false);
        if (bbsLoginButton != null) {
            bbsLoginButton.setText("Login");
        }
        setBbsStatus("Logged out");
        bbsAppend("— logged out —");
        if (client != null && client.hasSession()) {
            new Thread(() -> {
                try {
                    client.command("Q");
                } catch (BbsClient.BbsException ignored) {
                    // Logging out locally regardless.
                }
                client.clear();
            }, "bbs-logout").start();
        } else if (client != null) {
            client.clear();
        }
    }

    private void bbsSendCommandFromInput() {
        if (bbsCommandInput == null) return;
        String command = bbsCommandInput.getText().toString();
        bbsCommandInput.setText("");
        bbsSendCommand(command);
    }

    private void bbsSendCommand(String command) {
        if (bbsClient == null || !bbsClient.hasSession()) {
            setBbsStatus("Not connected — log in first.");
            toast("Log in to the BBS first");
            return;
        }
        if (bbsBusy) {
            toast("BBS is busy — one moment");
            return;
        }
        bbsBusy = true;
        bbsAppend("> " + command);
        BbsClient client = bbsClient;
        new Thread(() -> {
            try {
                BbsClient.Result result = client.command(command);
                ui.post(() -> {
                    bbsBusy = false;
                    bbsShowResult(result);
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsBusy = false;
                    bbsHandleError(e);
                });
            }
        }, "bbs-command").start();
    }

    private void bbsSignalReporter() {
        if (bbsClient == null || !bbsClient.isLoggedIn()) {
            setBbsStatus("Log in first — the Signal Reporter "
                    + "uses your DX Jungle login.");
            toast("Log in to the BBS first");
            return;
        }
        if (bbsBusy) {
            toast("BBS is busy — one moment");
            return;
        }
        bbsBusy = true;
        setBbsStatus("Fetching Signal Reporter spots …");
        BbsClient client = bbsClient;
        new Thread(() -> {
            try {
                java.util.List<String> lines =
                        client.signalReporter();
                ui.post(() -> {
                    bbsBusy = false;
                    setBbsStatus("Connected to JungleBBS at "
                            + client.baseUrl());
                    bbsAppend("📡 Signal Reporter");
                    for (String line : lines) bbsAppend(line);
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsBusy = false;
                    bbsHandleError(e);
                });
            }
        }, "bbs-reporter").start();
    }

    /** Session expiry gets a re-login prompt, rest a status. */
    private void bbsHandleError(BbsClient.BbsException e) {
        setBbsStatus(e.getMessage());
        bbsAppend("⚠ " + e.getMessage());
        if (e.kind == BbsClient.Kind.SESSION_EXPIRED) {
            stopBbsHeartbeat();
            if (bbsLoginButton != null) {
                bbsLoginButton.setText("Login");
            }
            if (currentTab == TAB_BBS) {
                new AlertDialog.Builder(this)
                        .setTitle("BBS session expired")
                        .setMessage(e.getMessage())
                        .setPositiveButton("OK", null)
                        .show();
            }
        }
    }

    /**
     * Presence heartbeat every 30 s while a BBS session is
     * active and the app is in the foreground (server drops
     * presence after 2 min). Skipped while a command runs.
     */
    private void startBbsHeartbeat() {
        stopBbsHeartbeat();
        bbsHeartbeatRunnable = new Runnable() {
            @Override public void run() {
                if (bbsClient == null
                        || !bbsClient.hasSession()) {
                    return;
                }
                if (activityResumed && !bbsBusy) {
                    BbsClient client = bbsClient;
                    new Thread(() -> {
                        try {
                            BbsClient.Result r =
                                    client.heartbeat();
                            if (r.disconnected) {
                                ui.post(() -> bbsShowResult(r));
                            }
                        } catch (BbsClient.BbsException e) {
                            ui.post(() -> bbsHandleError(e));
                        }
                    }, "bbs-heartbeat").start();
                }
                ui.postDelayed(this, BbsClient.HEARTBEAT_MS);
            }
        };
        ui.postDelayed(bbsHeartbeatRunnable,
                BbsClient.HEARTBEAT_MS);
    }

    private void stopBbsHeartbeat() {
        if (bbsHeartbeatRunnable != null) {
            ui.removeCallbacks(bbsHeartbeatRunnable);
            bbsHeartbeatRunnable = null;
        }
    }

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
            // Bare call or CALL-SSID (APRS SSID 0..15, -7 =
            // handheld); -0 canonicalises to the bare call.
            String call = Jl1Protocol.normalizeIdentity(
                    callInput.getText().toString());
            if (call.isEmpty()
                    || Jl1Protocol.isBroadcastIdentity(call)) {
                toast("Not a station identity — use a callsign,"
                        + " optionally with an APRS SSID -0 to"
                        + " -15 (e.g. PD1XYZ-7)");
                return;
            }
            callsign = call;
            callInput.setText(callsign);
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
                + "An APRS SSID is optional: PD1XYZ-7 is the handheld "
                + "station, the bare call is SSID 0 — separate stations, "
                + "no duplicate calls. Messages to the bare call still "
                + "reach your SSID station. "
                + "A fresh install starts as NOCALL until you set your own. "
                + "Your callsign (bare, without SSID) and grid are only "
                + "sent to PSK Reporter when reporting is on, below.", 13, MUTED));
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
                    pingTracker.clear();
                    stopTxQueue();
                    resetBbsRadio("Connection mode changed — "
                            + "BBS via radio disconnected");
                    applyScopeVisibility();
                    applyBbsTabVisibility();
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
                    showTab(TAB_SETTINGS);
                }));
        if (connectionMode == 1) page.addView(buildMonkeyPanel());

        buildEncryptionSection(page);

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
                showTab(TAB_SETTINGS);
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
                showTab(TAB_SETTINGS);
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
            @Override public void onStopTrackingTouch(SeekBar s) { showTab(TAB_SETTINGS); }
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
                showTab(TAB_SETTINGS);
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
            showTab(TAB_SETTINGS);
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
            showTab(TAB_SETTINGS);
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
            showTab(TAB_SETTINGS);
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
        page.addView(text("Powered by JungleLink JL1 — DX Jungle\n"
                + "https://dxjungle.nl\n\n"
                + "JungleLink (JL1)\n"
                + "Created and originally developed in 2026 by PD1TWO "
                + "(Dev-Monkey), founder of DX Jungle, the Netherlands.\n"
                + "https://dxjungle.nl\n\n"
                + "JL1 Chat is made by DX Jungle — DXJungle.nl 🦍🍌\n\n"
                + "JungleLink JL1 protocol and modem by DXJungle.nl: the same "
                + "JL1 as JungleLink Studio on dxjungle.nl and the Monkey "
                + "Talkie 950 Pro JL1 decoder. Keep Things Monkey Proof!", 15, TEXT));
        page.addView(sectionTitle("About"));
        page.addView(text("DX Jungle JL1 Chat v0.2.41 — audio tool or Monkey Talkie "
                + "Bluetooth companion (experimental). In Monkey "
                + "Talkie mode the identity lives in the radio and "
                + "an ACK shows as a green check on your sent "
                + "message. Audio scope + waterfall, PSK Reporter "
                + "reporting, Quick Send templates (the + in the "
                + "composer) and directed chats, raw-audio "
                + "capture and an audio debug panel with clipping "
                + "alert. Message history survives a restart; "
                + "long-press a message to delete it. Every "
                + "station gets its own monkey avatar, picked at "
                + "random on this phone and kept for that "
                + "callsign — avatars are local only and never "
                + "go over the radio. Works with Monkey Talkie "
                + "firmware v1.0.20; firmware v1.0.21 is "
                + "recommended with this app version.", 14, MUTED));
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
                btReadyAddress = "";
                prefs.edit().remove("btName").remove("btAddress")
                        .remove("btReadyAddress")
                        .remove("btLastLogSeq")
                        .remove("btPendingSeenSeqs").apply();
                pendingSeen.clear();
                readSyncFailures = 0;
                ferrite.setResumeLogSeq(-1);
                btStatusText = "Not connected — scan below and tap "
                        + "your Monkey Talkie";
                showTab(TAB_SETTINGS);
            });
            panel.addView(forget);
        }
        LinearLayout btRow = new LinearLayout(this);
        Button scan = chip(bt.isScanning() ? "Stop scan" : "Scan BLE", false);
        scan.setOnClickListener(v -> {
            if (bt.isScanning()) bt.stopScan();
            else { btDevices.clear(); refreshBtDevices(); bt.startScan(); }
            showTab(TAB_SETTINGS);
        });
        btRow.addView(scan);
        if (bt.isConnected()) {
            Button disc = chip("Disconnect", false);
            disc.setOnClickListener(v -> {
                disconnectMonkey();
                showTab(TAB_SETTINGS);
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
                showTab(TAB_SETTINGS);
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
                + "App: v0.2.41\n"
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
        // Remembered radio that was ready before keeps its
        // auto-reconnect right even if this attempt fails.
        btEverReady = address != null
                && address.equals(btReadyAddress);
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
        resetBtScopeForDisconnect();
        ferrite.onTransportDown();
        bt.disconnect();
        BtForegroundService.stop(this);
        btStatusText = "Not connected";
        if (btStatusView != null) btStatusView.setText(btStatusText);
    }

    /** Auto-reconnect gate incl. remembered-ready radio. */
    private boolean autoReconnectAllowed() {
        return ReconnectBackoff.shouldAutoReconnect(
                btManualDisconnect,
                btEverReady || (btAddress != null
                        && !btAddress.isEmpty()
                        && btAddress.equals(btReadyAddress)),
                connectionMode == 1, btAddress);
    }

    private void scheduleReconnect() {
        // One pending reconnect only: duplicate disconnect
        // callbacks (GATT status 8 + watchdog + HELLO failure)
        // must not advance the ladder repeatedly or postpone
        // the reconnect each time — that fed the 2026-12-25
        // reconnect storm after the radio reset.
        if (reconnectRunnable != null) return;
        long delay = ReconnectBackoff.jitteredDelayMs(
                reconnectBackoff.nextDelayMs(), Math.random());
        btStatusText = "Connection lost — reconnecting to "
                + (btName.isEmpty() ? "Monkey Talkie" : btName)
                + " in " + ReconnectBackoff.label(delay)
                + " (attempt " + reconnectBackoff.attempt() + ")…";
        setStatus(btStatusText);
        btConsole(btStatusText);
        BtForegroundService.updateStatus(this, btStatusText);
        reconnectRunnable = () -> {
            reconnectRunnable = null;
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
                if (currentTab == TAB_SETTINGS) showTab(TAB_SETTINGS);
            });
        }
        @Override public void onBytes(byte[] data) {
            ferrite.feed(data);
        }
        @Override public void onDisconnected() {
            ui.post(() -> {
                // Stable session? Only then may the ladder
                // reset; a ready-then-drop cycle (radio
                // resetting) keeps climbing it.
                reconnectBackoff.noteDisconnected(
                        System.currentTimeMillis());
                resetBtScopeForDisconnect();
                ferrite.onTransportDown();
                // Link down: the beacon stops, it does not queue
                // sends for a radio that is not there.
                if (beacon != null && beacon.isOn()) {
                    beacon.stop();
                    btConsole("Beacon stopped (Bluetooth disconnected)");
                }
                if (autoReconnectAllowed()) {
                    scheduleReconnect();
                } else if (!btManualDisconnect) {
                    // Never became ready (wrong device / radio off):
                    // do not retry forever, stop the service too.
                    btStatusText = "Not connected";
                    setStatus("Monkey Talkie disconnected");
                    BtForegroundService.stop(MainActivity.this);
                }
                if (btStatusView != null) btStatusView.setText(btStatusText);
                if (currentTab == TAB_SETTINGS && connectionMode == 1) showTab(TAB_SETTINGS);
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
        // One line at natural width: in the scrollable
        // conversation bar a chip must never wrap or squeeze
        // to fit the screen — the bar scrolls instead.
        b.setSingleLine(true);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextColor(selected ? PRIMARY_TEXT : TEXT);
        b.setBackground(selected ? rounded(GREEN, dp(18))
                : rounded(SECONDARY, dp(18), SECONDARY_BORDER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * Conversation chip on the cream chat surface: yellow
     * pill for the open conversation (mockup accent), white
     * pill with a sand border for the rest. Same one-line
     * natural-width rule as chip() so the bar scrolls.
     */
    private Button chatChip(String label, boolean selected) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
        b.setTextColor(selected ? YELLOW_TEXT : INK);
        b.setTypeface(selected ? Typeface.DEFAULT_BOLD
                : Typeface.DEFAULT);
        b.setBackground(selected ? rounded(YELLOW, dp(18))
                : rounded(CREAM_PANEL, dp(18), CREAM_LINE));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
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

    private GradientDrawable rounded(int color, int radius,
                                     int strokeColor,
                                     int strokeDp) {
        GradientDrawable d = rounded(color, radius);
        d.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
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
