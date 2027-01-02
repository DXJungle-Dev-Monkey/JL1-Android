package nl.dxjungle.jl1;
// NOTE (v0.2.44-test): the region between
// buildBtScopeOverlay and buildBbsTab was recovered by
// decompiling the v0.2.43-test APK after a bad edit
// deleted it locally; behaviour is the shipped
// v0.2.43-test code, comments there are thinner.
import android.content.DialogInterface;
import android.graphics.Rect;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.widget.CompoundButton;
import android.widget.SpinnerAdapter;
import java.io.UnsupportedEncodingException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
        /** Own ping-result info bubble (v0.2.49-test):
         *  shown in All messages + the directed chat,
         *  never presented as a station message. */
        boolean systemPing;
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
        /** Plotted position (v0.2.42-test map): GPS
         *  coordinates when the station sent them
         *  (precise), else the Maidenhead grid centre
         *  (precise=false, shown with ≈). hasPos=false
         *  until any location was heard — never invented. */
        boolean hasPos;
        boolean precise;
        double lat, lon;
        /** Direct-path SNR only; a relayed copy never
         *  overwrites it with the repeater's RF path. */
        Double snr;
        long snrAt;
        /** SNR the peer reported for OUR signal in its ACK
         *  (audio payload byte; BT ACK log record y on
         *  CAP_JL1_SNR firmware). */
        Double txSnr;
        long txSnrAt;
        /** Last ACK from this station landed here (proves
         *  both directions decoded at least once). */
        long lastAckAt;
        /** Ping history (v0.2.49-test). */
        long lastPingAt;
        long lastPingRttMs = -1;
        boolean lastPingOk;
        String lastPingKind = "";
        int pingCount;
        int pingOkCount;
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
    static final int TAB_MAP = 4;
    static final int TAB_BANANAS = 5;
    static final int TAB_SETTINGS = 6;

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
    // One-screen BBS terminal (v0.2.42-test): LED row +
    // route switch (radio room / internet), real activity
    // timestamps for the TX/RX LEDs.
    private LinearLayout bbsLedRow;
    private final java.util.Map<String, TextView> bbsLeds =
            new java.util.HashMap<>();
    private long bbsLastTxAtMs;
    private long bbsLastRxAtMs;
    private boolean bbsGatewayHeard;
    private boolean bbsShowInternet;
    private LinearLayout bbsRadioPanel;
    private LinearLayout bbsInternetPanel;
    // Chat-style BBS composer (v0.2.44-test): + options
    // panel above the composer, connect-stage ticker.
    private ScrollView bbsOptionsScroll;
    private LinearLayout bbsOptionsPanel;
    private boolean bbsOptionsOpen;
    private Button bbsPlusButton;
    private Button bbsSendButton;
    private EditText bbsServerInput;
    private EditText bbsUserInput;
    private EditText bbsPassInput;
    private CheckBox bbsRememberBox;
    private final java.util.Map<String, Button>
            bbsOptionButtons = new java.util.HashMap<>();
    private final java.util.Map<String, TextView>
            bbsOptionHints = new java.util.HashMap<>();
    private BbsTerminalState.ConnectStage bbsConnectStage =
            BbsTerminalState.ConnectStage.IDLE;
    private String bbsConnectGateway = "";
    private long bbsConnectStartedAtMs;
    private long bbsConnectLastTickSec = -1;
    private Runnable bbsConnectTicker;
    /** Splash view: full-bleed, negative inset margins. */
    private View splashView;
    // Station map (v0.2.42-test): view + selection survive
    // incoming stations without a rebuild jump.
    private StationMapView stationMapView;
    private LinearLayout mapDetailCard;
    private TextView mapCountView;
    // Fullscreen map chrome (v0.2.46-test): overlay boxes
    // toggle with empty-map tap / eye button, session only.
    private boolean mapChromeVisible = true;
    private View mapInfoBox;
    private View mapControlsBox;
    // Heard-stations bar (v0.2.47-test): fixed row under
    // the map, never an overlay through it.
    private View mapHeardBar;
    private LinearLayout mapHeardRow;
    private String mapFocusIdentity = "";
    private Button mapEyeButton;
    private Boolean bbsDebugEnabled;
    private String mapSelected = "";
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
    private boolean bbsTxImplicitAck;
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
    // Connectionless Public BBS (v0.2.54-test): default
    // radio mode, normal directed JL1 texts, no session.
    // Connected public1 above stays as the option.
    private boolean bbsConnectionless = true;
    private final StringBuilder bbsClTerminal =
            new StringBuilder();
    private BbsConnectionless.Cache bbsClCache =
            new BbsConnectionless.Cache();
    private final BbsConnectionless.AnswerDedupe
            bbsClDedupe = new BbsConnectionless
                    .AnswerDedupe();
    private long bbsClWaitSinceMs;
    private long bbsClLastAnswerMs;
    private boolean bbsClTimedOut;
    private String bbsClLastCommand = "";
    private int bbsClWaitGen;
    // Redraw terminal (v0.2.55-test): current screen is
    // rebuilt whole per answer; debug lines go to a
    // separate log behind a button, never on screen.
    private BbsScreen bbsClScreen;
    private final StringBuilder bbsClDebugLog =
            new StringBuilder();
    private boolean bbsClShowDebug;
    private final java.util.List<BbsConnectionless.Post>
            bbsClCyclePosts = new java.util.ArrayList<>();
    private String bbsClCyclePageLine;
    // Long BT messages whose head was BBS traffic: their
    // part records are hidden from chat too (v0.2.56-test).
    private final java.util.Set<String> btBbsLongHeads =
            new java.util.HashSet<>();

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
        bbsConnectionless = BbsConnectionless
                .isConnectionless(prefs.getString(
                        "bbsMode", BbsConnectionless
                                .MODE_CONNECTIONLESS));
        bbsClCache = BbsConnectionless.Cache.deserialize(
                prefs.getString("bbsClCache", ""));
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
                    if (handleBbsClAnswer(from, dst,
                            broadcast, text, snr)) {
                        playRxSound();
                        return;
                    }
                    Incoming in = addIncoming(from, dst, broadcast, text,
                            snr, null, false, msgId, false, false, "", null, "");
                    if (!in.duplicate && (in.msg == null || !in.msg.mine)) playRxSound();
                });
            }
            @Override public void onAck(String from, int msgId, int bitmap, Double snr) {
                ui.post(() -> handleAudioAck(from, msgId, snr,
                        null, false));
            }
            @Override public void onAckEx(String from, int msgId,
                    int bitmap, Double txSnr, Double rxSnr,
                    boolean relayed) {
                // RX = modem SNR of the ACK frame itself,
                // TX = SNR the peer reported for us.
                ui.post(() -> handleAudioAck(from, msgId,
                        txSnr, rxSnr, relayed));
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
                ui.post(() -> handlePong(from, snr));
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
                    if (!encrypted && handleBbsClAnswer(
                            from, dst, broadcast, text,
                            snr)) {
                        playRxSound();
                        return;
                    }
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
            pingStationBt(identity);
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

    /**
     * Bluetooth ping (v0.2.48): the link has no PING/PONG
     * operation and that stays true — instead the radio
     * sends a directed JL1 message with the text PING
     * (visible as a bubble here and at the peer, no fake
     * button, no protocol change) and the peer station's
     * automatic ACK is the answer. RTT is tap-to-ACK;
     * the radio owns retries. One at a time per station.
     */
    private void pingStationBt(String identity) {
        if (!bt.isReady()) {
            toast("Ping needs the Monkey Talkie connected "
                    + "(Settings)");
            return;
        }
        if (!pingTracker.start(identity,
                System.currentTimeMillis(),
                PingTracker.BT_TIMEOUT_MS,
                PingTracker.Kind.ACK)) {
            toast("Ping to " + identity
                    + " already waiting for ACK");
            return;
        }
        btConsole("> Ping " + identity + ": directed PING "
                + "message via Monkey Talkie, waiting for "
                + "auto-ACK");
        sendViaMonkey(SendRouter.Route.BT_DIRECTED, "PING",
                identity, -1, "Ping");
        String msg = "📡 Ping to " + identity + " sent via "
                + "Monkey Talkie — waiting for ACK";
        setStatus(msg);
        toast(msg);
        refreshPingPopup();
        if (identity.equals(mapSelected)) refreshMapDetail();
    }

    /** Auto-ACK on a BT ping's PING message: close it out. */
    private void handlePingAck(String from) {
        long rtt = pingTracker.onAck(from,
                System.currentTimeMillis());
        if (rtt < 0) return;
        recordPingResult(from, true, rtt, "ACK");
        String msg = "📡 ACK ✓ from " + from + " · "
                + String.format(Locale.US, "%.1f",
                        rtt / 1000.0)
                + " s — station reachable (ping answered)";
        btConsole(msg);
        setStatus(msg);
        toast(msg);
        refreshPingPopup();
        if (from.equals(mapSelected)) refreshMapDetail();
    }

    /** Decoded PONG addressed to us: close the ping out. */
    private void handlePong(String from, Double snr) {
        // PONG frame SNR = how well we hear them (RX).
        if (snr != null) noteStation(from, snr, "");
        long rtt = pingTracker.onPong(from,
                System.currentTimeMillis());
        if (rtt < 0) {
            // Unsolicited PONG: station heard (onHeard did
            // that), nothing else to show.
            return;
        }
        recordPingResult(from, true, rtt, "PONG");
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
            recordPingResult(identity, false, -1, "");
            String msg = "📡 No answer from " + identity
                    + " — ping timed out (no PONG/ACK)";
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
        pingButton.setEnabled(!pending);
        if (pending) {
            boolean ackKind = pingTracker.kindOf(
                    pingPopupIdentity)
                    == PingTracker.Kind.ACK;
            pingStatusView.setText("📡 Ping sent — waiting "
                    + "for " + (ackKind ? "ACK" : "PONG")
                    + " from " + pingPopupIdentity + "…");
        } else {
            Station s = stations.get(
                    ChatRouting.stationKey(pingPopupIdentity));
            if (s != null && s.lastPingAt > 0) {
                pingStatusView.setText("📡 Last ping "
                        + new SimpleDateFormat("HH:mm:ss",
                                Locale.US).format(
                                        new Date(s.lastPingAt))
                        + (s.lastPingOk
                                ? " · " + s.lastPingKind + " ✓ "
                                        + String.format(Locale.US,
                                                "%.1f",
                                                s.lastPingRttMs
                                                        / 1000.0)
                                        + " s"
                                : " · no answer")
                        + " (" + s.pingOkCount + "/"
                        + s.pingCount + " answered)");
            }
        }
    }

    /**
     * Drop any heard-station entry for our own station
     * (v0.2.50-test attribution fix, field 2026-12-31:
     * a ping to the gateway put RX on our own handheld).
     * Own entries can predate the identity being known
     * (history restore, own echo before the radio STATUS
     * landed), so render paths and identity arrival call
     * this too. Another SSID of our operator stays.
     */
    private void pruneOwnStation() {
        String me = effectiveIdentity();
        if (me == null || me.isEmpty()) return;
        java.util.Iterator<Map.Entry<String, Station>> it =
                stations.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Station> e = it.next();
            if (ChatRouting.isOwnStation(e.getKey(), me)
                    || ChatRouting.isOwnStation(
                            e.getValue().identity, me)) {
                it.remove();
            }
        }
        if (ChatRouting.isOwnStation(mapSelected, me)) {
            mapSelected = "";
        }
    }

    /**
     * Station entry for identity, created when absent;
     * null when identity may not be a heard station
     * (our own station, "?", broadcast) — callers must
     * cope, our own call never gets an entry.
     */
    private Station stationFor(String identity) {
        if (!ChatRouting.isHeardStation(identity,
                effectiveIdentity())) {
            pruneOwnStation();
            return null;
        }
        String key = ChatRouting.stationKey(identity);
        Station s = stations.get(key);
        if (s == null) {
            s = new Station();
            s.identity = key;
            stations.put(key, s);
        }
        return s;
    }

    /** Peer-reported SNR for our signal (ACK payload). */
    private void noteTxSnr(String from, Double snr) {
        if (from == null || snr == null) return;
        Station s = stationFor(from);
        if (s == null) return;
        s.txSnr = snr;
        s.txSnrAt = System.currentTimeMillis();
    }

    /**
     * ACK heard from {@code from}: RX SNR (how well we
     * heard the ACK frame) + last-heard + TX SNR (how
     * well they heard us, from the ACK payload / log y)
     * all land on the ACKing station — never on our own
     * station (the ACK's destination). A relayed ACK
     * (via annotation / relay flag) proves reachability
     * and updates last-heard/ACK time, but its SNR
     * values are the repeater path, not direct readings,
     * so they are not stored as RX/TX.
     */
    private void noteAckStation(String from, Double rxSnr,
                                Double txSnr, String via) {
        Station s = stationFor(from);
        if (s == null) return;
        long now = System.currentTimeMillis();
        s.lastAckAt = now;
        s.lastAt = now;
        if (via != null && !via.isEmpty()) {
            s.viaRelay = true;
            s.lastVia = ChatRouting.stationKey(via);
            return;
        }
        if (rxSnr != null) {
            s.snr = rxSnr;
            s.snrAt = now;
            s.viaRelay = false;
            s.lastVia = "";
        }
        if (txSnr != null) {
            s.txSnr = txSnr;
            s.txSnrAt = now;
        }
    }

    /**
     * Ping finished (ACK/PONG/timeout): per-station
     * history + a system result bubble in All messages
     * (and the directed chat), persisted in history.
     * Clearly our own measurement, never a station
     * message; no unread, no resend.
     */
    private void recordPingResult(String identity,
                                  boolean ok, long rttMs,
                                  String kind) {
        long now = System.currentTimeMillis();
        Station s = stationFor(identity);
        String peer = s != null ? s.identity
                : ChatRouting.stationKey(identity);
        if (s != null) {
            s.lastPingAt = now;
            s.lastPingOk = ok;
            s.lastPingRttMs = ok ? rttMs : -1;
            s.lastPingKind = kind == null ? "" : kind;
            s.pingCount++;
            if (ok) s.pingOkCount++;
        }
        Msg m = new Msg();
        m.systemPing = true;
        m.mine = true;
        m.from = effectiveIdentity();
        m.dst = peer;
        m.chatKey = peer;
        m.text = SignalMeter.pingResultText(peer, ok,
                rttMs, kind);
        m.status = SignalMeter.PING_RESULT_STATUS;
        m.at = now;
        m.msgId = -1;
        m.rawText = null;
        chatFor(peer).add(m);
        allMessages.add(m);
        registerHistory(m);
        if (currentTab == 0) refreshChat();
        if (currentTab == 1) showTab(1);
        if (currentTab == TAB_MAP) refreshMapData();
    }

    /** RX reading: direct-frame SNR, else decode bound. */
    private SignalMeter.Reading rxReading(Station s) {
        return SignalMeter.reading(s.snr,
                !s.viaRelay && s.lastAt > 0);
    }

    /** TX reading: peer-reported ACK SNR, else bound. */
    private SignalMeter.Reading txReading(Station s) {
        return SignalMeter.reading(s.txSnr,
                s.lastAckAt > 0 || s.pingOkCount > 0);
    }

    /**
     * Compact RX/TX S-meters (v0.2.50-test): six segments,
     * four yellow then two red at max, sized to actually
     * read at a glance (compact 12x12 dp, big 18x16 dp).
     * Unknown = grey empty + "—", proven-decode bound
     * labelled honestly.
     */
    private View signalMeters(Station s, boolean big) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(signalMeterRow("RX", rxReading(s), big));
        col.addView(signalMeterRow("TX", txReading(s), big));
        col.setContentDescription("Signal " + s.identity
                + ": RX " + rxReading(s).label()
                + ", TX " + txReading(s).label());
        return col;
    }

    private View signalMeterRow(String label,
                                SignalMeter.Reading r,
                                boolean big) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView lab = text(label, big ? 13 : 11, INK_MUTED);
        lab.setTypeface(Typeface.DEFAULT_BOLD);
        lab.setPadding(0, 0, dp(4), 0);
        row.addView(lab);
        for (int i = 0; i < SignalMeter.SEGMENTS; i++) {
            View seg = new View(this);
            boolean lit = i < r.lit;
            int color = !lit
                    ? Color.parseColor("#D8D2C0")
                    : "red".equals(SignalMeter.segmentKind(i))
                            ? RED : YELLOW;
            seg.setBackground(rounded(color, dp(2),
                    Color.parseColor("#B9B096")));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            dp(big ? 18 : 12),
                            dp(big ? 16 : 12));
            lp.rightMargin = dp(2);
            lp.topMargin = dp(1);
            lp.bottomMargin = dp(1);
            row.addView(seg, lp);
        }
        TextView val = text(r.label(), big ? 13 : 11,
                INK_MUTED);
        val.setPadding(dp(3), 0, 0, 0);
        row.addView(val);
        return row;
    }

    /** Ping + signal history lines for station details. */
    private String pingHistoryText(Station s) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat(
                "HH:mm:ss", Locale.US);
        if (s.lastPingAt > 0) {
            sb.append("Last ping ")
                    .append(fmt.format(new Date(s.lastPingAt)))
                    .append(s.lastPingOk
                            ? " · " + s.lastPingKind + " ✓ "
                                    + String.format(Locale.US,
                                            "%.1f",
                                            s.lastPingRttMs
                                                    / 1000.0) + " s"
                            : " · no answer (timeout)")
                    .append(" · ").append(s.pingOkCount)
                    .append("/").append(s.pingCount)
                    .append(" answered\n");
        } else {
            sb.append("No ping yet — tap 📡 Ping.\n");
        }
        sb.append("RX (we hear them): ")
                .append(rxReading(s).label());
        if (s.snr != null && s.snrAt > 0) {
            sb.append(" at ")
                    .append(fmt.format(new Date(s.snrAt)));
        }
        sb.append("\nTX (they hear us): ")
                .append(txReading(s).label());
        if (s.txSnr != null && s.txSnrAt > 0) {
            sb.append(" reported in ACK at ")
                    .append(fmt.format(new Date(s.txSnrAt)));
        }
        if (s.snr == null || s.txSnr == null) {
            // Honest fallback: older firmware reports no
            // SNR, and a direction with no frame/ACK yet
            // has nothing to measure. With CAP_JL1_SNR
            // firmware both directions fill from the log.
            sb.append("\n≥ decode is the proven minimum,"
                    + " not a measured level (no SNR"
                    + " reported yet — older radio firmware"
                    + " reports none).");
        }
        return sb.toString();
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
        @Override public void onBbsDrop(String reason) {
            // v0.2.52-test: a possibly-BBS frame died on
            // the BT link (parser COBS/CRC/length, garbled
            // kind-9 event). Into the BBS terminal log
            // during a session, where the user copies it
            // from -- silence hid lost WELCOME fragments.
            ui.post(() -> {
                if (bbsPublicSession.active()
                        || bbsRadioSession.pending()
                        || bbsRadioSession.connected) {
                    bbsDebug(false, "drop: " + reason);
                }
            });
        }
        @Override public void onBbsFrame(byte[] frame,
                                         Double snrDb) {
            // Raw 0xC/0xD from the radio: BBS terminal only,
            // never a chat bubble or the event-log chats.
            // SNR attribution (v0.2.50-test) runs beside the
            // BBS flow and never blocks or alters it.
            ui.post(() -> noteBbsFrameSnr(frame, snrDb));
            final int frameBytes =
                    frame == null ? 0 : frame.length;
            final int frameType = frameBytes > 2
                    ? frame[2] & 0x0F : -1;
            synchronized (bbsRadioLock) {
                if (bbsRadioTransport == null) {
                    ui.post(() -> bbsDebug(false,
                            "drop: raw BBS frame type 0x"
                            + Integer.toHexString(frameType)
                            + " bytes=" + frameBytes
                            + " but no BBS transport"));
                } else if (!bbsRadioSession.pending()
                        && !bbsRadioSession.connected) {
                    ui.post(() -> bbsDebug(false,
                            "drop: raw BBS frame type 0x"
                            + Integer.toHexString(frameType)
                            + " bytes=" + frameBytes
                            + " but no pending/connected"
                            + " BBS session"));
                } else {
                    ui.post(() -> bbsDebug(false,
                            "raw BBS frame type 0x"
                            + Integer.toHexString(frameType)
                            + " bytes=" + frameBytes
                            + " -> transport"));
                    bbsRadioTransport.receive(frame);
                }
            }
        }
        @Override public void onJl1Status(FerriteLink.Jl1Status status) {
            ui.post(() -> {
                radioStatus = status;
                // Radio identity (re)known: our own station
                // is not a heard station, drop any entry
                // created before the identity landed.
                pruneOwnStation();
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

    /**
     * BBS frame SNR attribution (v0.2.50-test): RX SNR
     * (trailing EVENT kind 9 byte, CAP_JL1_SNR firmware)
     * lands on the gateway station that sent the frame;
     * a 0xD ACK's payload byte 6 is the gateway-reported
     * SNR for our signal (TX, 0x80 = unknown). A relayed
     * frame's values are the repeater path and are not
     * stored as direct readings; our own station never
     * gets an entry. Runs regardless of BBS session
     * state — a heard gateway is a heard station — and
     * never touches the BBS flow itself.
     */
    private void noteBbsFrameSnr(byte[] frame, Double rxSnr) {
        Jl1Protocol.Frame decoded =
                Jl1Protocol.decodeFrame(frame);
        if (decoded == null || decoded.relayed()) return;
        if (!ChatRouting.isHeardStation(decoded.src,
                effectiveIdentity())) {
            pruneOwnStation();
            return;
        }
        noteStation(decoded.src, rxSnr, "");
        if (decoded.type == BbsRadio.TYPE_ACK) {
            Jl1Protocol.AckPayload ack =
                    Jl1Protocol.decodeAckPayload(
                            decoded.corePayload());
            if (ack != null && ack.snrDb != null) {
                noteTxSnr(decoded.src, ack.snrDb);
            }
            Station s = stationFor(decoded.src);
            if (s != null) {
                s.lastAckAt = System.currentTimeMillis();
            }
        }
    }

    /** A JL1 message the radio decoded, from its event log. */
    private void handleBtJl1(FerriteLink.LogRecord record,
                             FerriteLink.Jl1Log jl1, boolean live) {
        btConsole("[JL1 " + String.format(Locale.US, "%.3f MHz",
                record.freqMHz()) + "] " + jl1.from
                + (jl1.broadcast ? "" : " > " + jl1.dst) + ": " + jl1.text);
        if (jl1.ack) {
            // ACK is never a chat bubble (v0.2.15): the green
            // check lands on the sent directed bubble. No
            // unread, no sound. SNR (v0.2.50-test): RX from
            // record x + TX from record y land on the ACKing
            // station (jl1.from, e.g. the gateway), never on
            // our own station (jl1.dst); a [via …] relay ACK
            // stores no direct SNR.
            handleAck(jl1.from, jl1.dst, jl1.ackMsgId,
                    jl1.rxSnrDb, jl1.ackSnrDb, jl1.relayVia);
            return;
        }
        if (record.isPart() && btBbsLongHeads.contains(
                jl1.from + "/" + record.id)) {
            // Continuation of a hidden BBS message: debug
            // log only, never a chat bubble (v0.2.56-test).
            bbsClAppend("[BBS hidden from chat] "
                    + jl1.from + " > " + jl1.dst + ": "
                    + jl1.text
                    + " (part of BBS message)");
            handleLogRecordSeen(record);
            return;
        }
        if (!record.isPart()
                && handleBbsClAnswer(jl1.from, jl1.dst,
                        jl1.broadcast, jl1.text,
                        jl1.rxSnrDb)) {
            if (record.isLongHead()) {
                btBbsLongHeads.add(jl1.from + "/"
                        + record.id);
            }
            handleLogRecordSeen(record);
            if (live) playRxSound();
            setStatus("BBS answer from " + jl1.from
                    + " via Monkey Talkie");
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
            // RX SNR from record x (null on older firmware):
            // addIncoming plots it on the sender, except a
            // relay copy's SNR stays in the relay detail and
            // an own echo never becomes a heard station.
            in = addIncoming(jl1.from, jl1.dst, jl1.broadcast,
                    btText, jl1.rxSnrDb, null, false, -1,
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
                // BBS answers/commands that leaked into
                // history before v0.2.56-test stay out of
                // chats/All messages/unread; the record
                // itself is kept (not destructively
                // deleted) and shown in the BBS debug log.
                BbsConnectionless.Recognized bbsHist =
                        BbsConnectionless.recognize(
                                r.from, r.dst,
                                "*".equals(r.dst), r.text,
                                BbsConnectionless
                                        .gatewayFromInput(prefs
                                                .getString(
                                                "bbsRadioGateway",
                                                "")),
                                effectiveIdentity());
                if (bbsHist != null) {
                    r.unread = false;
                    bbsClAppend("[BBS hidden from chat] "
                            + r.from + " > " + r.dst
                            + ": " + r.text + " ("
                            + bbsHist.reason
                            + ", from history)");
                    continue;
                }
                Msg m = msgFromRecord(r);
                chatFor(m.chatKey).add(m);
                if (m.alsoChannel) chatFor(BROADCAST).add(m);
                allMessages.add(m);
                if (m.systemPing) {
                    SignalMeter.ParsedPing pp =
                            SignalMeter.parsePingResult(
                                    m.text, m.status);
                    if (pp != null && m.dst != null
                            && !"*".equals(m.dst)) {
                        Station st = stationFor(m.dst);
                        if (st == null) {
                            // Ping result for our own station:
                            // bubble stays, no heard entry.
                            continue;
                        }
                        st.pingCount++;
                        if (pp.ok) st.pingOkCount++;
                        if (m.at >= st.lastPingAt) {
                            st.lastPingAt = m.at;
                            st.lastPingOk = pp.ok;
                            st.lastPingRttMs = pp.rttMs;
                            st.lastPingKind = m.text.contains(
                                    "PONG") ? "PONG" : "ACK";
                        }
                        if (st.lastAt == 0) st.lastAt = m.at;
                    }
                }
                if (!m.mine) {
                    // Heard stations come back with the history
                    // (no PSK re-report for old messages).
                    if (m.from != null && !"?".equals(m.from)
                            && ChatRouting.isHeardStation(m.from,
                                    effectiveIdentity())) {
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
                            applyStationLocation(station,
                                    Distance.parse(m.text));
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
            pruneOwnStation();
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
        m.systemPing = SignalMeter.isPingResultStatus(r.status);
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
        // Own directed BBS command (typed in chat or via
        // the BBS tab route): BBS debug log only, never a
        // chat/All-messages bubble (v0.2.56-test).
        if (dst != null && !BROADCAST.equals(dst)
                && BbsConnectionless.isCommandText(m.text)) {
            m.chatKey = dst;
            m.unread = false;
            bbsClAppend("[BBS hidden from chat] "
                    + effectiveIdentity() + " > " + dst
                    + ": " + m.text
                    + " (own BBS command)");
            return;
        }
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
                    heardLocation(parsed.text, ""));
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
                heardLocation(parsed.text, ""));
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
        String snrText = "Repeat SNR "
                + SignalMeter.formatDb(snr.doubleValue())
                + " (repeater path)";
        return d.isEmpty() ? snrText : d + "\n" + snrText;
    }

    /** Originator grid from message/prefix text, or "". */
    private static String heardGrid(String text, String prefix) {
        Distance.Parsed heard = heardLocation(text, prefix);
        return heard == null ? "" : heard.grid;
    }

    /**
     * Originator location from message/prefix text: GPS
     * coordinates when sent (precise), else grid centre.
     * Relay copies carry the originator's location, so the
     * map plots the originator — never the repeater.
     */
    private static Distance.Parsed heardLocation(
            String text, String prefix) {
        Distance.Parsed heard = Distance.parse(text);
        if (heard == null && prefix != null
                && !prefix.isEmpty()) {
            heard = Distance.parse(prefix.trim());
        }
        return heard;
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
        // Safety net (v0.2.56-test): BBS answers/commands
        // never become chat bubbles, whichever route they
        // arrived on (audio, BT log, relay/RP copy, own
        // echo). Full text + reason go to the BBS debug
        // log; the terminal render happens in
        // handleBbsClAnswer on the primary routes.
        if (!ack && !encrypted) {
            BbsConnectionless.Recognized bbsTraffic =
                    BbsConnectionless.recognize(from, dst,
                            broadcast, text,
                            BbsConnectionless
                                    .gatewayFromInput(prefs
                                            .getString(
                                            "bbsRadioGateway",
                                            "")),
                            effectiveIdentity());
            if (bbsTraffic != null) {
                bbsClAppend("[BBS hidden from chat] "
                        + from + " > " + dst + ": " + text
                        + " (" + bbsTraffic.reason + ")");
                Incoming hidden = new Incoming();
                hidden.duplicate = true;
                return hidden;
            }
        }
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
                        heardLocation(rp.text, prefix));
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
                        heardLocation(viaAnn.text, prefix));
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
                            heardLocation(text, prefix));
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
                        heardLocation(text, prefix));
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
                if (snr != null && !relayedCopy && !ownEcho) {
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
                            heardLocation(text, prefix));
                } else {
                    noteStation(existing.from, snr,
                            heardLocation(text, prefix));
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
        // shown as the originator's SNR. An own echo's SNR
        // is how we heard ourselves — not a station reading.
        m.snr = relayedCopy || ownEcho ? null : snr;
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
                    heardLocation(text, prefix));
        } else {
            noteStation(m.from, snr, heardLocation(text, prefix));
        }
        if (currentTab == 0) refreshChat();
        setStatus("Heard " + m.from + (snr != null
                ? " · SNR " + SignalMeter.formatDb(snr.doubleValue()) : ""));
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
    private void handleAck(String from, String ackDst,
                           int ackMsgId, Double rxSnr,
                           Double txSnr, String relayVia) {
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
        noteAckStation(from, rxSnr, txSnr, relayVia);
        AckTracker.Result r = ackTracker.onAck(from, ackMsgId,
                System.currentTimeMillis());
        if (!r.matched()) {
            btConsole("ACK from " + from
                    + (ackMsgId >= 0 ? " msg " + ackMsgId : "")
                    + " matches no recent sent message — console only");
            return;
        }
        Msg m = r.entry.ref instanceof Msg
                ? (Msg) r.entry.ref : null;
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
        // BT ping: this ACK answers the directed PING
        // message — close the ping out with its RTT.
        if (!r.duplicate && "PING".equals(r.entry.text)) {
            handlePingAck(from);
        }
    }

    /**
     * Audio-mode ACK: same matching as Bluetooth (station + id,
     * oldest pending to that station as fallback, late ACK revives
     * a failed bubble) and always a visible note — an ACK that
     * matches nothing says so instead of vanishing silently.
     */
    private void handleAudioAck(String from, int msgId,
                                Double txSnr, Double rxSnr,
                                boolean relayed) {
        // TX = ACK payload SNR (how well the peer heard
        // us), RX = modem SNR of the ACK frame itself;
        // both on the ACKing station, never our own, and
        // a relayed ACK stores no direct readings.
        noteAckStation(from, rxSnr, txSnr,
                relayed ? "repeater" : "");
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
    private void noteStation(String identity, Double snr,
                             String grid) {
        noteStation(identity, snr,
                Distance.parseGrid(grid));
    }

    private void noteStation(String identity, Double snr,
                             Distance.Parsed heard) {
        // Our own station is never a heard station
        // (v0.2.50-test): an own echo must not plot RX
        // SNR / last-heard / a PSK spot on ourselves.
        if (!ChatRouting.isHeardStation(identity,
                effectiveIdentity())) {
            pruneOwnStation();
            return;
        }
        String key = ChatRouting.stationKey(identity);
        Station s = stations.get(key);
        if (s == null) { s = new Station(); s.identity = key; stations.put(key, s); }
        if (snr != null) { s.snr = snr; s.snrAt = System.currentTimeMillis(); }
        applyStationLocation(s, heard);
        s.viaRelay = false;
        s.lastVia = "";
        s.lastAt = System.currentTimeMillis();
        if (psk != null) {
            psk.heard(key, s.grid,
                    snr == null ? null : (int) Math.round(snr));
        }
        if (currentTab == 1) showTab(1);
        if (currentTab == TAB_MAP) refreshMapData();
    }

    /**
     * Store a heard location on a station: GPS wins over a
     * grid centre, a grid never downgrades known GPS, and
     * no location heard leaves the old one standing.
     */
    private static void applyStationLocation(
            Station s, Distance.Parsed heard) {
        if (s == null || heard == null) return;
        if (!heard.grid.isEmpty()) s.grid = heard.grid;
        if (heard.precise || !s.precise || !s.hasPos) {
            s.hasPos = true;
            s.precise = heard.precise;
            s.lat = heard.lat;
            s.lon = heard.lon;
        }
    }

    /**
     * Relayed/RP hearing (originator rule): last-heard, grid
     * and the PSK spot plot the ORIGINATOR; the repeater
     * ({@code via}) gets no station entry, chat or spot from
     * a repeat, and the repeat copy's SNR (the repeater's RF
     * path) never overwrites the originator's direct SNR or
     * distance — it lives in the bubble's relay detail.
     */
    private void noteStationRelayed(String originator,
                                    String via, String grid) {
        noteStationRelayed(originator, via,
                Distance.parseGrid(grid));
    }

    private void noteStationRelayed(String originator,
                                    String via,
                                    Distance.Parsed heard) {
        String key = ChatRouting.stationKey(originator);
        // Own station is not a heard station (v0.2.37
        // audit, v0.2.50-test filter).
        if (!ChatRouting.isHeardStation(key,
                effectiveIdentity())) {
            pruneOwnStation();
            return;
        }
        Station s = stations.get(key);
        if (s == null) { s = new Station(); s.identity = key; stations.put(key, s); }
        applyStationLocation(s, heard);
        s.viaRelay = true;
        s.lastVia = via == null ? "" : ChatRouting.stationKey(via);
        s.lastAt = System.currentTimeMillis();
        if (psk != null) {
            // Spot = originator (bare call) with the
            // originator's grid; no SNR from the repeater path.
            psk.heard(key, s.grid, null);
        }
        if (currentTab == 1) showTab(1);
        if (currentTab == TAB_MAP) refreshMapData();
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

        // Dark bottom bar: Chat / Stations / BBS / 🌍 Map /
        // 🍌 Bananas / ⚙️ Settings (v0.2.42-test), yellow
        // for the open tab. Icon-first labels keep six tabs
        // whole on small screens. Quick Send has no tab any
        // more — the composer's + opens the templates — but
        // its page stays reachable from the chooser's Edit
        // button, so the hidden button keeps working.
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(HEADER_BG);
        tabs.setPadding(0, dp(2), 0, dp(2));
        String[] names = {"💬 Chat", "📻 Stations",
                "Quick Send", "📋 BBS", "🌍 Map",
                "🍌 Bananas", "⚙️"};
        tabButtons = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Button b = new Button(this);
            b.setText(names[i]);
            // Six visible tabs in Monkey Talkie mode:
            // keep labels whole on small screens.
            b.setTextSize(11);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(1), dp(8), dp(1), dp(8));
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setOnClickListener(v -> showTab(index));
            if (i == TAB_SETTINGS) {
                b.setContentDescription("Settings");
            } else if (i == TAB_MAP) {
                b.setContentDescription(
                        "Map of heard stations");
            } else if (i == TAB_BANANAS) {
                b.setContentDescription("Bananas");
            }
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
            int bottomPad = KeyboardInsets.bottomPadding(
                    bars.bottom, ime.bottom);
            v.setPadding(bars.left, bars.top, bars.right,
                    bottomPad);
            if (splashView != null
                    && splashView.getLayoutParams()
                            instanceof FrameLayout.LayoutParams) {
                // Splash is full-bleed: cancel the root
                // inset padding with negative margins so
                // the ape image reaches every edge — no
                // black bars top/bottom (2026-12-31).
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams)
                                splashView.getLayoutParams();
                lp.leftMargin = -bars.left;
                lp.topMargin = -bars.top;
                lp.rightMargin = -bars.right;
                lp.bottomMargin = -bottomPad;
                splashView.setLayoutParams(lp);
            }
            if (KeyboardInsets.isKeyboardVisible(ime.bottom)
                    && currentTab == TAB_BBS) {
                // BBS login/command fields stay visible
                // above the keyboard (2026-12-31).
                View focused = getCurrentFocus();
                if (focused instanceof EditText) {
                    scrollBbsFieldIntoView(focused);
                }
            }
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
        LinearLayout linearLayout = card;
        FrameLayout frameLayout = overlay;
        int i = 8;
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        int i2 = TEXT;
        TextView text = text("📻 Waterfall — radio band scope", 16, i2);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        linearLayout2.addView(text, new LinearLayout.LayoutParams(0, -2, 1.0f));
        Button button = new Button(this);
        button.setText("✕");
        button.setTextSize(16.0f);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(14), dp(4), dp(14), dp(6));
        button.setTextColor(i2);
        button.setBackground(rounded(SECONDARY, dp(12), SECONDARY_BORDER));
        button.setContentDescription("Close waterfall");
        button.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda85
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m86lambda$buildBtScopeOverlay$40$nldxjunglejl1MainActivity(view);
            }
        });
        linearLayout2.addView(button);
        linearLayout.addView(linearLayout2);
        TextView text2 = text("⚠ Starting opens the scope screen on the radio. While it runs, JL1 receive and automatic transmit (ACK/repeat) pause on the radio. Sending a chat stops the waterfall first.", 13, AMBER);
        text2.setPadding(0, dp(4), 0, dp(4));
        linearLayout.addView(text2);
        int i3 = MUTED;
        TextView text3 = text("", 13, i3);
        this.btScopeStatus = text3;
        linearLayout.addView(text3);
        this.btScopeView = new ScopeWaterfallView(this);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, dp(360));
        layoutParams.topMargin = dp(8);
        linearLayout.addView(this.btScopeView, layoutParams);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setGravity(16);
        linearLayout3.setPadding(0, dp(8), 0, 0);
        linearLayout3.addView(text("Step ", 13, i3));
        int[] iArr = {500, 625, 1250, 2500};
        String[] strArr = {"5", "6.25", "12.5", "25"};
        int i4 = 0;
        for (int i5 = 4; i4 < i5; i5 = 4) {
            final int i6 = iArr[i4];
            Button button2 = new Button(this);
            button2.setText(strArr[i4] + " kHz");
            button2.setTextSize(12.0f);
            button2.setAllCaps(false);
            button2.setSingleLine(true);
            button2.setMinWidth(0);
            button2.setMinimumWidth(0);
            button2.setPadding(dp(i), dp(6), dp(i), dp(6));
            button2.setTextColor(TEXT);
            button2.setBackground(rounded(SECONDARY, dp(12), SECONDARY_BORDER));
            button2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda86
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m87lambda$buildBtScopeOverlay$41$nldxjunglejl1MainActivity(i6, view);
                }
            });
            LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(0, -2, 1.0f);
            layoutParams2.leftMargin = dp(6);
            linearLayout3.addView(button2, layoutParams2);
            i4++;
            i = 8;
        }
        linearLayout.addView(linearLayout3);
        Button actionButton = actionButton("▶ Start waterfall");
        this.btScopeToggle = actionButton;
        actionButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda87
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m88lambda$buildBtScopeOverlay$42$nldxjunglejl1MainActivity(view);
            }
        });
        linearLayout.addView(this.btScopeToggle);
        FrameLayout.LayoutParams layoutParams3 = new FrameLayout.LayoutParams(-1, -2, 17);
        layoutParams3.setMargins(dp(14), dp(24), dp(14), dp(24));
        frameLayout.addView(linearLayout, layoutParams3);
        return frameLayout;
    }

    /* renamed from: lambda$buildBtScopeOverlay$38$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m85lambda$buildBtScopeOverlay$38$nldxjunglejl1MainActivity(View view) {
        hideBtScopeOverlay();
    }

    static /* synthetic */ void lambdaBuildBtScopeOverlay39(View view) {
    }

    /* renamed from: lambda$buildBtScopeOverlay$40$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m86lambda$buildBtScopeOverlay$40$nldxjunglejl1MainActivity(View view) {
        hideBtScopeOverlay();
    }

    /* renamed from: lambda$buildBtScopeOverlay$41$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m87lambda$buildBtScopeOverlay$41$nldxjunglejl1MainActivity(int i, View view) {
        this.btScopeStep10Hz = i;
        if (this.btScopeWantRunning) {
            startBtScope();
        }
        updateBtScopeUi();
    }

    /* renamed from: lambda$buildBtScopeOverlay$42$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m88lambda$buildBtScopeOverlay$42$nldxjunglejl1MainActivity(View view) {
        if (this.btScopeWantRunning) {
            stopBtScope("Waterfall stopped");
        } else {
            startBtScope();
        }
    }

    private void showBtScopeOverlay() {
        if (this.connectionMode != 1 || this.btScopeOverlay == null || !Boolean.TRUE.equals(this.btScopeAvailable)) {
            return;
        }
        this.btScopeOverlay.setVisibility(0);
        this.btScopeOverlay.bringToFront();
        this.ferrite.scopeRead(new FerriteClient.ScopeCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda180
            @Override // nl.dxjungle.jl1.FerriteClient.ScopeCallback
            public final void onDone(int i, FerriteLink.ScopeHead scopeHead, String str) {
                MainActivity.this.m218lambda$showBtScopeOverlay$44$nldxjunglejl1MainActivity(i, scopeHead, str);
            }
        });
        updateBtScopeUi();
    }

    /* renamed from: lambda$showBtScopeOverlay$44$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m218lambda$showBtScopeOverlay$44$nldxjunglejl1MainActivity(final int i, final FerriteLink.ScopeHead scopeHead, String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda213
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m217lambda$showBtScopeOverlay$43$nldxjunglejl1MainActivity(i, scopeHead);
            }
        });
    }

    /* renamed from: lambda$showBtScopeOverlay$43$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m217lambda$showBtScopeOverlay$43$nldxjunglejl1MainActivity(int i, FerriteLink.ScopeHead scopeHead) {
        if (i == 0 && scopeHead != null) {
            this.btScopeHead = scopeHead;
        }
        updateBtScopeUi();
    }

    private void hideBtScopeOverlay() {
        stopBtScope(null);
        FrameLayout frameLayout = this.btScopeOverlay;
        if (frameLayout != null) {
            frameLayout.setVisibility(8);
        }
    }

    private void startBtScope() {
        BtManager btManager;
        if (this.connectionMode != 1 || (btManager = this.bt) == null || !btManager.isReady()) {
            setBtScopeStatus("Monkey Talkie not connected");
            return;
        }
        this.btScopeWantRunning = true;
        setBtScopeStatus("Starting waterfall on the radio…");
        updateBtScopeUi();
        FerriteLink.Jl1Status jl1Status = this.radioStatus;
        long j = 0;
        if (jl1Status != null && jl1Status.freq10Hz > 0) {
            j = this.radioStatus.freq10Hz;
        }
        this.ferrite.scopeStart(j, this.btScopeStep10Hz, 60, new FerriteClient.ScopeCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda125
            @Override // nl.dxjungle.jl1.FerriteClient.ScopeCallback
            public final void onDone(int i, FerriteLink.ScopeHead scopeHead, String str) {
                MainActivity.this.m230lambda$startBtScope$46$nldxjunglejl1MainActivity(i, scopeHead, str);
            }
        });
    }

    /* renamed from: lambda$startBtScope$46$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m230lambda$startBtScope$46$nldxjunglejl1MainActivity(final int i, final FerriteLink.ScopeHead scopeHead, final String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda198
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m229lambda$startBtScope$45$nldxjunglejl1MainActivity(i, scopeHead, str);
            }
        });
    }

    /* renamed from: lambda$startBtScope$45$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m229lambda$startBtScope$45$nldxjunglejl1MainActivity(int i, FerriteLink.ScopeHead scopeHead, String str) {
        String str2;
        if (i == 0 && scopeHead != null) {
            this.btScopeHead = scopeHead;
            ScopeWaterfallView scopeWaterfallView = this.btScopeView;
            if (scopeWaterfallView != null) {
                scopeWaterfallView.setHead(scopeHead);
            }
            if (scopeHead.running() && scopeHead.yours()) {
                str2 = "Waterfall running — JL1 receive/transmit paused on the radio";
            } else {
                str2 = "Scope state: " + scopeHeadText();
            }
            setBtScopeStatus(str2);
            scheduleBtScopeKeepalive();
        } else {
            this.btScopeWantRunning = false;
            StringBuilder append = new StringBuilder().append("Waterfall not started: ");
            if (str == null || str.isEmpty()) {
                str = FerriteLink.statusName(i);
            }
            setBtScopeStatus(append.append(str).toString());
        }
        updateBtScopeUi();
    }

    private void stopBtScope(String str) {
        BtManager btManager;
        cancelBtScopeKeepalive();
        if (this.btScopeWantRunning) {
            this.btScopeWantRunning = false;
            if (str != null) {
                setBtScopeStatus(str);
            }
            updateBtScopeUi();
            if (this.connectionMode == 1 && (btManager = this.bt) != null && btManager.isReady()) {
                this.ferrite.scopeStop(new FerriteClient.ScopeCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda207
                    @Override // nl.dxjungle.jl1.FerriteClient.ScopeCallback
                    public final void onDone(int i, FerriteLink.ScopeHead scopeHead, String str2) {
                        MainActivity.this.m232lambda$stopBtScope$48$nldxjunglejl1MainActivity(i, scopeHead, str2);
                    }
                });
            }
        }
    }

    /* renamed from: lambda$stopBtScope$48$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m232lambda$stopBtScope$48$nldxjunglejl1MainActivity(final int i, final FerriteLink.ScopeHead scopeHead, final String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda206
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m231lambda$stopBtScope$47$nldxjunglejl1MainActivity(scopeHead, i, str);
            }
        });
    }

    /* renamed from: lambda$stopBtScope$47$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m231lambda$stopBtScope$47$nldxjunglejl1MainActivity(FerriteLink.ScopeHead scopeHead, int i, String str) {
        if (scopeHead != null) {
            this.btScopeHead = scopeHead;
        }
        if (i != 0) {
            btConsole("Waterfall stop answered " + FerriteLink.statusName(i) + ((str == null || str.isEmpty()) ? "" : ": " + str) + " — the radio closes it itself after 10 s quiet");
        }
        updateBtScopeUi();
    }

    private void scheduleBtScopeKeepalive() {
        cancelBtScopeKeepalive();
        if (this.btScopeWantRunning) {
            Runnable runnable = new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda46
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m200lambda$scheduleBtScopeKeepalive$51$nldxjunglejl1MainActivity();
                }
            };
            this.btScopeKeepalive = runnable;
            this.ui.postDelayed(runnable, FerriteClient.HELLO_TIMEOUT_MS);
        }
    }

    /* renamed from: lambda$scheduleBtScopeKeepalive$51$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m200lambda$scheduleBtScopeKeepalive$51$nldxjunglejl1MainActivity() {
        if (this.btScopeWantRunning) {
            this.ferrite.scopeRead(new FerriteClient.ScopeCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda50
                @Override // nl.dxjungle.jl1.FerriteClient.ScopeCallback
                public final void onDone(int i, FerriteLink.ScopeHead scopeHead, String str) {
                    MainActivity.this.m199lambda$scheduleBtScopeKeepalive$50$nldxjunglejl1MainActivity(i, scopeHead, str);
                }
            });
            scheduleBtScopeKeepalive();
        }
    }

    /* renamed from: lambda$scheduleBtScopeKeepalive$50$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m199lambda$scheduleBtScopeKeepalive$50$nldxjunglejl1MainActivity(final int i, final FerriteLink.ScopeHead scopeHead, String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda61
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m198lambda$scheduleBtScopeKeepalive$49$nldxjunglejl1MainActivity(i, scopeHead);
            }
        });
    }

    /* renamed from: lambda$scheduleBtScopeKeepalive$49$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m198lambda$scheduleBtScopeKeepalive$49$nldxjunglejl1MainActivity(int i, FerriteLink.ScopeHead scopeHead) {
        if (i == 0 && scopeHead != null) {
            this.btScopeHead = scopeHead;
            if (!scopeHead.running() || !scopeHead.yours()) {
                this.btScopeWantRunning = false;
                setBtScopeStatus("Waterfall stopped on the radio");
            }
            updateBtScopeUi();
        }
    }

    private void cancelBtScopeKeepalive() {
        Runnable runnable = this.btScopeKeepalive;
        if (runnable != null) {
            this.ui.removeCallbacks(runnable);
            this.btScopeKeepalive = null;
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void handleBtScopeEvent(FerriteLink.ScopeEvent scopeEvent) {
        FrameLayout frameLayout;
        if (scopeEvent == null || scopeEvent.head == null) {
            return;
        }
        this.btScopeHead = scopeEvent.head;
        if (!this.btScopeWantRunning) {
            updateBtScopeUi();
            return;
        }
        if (!scopeEvent.head.running()) {
            this.btScopeWantRunning = false;
            cancelBtScopeKeepalive();
            setBtScopeStatus("Waterfall stopped on the radio — JL1 receive/transmit resumed");
            updateBtScopeUi();
            return;
        }
        if (this.btScopeView != null && (frameLayout = this.btScopeOverlay) != null && frameLayout.getVisibility() == 0) {
            if (scopeEvent.hasSweep()) {
                this.btScopeView.pushSweep(scopeEvent);
            } else {
                this.btScopeView.setHead(scopeEvent.head);
            }
        }
        updateBtScopeUi();
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void resetBtScopeForDisconnect() {
        cancelBtScopeKeepalive();
        this.btScopeWantRunning = false;
        this.btScopeAvailable = null;
        this.btScopeHead = null;
        FrameLayout frameLayout = this.btScopeOverlay;
        if (frameLayout != null) {
            frameLayout.setVisibility(8);
        }
        refreshBtScopeRow();
    }

    private String scopeHeadText() {
        FerriteLink.ScopeHead scopeHead = this.btScopeHead;
        if (scopeHead == null) {
            return "unknown";
        }
        if (!scopeHead.running()) {
            return "not running";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%.3f MHz", Double.valueOf(scopeHead.centreMHz())));
        sb.append(" · span ").append(String.format(Locale.US, "%.0f kHz", Double.valueOf(scopeHead.spanKHz())));
        sb.append(" · ").append(scopeHead.bars).append(" bars");
        if (scopeHead.listening()) {
            sb.append(" · listening ").append(String.format(Locale.US, "%.3f MHz", Double.valueOf((scopeHead.listen10Hz * 10.0d) / 1000000.0d))).append(scopeHead.squelchOpen() ? " (open)" : "");
        }
        if (!scopeHead.yours()) {
            sb.append(" · scope already running on radio");
        }
        return sb.toString();
    }

    private void setBtScopeStatus(String str) {
        TextView textView = this.btScopeStatus;
        if (textView != null) {
            textView.setText(str);
        }
    }

    private void updateBtScopeUi() {
        FerriteLink.ScopeHead scopeHead;
        String str;
        Button button = this.btScopeToggle;
        if (button != null) {
            if (this.btScopeWantRunning) {
                str = "■ Stop waterfall";
            } else {
                str = "▶ Start waterfall";
            }
            button.setText(str);
        }
        TextView textView = this.btScopeStatus;
        if (textView != null && this.btScopeHead != null && this.btScopeWantRunning) {
            textView.setText("Waterfall running — JL1 paused on the radio · " + scopeHeadText());
        } else if (textView != null && !this.btScopeWantRunning && (scopeHead = this.btScopeHead) != null && scopeHead.running() && !this.btScopeHead.yours()) {
            this.btScopeStatus.setText("Scope already running on the radio — Start joins it. " + scopeHeadText());
        }
        refreshBtScopeRow();
    }

    private FrameLayout buildScopeOverlay() {
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setBackgroundColor(Color.argb(170, 4, 10, 6));
        frameLayout.setVisibility(8);
        frameLayout.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda95
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m137lambda$buildScopeOverlay$52$nldxjunglejl1MainActivity(view);
            }
        });
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackground(rounded(PANEL, dp(16), LINE));
        linearLayout.setPadding(dp(12), dp(10), dp(12), dp(12));
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda96
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.lambda$buildScopeOverlay$53(view);
            }
        });
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        int i = TEXT;
        TextView text = text("📻 Audio scope + waterfall", 16, i);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        linearLayout2.addView(text, new LinearLayout.LayoutParams(0, -2, 1.0f));
        Button button = new Button(this);
        button.setText("✕");
        button.setTextSize(16.0f);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(14), dp(4), dp(14), dp(6));
        button.setTextColor(i);
        button.setBackground(rounded(SECONDARY, dp(12), SECONDARY_BORDER));
        button.setContentDescription("Close waterfall");
        button.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda97
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m138lambda$buildScopeOverlay$54$nldxjunglejl1MainActivity(view);
            }
        });
        linearLayout2.addView(button);
        linearLayout.addView(linearLayout2);
        linearLayout.addView(text("Tap beside this panel to go back to the chat. Red banner = clipping, turn the audio down.", 13, MUTED));
        if (this.scope != null) {
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, dp(430));
            layoutParams.topMargin = dp(8);
            linearLayout.addView(this.scope, layoutParams);
        }
        FrameLayout.LayoutParams layoutParams2 = new FrameLayout.LayoutParams(-1, -2, 17);
        layoutParams2.setMargins(dp(14), dp(24), dp(14), dp(24));
        frameLayout.addView(linearLayout, layoutParams2);
        return frameLayout;
    }

    /* renamed from: lambda$buildScopeOverlay$52$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m137lambda$buildScopeOverlay$52$nldxjunglejl1MainActivity(View view) {
        hideScopeOverlay();
    }

    static /* synthetic */ void lambda$buildScopeOverlay$53(View view) {
    }

    /* renamed from: lambda$buildScopeOverlay$54$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m138lambda$buildScopeOverlay$54$nldxjunglejl1MainActivity(View view) {
        hideScopeOverlay();
    }

    private void showScopeOverlay() {
        FrameLayout frameLayout;
        if (this.connectionMode != 0 || (frameLayout = this.scopeOverlay) == null) {
            return;
        }
        frameLayout.setVisibility(0);
        this.scopeOverlay.bringToFront();
        AudioScopeView audioScopeView = this.scope;
        if (audioScopeView != null) {
            audioScopeView.invalidate();
        }
    }

    private void hideScopeOverlay() {
        FrameLayout frameLayout = this.scopeOverlay;
        if (frameLayout != null) {
            frameLayout.setVisibility(8);
        }
    }

    private void applyBbsTabVisibility() {
        Button[] buttonArr = this.tabButtons;
        if (buttonArr != null && buttonArr.length > 3) {
            buttonArr[3].setVisibility(this.connectionMode == 1 ? 0 : 8);
        }
        if (this.connectionMode != 1 && this.currentTab == 3) {
            showTab(0);
        }
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void showTab(int i) {
        Typeface typeface;
        int i2 = 0;
        if (i == 3 && this.connectionMode != 1) {
            i = 0;
        }
        this.currentTab = i;
        if (i == 0) {
            markChatRead(this.currentChat);
        }
        while (true) {
            Button[] buttonArr = this.tabButtons;
            if (i2 >= buttonArr.length) {
                break;
            }
            buttonArr[i2].setTextColor(i2 == i ? YELLOW : MUTED);
            Button button = this.tabButtons[i2];
            if (i2 == i) {
                typeface = Typeface.DEFAULT_BOLD;
            } else {
                typeface = Typeface.DEFAULT;
            }
            button.setTypeface(typeface);
            i2++;
        }
        this.content.removeAllViews();
        switch (i) {
            case 0:
                this.content.addView(buildChatsTab());
                break;
            case 1:
                this.content.addView(buildStationsTab());
                break;
            case 2:
                this.content.addView(buildQuickTab());
                break;
            case 3:
                this.content.addView(buildBbsTab());
                break;
            case 4:
                this.content.addView(buildMapTab());
                break;
            case 5:
                this.content.addView(buildBananasTab());
                break;
            default:
                this.content.addView(buildSettingsTab());
                break;
        }
        updateUnreadBadges();
    }

    private View buildBananasTab() {
        LinearLayout page = page();
        page.setBackgroundColor(CREAM);
        page.setGravity(17);
        int i = INK;
        TextView text = text("🍌", 150, i);
        text.setGravity(17);
        text.setContentDescription("A banana");
        page.addView(text, new LinearLayout.LayoutParams(-1, -2));
        TextView text2 = text("Bananas", 22, i);
        text2.setGravity(17);
        text2.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(text2, new LinearLayout.LayoutParams(-1, -2));
        int i2 = INK_MUTED;
        TextView text3 = text("DX Jungle · dxjungle.nl — keep things Monkey Proof", 13, i2);
        text3.setGravity(17);
        page.addView(text3, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setBackground(rounded(CREAM_PANEL, dp(16), CREAM_LINE));
        linearLayout.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(22);
        layoutParams.leftMargin = dp(10);
        layoutParams.rightMargin = dp(10);
        TextView text4 = text("🙏 Thanks to our early-days testers", 16, Color.parseColor("#14532D"));
        text4.setTypeface(Typeface.DEFAULT_BOLD);
        text4.setGravity(17);
        linearLayout.addView(text4);
        TextView text5 = text("PD1RGW · PD1PM · 19PD01 · 19PD02 · 19PD51 · PD1IVO", 17, i);
        text5.setTypeface(Typeface.DEFAULT_BOLD);
        text5.setGravity(17);
        text5.setPadding(0, dp(8), 0, dp(4));
        linearLayout.addView(text5);
        TextView text6 = text("You tested JL1 Chat from the very first days — this banana is yours too. One jungle, one app. 🐒🍌", 13, i2);
        text6.setGravity(17);
        linearLayout.addView(text6);
        page.addView(linearLayout, layoutParams);
        return page;
    }

    private Distance.Parsed ownMapPosition() {
        if (this.connectionMode == 1) {
            FerriteLink.Jl1Status jl1Status = this.radioStatus;
            if (jl1Status == null || !jl1Status.identityKnown) {
                return null;
            }
            if (this.radioStatus.hasPos) {
                return new Distance.Parsed(this.radioStatus.lat, this.radioStatus.lon, true, this.radioStatus.grid == null ? "" : this.radioStatus.grid);
            }
            return Distance.parseGrid(this.radioStatus.grid);
        }
        Distance.Parsed parseGrid = Distance.parseGrid(this.grid);
        if (parseGrid != null) {
            return parseGrid;
        }
        if (!hasFreshPhoneFix()) {
            return null;
        }
        double d = this.phoneLat;
        double d2 = this.phoneLon;
        return new Distance.Parsed(d, d2, true, SendLocation.maidenhead(d, d2));
    }

    private String ownMapLabel() {
        String effectiveIdentity = effectiveIdentity();
        return (effectiveIdentity == null || effectiveIdentity.isEmpty()) ? "YOU" : effectiveIdentity;
    }

    private List<StationMapView.Marker> mapMarkers() {
        pruneOwnStation();
        ArrayList arrayList = new ArrayList();
        for (Station station : this.stations.values()) {
            if (station.hasPos && !ChatRouting.sameStation(station.identity, effectiveIdentity())) {
                arrayList.add(new StationMapView.Marker(station.identity, station.lat, station.lon, station.precise, BitmapFactory.decodeResource(getResources(), avatarResId(station.identity))));
            }
        }
        return arrayList;
    }

    /* JADX INFO: Access modifiers changed from: private */
    public void refreshMapData() {
        if (this.stationMapView == null) {
            return;
        }
        Distance.Parsed ownMapPosition = ownMapPosition();
        StationMapView stationMapView = this.stationMapView;
        List<StationMapView.Marker> mapMarkers = mapMarkers();
        boolean z = ownMapPosition != null;
        double d = VuMeter.CEIL_DBFS;
        double d2 = ownMapPosition == null ? 0.0d : ownMapPosition.lat;
        if (ownMapPosition != null) {
            d = ownMapPosition.lon;
        }
        stationMapView.setData(mapMarkers, z, d2, d, ownMapLabel(), this.mapSelected);
        if (this.mapCountView != null) {
            int total = 0;
            for (Station s : this.stations.values()) {
                if (!ChatRouting.sameStation(s.identity,
                        effectiveIdentity())) total++;
            }
            int plotted = mapMarkers.size();
            this.mapCountView.setText(total + " station"
                    + (total == 1 ? "" : "s") + " heard · "
                    + plotted + " plotted · "
                    + Math.max(0, total - plotted)
                    + " no position"
                    + (z ? " · you in the middle"
                            : " · your position unknown"));
        }
        refreshHeardBar();
        refreshMapDetail();
    }

    /**
     * Fullscreen map (v0.2.46-test): the canvas fills the
     * whole tab (bottom bar stays), controls/info/detail
     * are overlay boxes on top. Tap empty map or the eye
     * button to hide/show the chrome (immersive); marker
     * taps always open the detail and show chrome; an
     * empty tap with detail open closes the detail first.
     */
    private View buildMapTab() {
        // Map fills the tab above a fixed heard-stations
        // bar (v0.2.47-test): the bar sits under the map,
        // never floating through it.
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B1F14"));
        FrameLayout mapFrame = new FrameLayout(this);
        root.addView(mapFrame, new LinearLayout.LayoutParams(
                -1, 0, 1.0f));
        StationMapView map = new StationMapView(this);
        this.stationMapView = map;
        map.setContentDescription(
                "Offline map of heard JL1 stations");
        map.setOnStationTap(identity -> {
            this.mapSelected = identity;
            this.mapChromeVisible = true;
            if (this.stationMapView != null) {
                this.stationMapView.setSelected(identity);
            }
            refreshMapDetail();
            applyMapChrome();
        });
        map.setOnEmptyTap(() -> {
            boolean detailOpen = this.mapSelected != null
                    && !this.mapSelected.isEmpty()
                    && this.stations.containsKey(
                            this.mapSelected);
            if (MapMath.emptyTapAction(detailOpen
                    && this.mapChromeVisible)
                    == MapMath.TAP_CLOSE_DETAIL) {
                this.mapSelected = "";
                if (this.stationMapView != null) {
                    this.stationMapView.setSelected("");
                }
                refreshMapDetail();
            } else {
                this.mapChromeVisible =
                        MapMath.chromeAfterEmptyTap(
                                this.mapChromeVisible,
                                detailOpen
                                        && this.mapChromeVisible);
            }
            applyMapChrome();
        });
        mapFrame.addView(map,
                new FrameLayout.LayoutParams(-1, -1));
        map.post(() -> {
            refreshMapData();
            Station focus = this.stations.get(
                    this.mapFocusIdentity);
            if (focus != null && focus.hasPos
                    && this.stationMapView != null) {
                this.stationMapView.focusOn(
                        focus.lat, focus.lon);
            }
            this.mapFocusIdentity = "";
            refreshHeardBar();
            refreshMapDetail();
            applyMapChrome();
        });

        // Info box, top-left overlay.
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(rounded(
                Color.argb(215, 250, 243, 225), dp(14),
                Color.parseColor("#2E6B45")));
        info.setPadding(dp(12), dp(8), dp(12), dp(8));
        TextView title = text("🌍 Heard stations", 17,
                Color.parseColor("#14532D"));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(title);
        Distance.Parsed own = ownMapPosition();
        String ownText;
        if (own == null) {
            ownText = this.connectionMode == 1
                    ? "Your position: unknown — radio has "
                            + "not reported grid/GPS yet."
                    : "Your position: unknown — set a grid "
                            + "in ⚙️ or allow phone GPS.";
        } else {
            ownText = "You: " + ownMapLabel() + " · "
                    + (own.grid.isEmpty() ? ""
                            : own.grid + " · ")
                    + (own.precise
                            ? SendLocation.formatCoordinates(
                                    own.lat, own.lon)
                            : "≈ grid centre")
                    + (this.connectionMode == 1
                            ? " (radio)" : " (app/phone)");
        }
        info.addView(text(ownText, 12, INK_MUTED));
        this.mapCountView = text("", 12,
                Color.parseColor("#14532D"));
        this.mapCountView.setTypeface(Typeface.DEFAULT_BOLD);
        info.addView(this.mapCountView);
        FrameLayout.LayoutParams infoLp =
                new FrameLayout.LayoutParams(-2, -2);
        infoLp.gravity = android.view.Gravity.TOP
                | android.view.Gravity.START;
        infoLp.setMargins(dp(10), dp(10), dp(76), dp(10));
        mapFrame.addView(info, infoLp);
        this.mapInfoBox = info;

        // Controls, top-right overlay (eye always visible).
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        Button fit = creamButton("◎ Fit", false);
        fit.setOnClickListener(v -> {
            if (this.stationMapView != null) {
                this.stationMapView.fit();
            }
        });
        Button minus = creamButton("−", false);
        minus.setOnClickListener(v -> {
            if (this.stationMapView != null) {
                this.stationMapView.zoomBy(0.6d);
            }
        });
        Button plus = creamButton("+", false);
        plus.setOnClickListener(v -> {
            if (this.stationMapView != null) {
                this.stationMapView.zoomBy(1.6d);
            }
        });
        controls.addView(fit);
        controls.addView(minus);
        controls.addView(plus);
        FrameLayout.LayoutParams ctlLp =
                new FrameLayout.LayoutParams(-2, -2);
        ctlLp.gravity = android.view.Gravity.TOP
                | android.view.Gravity.END;
        ctlLp.setMargins(dp(10), dp(58), dp(10), dp(10));
        mapFrame.addView(controls, ctlLp);
        this.mapControlsBox = controls;

        Button eye = creamButton("👁", false);
        eye.setContentDescription("Show or hide map controls");
        eye.setOnClickListener(v -> {
            this.mapChromeVisible = !this.mapChromeVisible;
            applyMapChrome();
        });
        FrameLayout.LayoutParams eyeLp =
                new FrameLayout.LayoutParams(-2, -2);
        eyeLp.gravity = android.view.Gravity.TOP
                | android.view.Gravity.END;
        eyeLp.setMargins(dp(10), dp(10), dp(10), dp(10));
        mapFrame.addView(eye, eyeLp);
        this.mapEyeButton = eye;

        // Heard-stations bar: fixed row under the map
        // (v0.2.47-test), horizontally scrollable, one
        // compact row of avatar + call + distance chips.
        HorizontalScrollView heardScroll =
                new HorizontalScrollView(this);
        heardScroll.setHorizontalScrollBarEnabled(false);
        heardScroll.setBackgroundColor(
                Color.parseColor("#123524"));
        LinearLayout heardRow = new LinearLayout(this);
        heardRow.setOrientation(LinearLayout.HORIZONTAL);
        heardRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        heardRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        heardScroll.addView(heardRow,
                new FrameLayout.LayoutParams(-2, -2));
        root.addView(heardScroll,
                new LinearLayout.LayoutParams(-1, -2));
        this.mapHeardBar = heardScroll;
        this.mapHeardRow = heardRow;
        refreshHeardBar();

        // Detail card, bottom overlay.
        LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        this.mapDetailCard = detail;
        FrameLayout.LayoutParams detailLp =
                new FrameLayout.LayoutParams(-1, -2);
        detailLp.gravity = android.view.Gravity.BOTTOM;
        detailLp.setMargins(dp(10), dp(10), dp(10), dp(10));
        mapFrame.addView(detail, detailLp);
        refreshMapDetail();
        applyMapChrome();
        return root;
    }

    /**
     * Rebuild the heard-stations bar under the map
     * (v0.2.47-test): every heard station (own excluded),
     * newest first, avatar + call + distance, or
     * "no position yet". Tap selects, centres and opens
     * the detail. Never overlays the map.
     */
    private void refreshHeardBar() {
        pruneOwnStation();
        if (this.mapHeardRow == null) return;
        this.mapHeardRow.removeAllViews();
        ArrayList<Station> heard = new ArrayList<>();
        for (Station station : this.stations.values()) {
            if (!ChatRouting.sameStation(station.identity,
                    effectiveIdentity())) {
                heard.add(station);
            }
        }
        heard.sort((a, b) -> Long.compare(b.lastAt, a.lastAt));
        if (heard.isEmpty()) {
            TextView empty = text(
                    "No stations heard yet", 13, MUTED);
            empty.setPadding(dp(6), dp(8), dp(6), dp(8));
            this.mapHeardRow.addView(empty);
            return;
        }
        Distance.Parsed own = ownMapPosition();
        for (Station station : heard) {
            boolean selected = station.identity.equals(
                    this.mapSelected);
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
            chip.setBackground(rounded(
                    selected ? YELLOW : CREAM, dp(16),
                    Color.parseColor("#2E6B45")));
            chip.setPadding(dp(6), dp(4), dp(10), dp(4));
            chip.setContentDescription("Heard station "
                    + station.identity
                    + (station.hasPos
                            ? ", show on map"
                            : ", no position yet"));
            ImageView avatar = new ImageView(this);
            avatar.setImageResource(
                    avatarResId(station.identity));
            LinearLayout.LayoutParams avLp =
                    new LinearLayout.LayoutParams(
                            dp(30), dp(30));
            avLp.rightMargin = dp(6);
            chip.addView(avatar, avLp);
            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView call = text(station.identity, 13,
                    nameColor(station.identity));
            call.setTypeface(Typeface.DEFAULT_BOLD);
            labels.addView(call);
            String sub;
            if (!station.hasPos) {
                sub = "no position yet";
            } else if (own != null) {
                sub = MapMath.distanceLabel(
                        Distance.distanceKm(own.lat, own.lon,
                                station.lat, station.lon),
                        station.precise && own.precise);
            } else {
                sub = station.grid.isEmpty()
                        ? "position heard"
                        : (station.precise ? "" : "≈")
                                + station.grid;
            }
            labels.addView(text(sub, 11, INK_MUTED));
            labels.addView(signalMeters(station, false));
            chip.addView(labels);
            chip.setOnClickListener(v ->
                    selectStationOnMap(station, true));
            LinearLayout.LayoutParams chipLp =
                    new LinearLayout.LayoutParams(-2, -2);
            chipLp.rightMargin = dp(8);
            this.mapHeardRow.addView(chip, chipLp);
        }
    }

    /** Select a station on the map; focus it when asked. */
    private void selectStationOnMap(Station station,
                                    boolean focus) {
        this.mapSelected = station.identity;
        this.mapChromeVisible = true;
        if (this.stationMapView != null) {
            this.stationMapView.setSelected(
                    station.identity);
            if (focus && station.hasPos) {
                this.stationMapView.focusOn(
                        station.lat, station.lon);
            }
        }
        refreshHeardBar();
        refreshMapDetail();
        applyMapChrome();
    }

    /** Show/hide map overlay chrome (eye stays visible). */
    private void applyMapChrome() {
        int vis = this.mapChromeVisible
                ? View.VISIBLE : View.GONE;
        if (this.mapInfoBox != null) {
            this.mapInfoBox.setVisibility(vis);
        }
        if (this.mapControlsBox != null) {
            this.mapControlsBox.setVisibility(vis);
        }
        if (this.mapHeardBar != null) {
            this.mapHeardBar.setVisibility(vis);
        }
        if (this.mapDetailCard != null) {
            boolean detailOpen = this.mapSelected != null
                    && this.stations.containsKey(
                            this.mapSelected);
            this.mapDetailCard.setVisibility(
                    this.mapChromeVisible && detailOpen
                            ? View.VISIBLE : View.GONE);
        }
        if (this.mapEyeButton != null) {
            this.mapEyeButton.setText(
                    this.mapChromeVisible ? "👁" : "🙈");
        }
    }

    /* renamed from: lambda$buildMapTab$55$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m110lambda$buildMapTab$55$nldxjunglejl1MainActivity(View view) {
        StationMapView stationMapView = this.stationMapView;
        if (stationMapView != null) {
            stationMapView.fit();
        }
    }

    /* renamed from: lambda$buildMapTab$56$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m111lambda$buildMapTab$56$nldxjunglejl1MainActivity(View view) {
        StationMapView stationMapView = this.stationMapView;
        if (stationMapView != null) {
            stationMapView.zoomBy(0.6d);
        }
    }

    /* renamed from: lambda$buildMapTab$57$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m112lambda$buildMapTab$57$nldxjunglejl1MainActivity(View view) {
        StationMapView stationMapView = this.stationMapView;
        if (stationMapView != null) {
            stationMapView.zoomBy(1.6d);
        }
    }

    /* renamed from: lambda$buildMapTab$58$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m113lambda$buildMapTab$58$nldxjunglejl1MainActivity(String str) {
        this.mapSelected = str;
        StationMapView stationMapView = this.stationMapView;
        if (stationMapView != null) {
            stationMapView.setSelected(str);
        }
        refreshMapDetail();
    }

    /* renamed from: lambda$buildMapTab$59$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m114lambda$buildMapTab$59$nldxjunglejl1MainActivity(Station station, View view) {
        this.mapSelected = station.identity;
        refreshMapDetail();
    }

    private void refreshMapDetail() {
        LinearLayout linearLayout;
        String str;
        String str2;
        LinearLayout linearLayout2 = this.mapDetailCard;
        if (linearLayout2 == null) {
            return;
        }
        pruneOwnStation();
        linearLayout2.removeAllViews();
        final Station station = this.stations.get(this.mapSelected);
        LinearLayout creamCard = creamCard();
        if (station != null) {
            LinearLayout linearLayout3 = new LinearLayout(this);
            linearLayout3.setOrientation(0);
            linearLayout3.setGravity(16);
            ImageView imageView = new ImageView(this);
            imageView.setImageResource(avatarResId(station.identity));
            imageView.setContentDescription("Monkey avatar of " + station.identity);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(52), dp(52));
            layoutParams.rightMargin = dp(12);
            linearLayout3.addView(imageView, layoutParams);
            LinearLayout linearLayout4 = new LinearLayout(this);
            linearLayout4.setOrientation(1);
            TextView text = text(station.identity, 19, nameColor(station.identity));
            text.setTypeface(Typeface.DEFAULT_BOLD);
            linearLayout4.addView(text);
            SimpleDateFormat simpleDateFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);
            StringBuilder sb = new StringBuilder();
            sb.append("Last heard ").append(simpleDateFormat.format(new Date(station.lastAt)));
            if (station.viaRelay) {
                sb.append(" · ↻ via ").append(station.lastVia.isEmpty() ? "repeater" : station.lastVia).append(" (originator plotted)");
            }
            if (station.snr != null) {
                sb.append(" · SNR ").append(SignalMeter.formatDb(station.snr.doubleValue()));
            }
            String sb2 = sb.toString();
            int i = INK_MUTED;
            linearLayout4.addView(text(sb2, 13, i));
            if (station.hasPos) {
                if (station.precise) {
                    str = "📍 GPS " + SendLocation.formatCoordinates(station.lat, station.lon) + (station.grid.isEmpty() ? "" : " · " + station.grid);
                } else {
                    str = "📍 ≈ " + station.grid + " (grid centre)";
                }
                linearLayout4.addView(text(str, 14, INK));
                Distance.Parsed ownMapPosition = ownMapPosition();
                if (ownMapPosition != null) {
                    TextView text2 = text("🧭 " + MapMath.distanceHeading(Distance.distanceKm(ownMapPosition.lat, ownMapPosition.lon, station.lat, station.lon), Distance.bearingDeg(ownMapPosition.lat, ownMapPosition.lon, station.lat, station.lon), station.precise && ownMapPosition.precise), 18, Color.parseColor("#14532D"));
                    text2.setTypeface(Typeface.DEFAULT_BOLD);
                    linearLayout = linearLayout4;
                    linearLayout.addView(text2);
                } else {
                    linearLayout = linearLayout4;
                    linearLayout.addView(text("Distance/heading need your own position first.", 13, i));
                }
            } else {
                linearLayout = linearLayout4;
                linearLayout.addView(text("No position yet — this station has not sent a grid/GPS.", 14, i));
            }
            linearLayout3.addView(linearLayout, new LinearLayout.LayoutParams(0, -2, 1.0f));
            Button creamButton = creamButton("💬 Chat", true);
            creamButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda132
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m195lambda$refreshMapDetail$60$nldxjunglejl1MainActivity(station, view);
                }
            });
            linearLayout3.addView(creamButton);
            boolean pingPending = this.pingTracker
                    .isPending(station.identity);
            Button pingBtn = creamButton(pingPending
                    ? "📡 …" : "📡 Ping", false);
            pingBtn.setEnabled(!pingPending
                    && !ChatRouting.sameStation(
                            station.identity,
                            effectiveIdentity()));
            pingBtn.setOnClickListener(v -> {
                pingStation(station.identity);
                refreshMapDetail();
            });
            linearLayout3.addView(pingBtn);
            Button closeButton = creamButton("✕", false);
            closeButton.setContentDescription(
                    "Close station details");
            closeButton.setOnClickListener(v -> {
                this.mapSelected = "";
                if (this.stationMapView != null) {
                    this.stationMapView.setSelected("");
                }
                refreshMapDetail();
                applyMapChrome();
            });
            linearLayout3.addView(closeButton);
            creamCard.addView(linearLayout3);
            creamCard.addView(signalMeters(station, true));
            creamCard.addView(text(pingHistoryText(station),
                    13, INK_MUTED));
            this.mapDetailCard.addView(creamCard);
            applyMapChrome();
            return;
        }
        if (this.stations.isEmpty()) {
            str2 = "Nobody heard yet. Stations appear here when a JL1 frame with a grid or GPS is decoded.";
        } else {
            str2 = "Tap a station on the map for distance + heading. Drag to pan, pinch or +/− to zoom.";
        }
        creamCard.addView(text(str2, 14, INK_MUTED));
        this.mapDetailCard.addView(creamCard);
    }

    /* renamed from: lambda$refreshMapDetail$60$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m195lambda$refreshMapDetail$60$nldxjunglejl1MainActivity(Station station, View view) {
        openStationChat(station.identity);
    }

    private View buildChatsTab() {
        LinearLayout page = page();
        page.setBackgroundColor(CREAM);
        page.setPadding(0, 0, 0, 0);
        LinearLayout linearLayout = new LinearLayout(this);
        this.chatPickerLayout = linearLayout;
        linearLayout.setOrientation(0);
        linearLayout.setPadding(dp(10), dp(8), dp(2), dp(8));
        HorizontalScrollView horizontalScrollView = new HorizontalScrollView(this);
        this.chatPickerScroll = horizontalScrollView;
        horizontalScrollView.setHorizontalScrollBarEnabled(false);
        horizontalScrollView.setHorizontalFadingEdgeEnabled(true);
        horizontalScrollView.addView(linearLayout, new FrameLayout.LayoutParams(-2, -2));
        this.chatPickerButtons.clear();
        ArrayList<String> arrayList = new ArrayList();
        arrayList.add("__all__");
        arrayList.addAll(this.chats.keySet());
        for (final String str : arrayList) {
            Button chatChip = chatChip(chatChipLabel(str), str.equals(this.currentChat));
            chatChip.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda52
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m89lambda$buildChatsTab$61$nldxjunglejl1MainActivity(str, view);
                }
            });
            chatChip.setOnLongClickListener(new View.OnLongClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda53
                @Override // android.view.View.OnLongClickListener
                public final boolean onLongClick(View view) {
                    return MainActivity.this.m90lambda$buildChatsTab$62$nldxjunglejl1MainActivity(str, view);
                }
            });
            this.chatPickerButtons.put(str, chatChip);
            linearLayout.addView(chatChip);
        }
        Button chatChip2 = chatChip("+ Station", false);
        chatChip2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda54
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m91lambda$buildChatsTab$63$nldxjunglejl1MainActivity(view);
            }
        });
        linearLayout.addView(chatChip2);
        Button chatChip3 = chatChip("__all__".equals(this.currentChat) ? "🗑 Clear all" : "🗑 Clear chat", false);
        chatChip3.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda55
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m92lambda$buildChatsTab$64$nldxjunglejl1MainActivity(view);
            }
        });
        linearLayout.addView(chatChip3);
        page.addView(horizontalScrollView, new LinearLayout.LayoutParams(-1, -2));
        this.chatScroll = new ScrollView(this);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.chatList = linearLayout2;
        linearLayout2.setOrientation(1);
        this.chatList.setPadding(dp(12), dp(8), dp(12), dp(8));
        this.chatScroll.addView(this.chatList);
        this.chatForceScrollBottom = true;
        this.chatNewBelow = 0;
        this.chatScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda56
            @Override // android.view.View.OnScrollChangeListener
            public final void onScrollChange(View view, int i, int i2, int i3, int i4) {
                MainActivity.this.m93lambda$buildChatsTab$65$nldxjunglejl1MainActivity(view, i, i2, i3, i4);
            }
        });
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.addView(this.chatScroll, new FrameLayout.LayoutParams(-1, -1));
        Button button = new Button(this);
        this.chatNewBelowButton = button;
        button.setAllCaps(false);
        this.chatNewBelowButton.setSingleLine(true);
        this.chatNewBelowButton.setTextSize(13.0f);
        this.chatNewBelowButton.setTypeface(Typeface.DEFAULT_BOLD);
        Button button2 = this.chatNewBelowButton;
        int i = YELLOW_TEXT;
        button2.setTextColor(i);
        Button button3 = this.chatNewBelowButton;
        int i2 = YELLOW;
        int dp = dp(18);
        int i3 = CREAM_LINE;
        button3.setBackground(rounded(i2, dp, i3));
        this.chatNewBelowButton.setPadding(dp(16), dp(6), dp(16), dp(6));
        this.chatNewBelowButton.setContentDescription("New messages below — tap to jump to them");
        this.chatNewBelowButton.setVisibility(8);
        this.chatNewBelowButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda57
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m95lambda$buildChatsTab$67$nldxjunglejl1MainActivity(view);
            }
        });
        FrameLayout.LayoutParams layoutParams = new FrameLayout.LayoutParams(-2, -2, 81);
        layoutParams.bottomMargin = dp(10);
        frameLayout.addView(this.chatNewBelowButton, layoutParams);
        page.addView(frameLayout, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        int i4 = INK_MUTED;
        TextView text = text("", 12, i4);
        this.composerCounter = text;
        text.setGravity(8388613);
        this.composerCounter.setPadding(dp(10), dp(4), dp(14), 0);
        this.composerCounter.setVisibility(8);
        page.addView(this.composerCounter);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setGravity(16);
        linearLayout3.setPadding(dp(10), dp(6), dp(10), dp(10));
        Button button4 = new Button(this);
        button4.setText("+");
        button4.setTextSize(20.0f);
        button4.setAllCaps(false);
        button4.setSingleLine(true);
        button4.setMinWidth(0);
        button4.setMinimumWidth(0);
        button4.setPadding(dp(14), dp(4), dp(14), dp(6));
        int i5 = INK;
        button4.setTextColor(i5);
        button4.setTypeface(Typeface.DEFAULT_BOLD);
        int i6 = CREAM_PANEL;
        button4.setBackground(rounded(i6, dp(22), i3));
        button4.setContentDescription("Quick Send — pick a template for this chat");
        button4.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda58
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m96lambda$buildChatsTab$68$nldxjunglejl1MainActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
        layoutParams2.rightMargin = dp(8);
        this.composerQuick = button4;
        linearLayout3.addView(button4, layoutParams2);
        EditText editText = new EditText(this);
        this.composer = editText;
        editText.setHint(("__all__".equals(this.currentChat) || "*".equals(this.currentChat)) ? "Message to all stations…" : "Message to " + this.currentChat + "…");
        this.composer.setTextColor(i5);
        this.composer.setHintTextColor(i4);
        this.composer.setBackground(rounded(i6, dp(22), i3));
        this.composer.setPadding(dp(16), dp(10), dp(16), dp(10));
        this.composer.setOnFocusChangeListener(new View.OnFocusChangeListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda59
            @Override // android.view.View.OnFocusChangeListener
            public final void onFocusChange(View view, boolean z) {
                MainActivity.this.m98lambda$buildChatsTab$70$nldxjunglejl1MainActivity(view, z);
            }
        });
        this.composer.addTextChangedListener(new TextWatcher() { // from class: nl.dxjungle.jl1.MainActivity.7
            @Override // android.text.TextWatcher
            public void beforeTextChanged(CharSequence charSequence, int i7, int i8, int i9) {
            }

            @Override // android.text.TextWatcher
            public void onTextChanged(CharSequence charSequence, int i7, int i8, int i9) {
                MainActivity.this.updateComposerCounter();
            }

            @Override // android.text.TextWatcher
            public void afterTextChanged(Editable editable) {
            }
        });
        linearLayout3.addView(this.composer, new LinearLayout.LayoutParams(0, -2, 1.0f));
        Button button5 = new Button(this);
        button5.setText("Send");
        button5.setAllCaps(false);
        button5.setSingleLine(true);
        button5.setMinWidth(0);
        button5.setMinimumWidth(0);
        button5.setPadding(dp(18), dp(10), dp(18), dp(10));
        button5.setTextColor(i);
        button5.setTypeface(Typeface.DEFAULT_BOLD);
        button5.setBackground(rounded(i2, dp(22)));
        button5.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda60
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m99lambda$buildChatsTab$71$nldxjunglejl1MainActivity(view);
            }
        });
        LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(-2, -2);
        layoutParams3.leftMargin = dp(8);
        linearLayout3.addView(button5, layoutParams3);
        page.addView(linearLayout3);
        refreshChat();
        scrollChatChipIntoView(this.currentChat);
        return page;
    }

    /* renamed from: lambda$buildChatsTab$61$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m89lambda$buildChatsTab$61$nldxjunglejl1MainActivity(String str, View view) {
        if (StationTap.forChatChip(str, effectiveIdentity()).directed) {
            openStationChat(str);
        } else {
            openChat(str);
        }
    }

    /* renamed from: lambda$buildChatsTab$62$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m90lambda$buildChatsTab$62$nldxjunglejl1MainActivity(String str, View view) {
        confirmClearChat(str);
        return true;
    }

    /* renamed from: lambda$buildChatsTab$63$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m91lambda$buildChatsTab$63$nldxjunglejl1MainActivity(View view) {
        promptNewChat();
    }

    /* renamed from: lambda$buildChatsTab$64$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m92lambda$buildChatsTab$64$nldxjunglejl1MainActivity(View view) {
        confirmClearChat(this.currentChat);
    }

    /* renamed from: lambda$buildChatsTab$65$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m93lambda$buildChatsTab$65$nldxjunglejl1MainActivity(View view, int i, int i2, int i3, int i4) {
        if (this.chatNewBelow > 0 && chatNearBottom()) {
            this.chatNewBelow = 0;
            updateChatNewBelowPill();
        }
    }

    /* renamed from: lambda$buildChatsTab$67$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m95lambda$buildChatsTab$67$nldxjunglejl1MainActivity(View view) {
        this.chatNewBelow = 0;
        updateChatNewBelowPill();
        ScrollView scrollView = this.chatScroll;
        if (scrollView != null) {
            scrollView.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda93
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m94lambda$buildChatsTab$66$nldxjunglejl1MainActivity();
                }
            });
        }
    }

    /* renamed from: lambda$buildChatsTab$66$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m94lambda$buildChatsTab$66$nldxjunglejl1MainActivity() {
        this.chatScroll.fullScroll(130);
    }

    /* renamed from: lambda$buildChatsTab$68$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m96lambda$buildChatsTab$68$nldxjunglejl1MainActivity(View view) {
        showQuickChooser();
    }

    /* renamed from: lambda$buildChatsTab$70$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m98lambda$buildChatsTab$70$nldxjunglejl1MainActivity(View view, boolean z) {
        Button button = this.composerQuick;
        if (button != null) {
            button.setVisibility(z ? 8 : 0);
        }
        if (z && this.chatScroll != null && chatNearBottom()) {
            this.chatScroll.postDelayed(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda220
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m97lambda$buildChatsTab$69$nldxjunglejl1MainActivity();
                }
            }, 250L);
        }
    }

    /* renamed from: lambda$buildChatsTab$69$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m97lambda$buildChatsTab$69$nldxjunglejl1MainActivity() {
        this.chatScroll.fullScroll(130);
    }

    /* renamed from: lambda$buildChatsTab$71$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m99lambda$buildChatsTab$71$nldxjunglejl1MainActivity(View view) {
        sendComposerText();
    }

    private void promptNewChat() {
        final EditText editText = new EditText(this);
        editText.setHint("Callsign, e.g. PD1XYZ or PD1XYZ-7");
        editText.setInputType(Jl1Protocol.MAX_MESSAGE_BYTES);
        new AlertDialog.Builder(this).setTitle("Directed chat").setMessage("Messages to a station ask for an ACK.").setView(editText).setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton("Open", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda45
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m185lambda$promptNewChat$72$nldxjunglejl1MainActivity(editText, dialogInterface, i);
            }
        }).show();
    }

    /* renamed from: lambda$promptNewChat$72$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m185lambda$promptNewChat$72$nldxjunglejl1MainActivity(EditText editText, DialogInterface dialogInterface, int i) {
        String normalizeIdentity = Jl1Protocol.normalizeIdentity(editText.getText().toString());
        if (normalizeIdentity.isEmpty() || Jl1Protocol.isBroadcastIdentity(normalizeIdentity)) {
            toast("Not a station identity — use a callsign, optionally with an APRS SSID -0 to -15 (e.g. PD1XYZ-7)");
        } else {
            openStationChat(normalizeIdentity);
        }
    }

    private void scrollChatChipIntoView(String str) {
        final Button button;
        if (this.chatPickerScroll == null || this.chatPickerLayout == null || (button = this.chatPickerButtons.get(str)) == null) {
            return;
        }
        this.chatPickerScroll.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda214
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m204lambda$scrollChatChipIntoView$73$nldxjunglejl1MainActivity(button);
            }
        });
    }

    /* renamed from: lambda$scrollChatChipIntoView$73$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m204lambda$scrollChatChipIntoView$73$nldxjunglejl1MainActivity(Button button) {
        if (button.getParent() != this.chatPickerLayout) {
            return;
        }
        this.chatPickerScroll.smoothScrollTo(Math.max(0, button.getLeft() - dp(12)), 0);
    }

    private void showQuickChooser() {
        String str;
        final String str2 = "__all__".equals(this.currentChat) ? "*" : this.currentChat;
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(16), dp(4), dp(16), dp(12));
        if ("*".equals(str2)) {
            str = "Sends to Channel (all stations).";
        } else {
            str = "Sends directed to " + str2 + " (asks for an ACK).";
        }
        linearLayout.addView(text(str, 13, MUTED));
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(linearLayout);
        final AlertDialog create = new AlertDialog.Builder(this).setTitle("⚡ Quick Send → " + ("*".equals(str2) ? "Channel" : str2)).setView(scrollView).setNeutralButton("✎ Edit templates", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda112
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m223lambda$showQuickChooser$74$nldxjunglejl1MainActivity(dialogInterface, i);
            }
        }).setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).create();
        int i = 0;
        while (i < 16) {
            final int fi = i;
            Locale locale = Locale.US;
            Object[] objArr = new Object[4];
            int i2 = i + 1;
            objArr[0] = Integer.valueOf(i2);
            String[] strArr = this.quickTemplates;
            objArr[1] = strArr[i];
            String str3 = "";
            objArr[2] = i == this.favourite ? "  ★" : "";
            if (!QuickTemplates.isStock(strArr, i)) {
                str3 = "  (edited)";
            }
            objArr[3] = str3;
            Button actionButton = actionButton(String.format(locale, "%02d  %s%s%s", objArr));
            actionButton.setGravity(8388627);
            actionButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda113
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m224lambda$showQuickChooser$75$nldxjunglejl1MainActivity(create, fi, str2, view);
                }
            });
            linearLayout.addView(actionButton);
            i = i2;
        }
        create.show();
    }

    /* renamed from: lambda$showQuickChooser$74$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m223lambda$showQuickChooser$74$nldxjunglejl1MainActivity(DialogInterface dialogInterface, int i) {
        showTab(2);
    }

    /* renamed from: lambda$showQuickChooser$75$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m224lambda$showQuickChooser$75$nldxjunglejl1MainActivity(AlertDialog alertDialog, int i, String str, View view) {
        alertDialog.dismiss();
        sendQuick(i, str);
    }

    private boolean chatNearBottom() {
        ScrollView scrollView = this.chatScroll;
        if (scrollView == null || this.chatList == null) {
            return true;
        }
        return ChatScrollPolicy.isNearBottom(scrollView.getScrollY(), this.chatScroll.getHeight(), this.chatList.getHeight(), dp(96));
    }

    private void updateChatNewBelowPill() {
        Button button = this.chatNewBelowButton;
        if (button == null) {
            return;
        }
        int i = this.chatNewBelow;
        if (i > 0) {
            button.setText(ChatScrollPolicy.indicatorLabel(i));
            this.chatNewBelowButton.setVisibility(0);
            this.chatNewBelowButton.bringToFront();
            return;
        }
        button.setVisibility(8);
    }

    /* JADX INFO: Access modifiers changed from: private */
    /* JADX WARN: Type inference failed for: r11v4 */
    /* JADX WARN: Type inference failed for: r11v5, types: [boolean, int] */
    /* JADX WARN: Type inference failed for: r11v6 */
    public void refreshChat() {
        List<Msg> chatFor;
        boolean r11;
        int i;
        boolean z;
        int i2;
        boolean z2;
        int i3;
        LinearLayout linearLayout;
        int i4;
        int i5;
        String sb;
        String str;
        if (this.chatList == null) {
            return;
        }
        boolean equals = this.currentChat.equals(this.chatRenderedKey);
        int i6 = this.chatRenderedCount;
        boolean chatNearBottom = chatNearBottom();
        ScrollView scrollView = this.chatScroll;
        int i7 = 0;
        int scrollY = scrollView == null ? 0 : scrollView.getScrollY();
        boolean z3 = this.chatForceScrollBottom || !equals;
        this.chatList.removeAllViews();
        if (!"__all__".equals(this.currentChat)) {
            chatFor = chatFor(this.currentChat);
        } else {
            chatFor = this.allMessages;
        }
        if (chatFor.isEmpty()) {
            if (this.connectionMode == 1) {
                str = "No messages yet.\n\nJL1 the Monkey Talkie decodes lands here; send a message, CQ or a Quick Send template via Bluetooth.";
            } else {
                str = "No messages yet.\n\nPut the phone near your radio speaker, watch the audio scope come alive, or send a Quick Send template like QRV JL1.";
            }
            TextView text = text(str, 15, INK_MUTED);
            text.setGravity(17);
            text.setPadding(dp(16), dp(40), dp(16), dp(16));
            this.chatList.addView(text);
        }
        boolean equals2 = "__all__".equals(this.currentChat);
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("HH:mm", Locale.US);
        Iterator<Msg> it = chatFor.iterator();
        while (it.hasNext()) {
            final Msg next = it.next();
            String effectiveIdentity = (next.from == null || next.from.trim().isEmpty()) ? effectiveIdentity() : next.from.trim();
            if (effectiveIdentity.isEmpty()) {
                effectiveIdentity = this.callsign;
            }
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(i7);
            Iterator<Msg> it2 = it;
            linearLayout2.setPadding(dp(2), dp(7), dp(2), dp(7));
            ImageView imageView = new ImageView(this);
            imageView.setImageResource(avatarResId(effectiveIdentity));
            imageView.setContentDescription("Monkey avatar of " + effectiveIdentity);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(46), dp(46));
            layoutParams.rightMargin = dp(10);
            linearLayout2.addView(imageView, layoutParams);
            LinearLayout linearLayout3 = new LinearLayout(this);
            linearLayout3.setOrientation(1);
            LinearLayout linearLayout4 = new LinearLayout(this);
            linearLayout4.setOrientation(0);
            linearLayout4.setGravity(16);
            String str2 = next.systemPing
                    ? "📡 Ping result"
                    : next.mine ? effectiveIdentity + " (you)" : effectiveIdentity;
            if (next.systemPing) {
                linearLayout2.setBackground(rounded(
                        Color.parseColor("#FFF3C4"), dp(12),
                        Color.parseColor("#E8BC60")));
            }
            if (equals2) {
                z = equals2;
                str2 = str2 + "  →  " + ("*".equals(next.dst) ? "Channel" : next.dst);
            } else {
                z = equals2;
            }
            TextView text2 = text(str2, 15, nameColor(effectiveIdentity));
            text2.setTypeface(Typeface.DEFAULT_BOLD);
            linearLayout4.addView(text2);
            String format = simpleDateFormat.format(new Date(next.at));
            int i8 = INK_MUTED;
            TextView text3 = text(format, 12, i8);
            SimpleDateFormat simpleDateFormat2 = simpleDateFormat;
            text3.setPadding(dp(8), 0, 0, 0);
            linearLayout4.addView(text3);
            if (next.unread && !next.mine) {
                linearLayout4.addView(text(" ●", 11, RED));
            }
            linearLayout3.addView(linearLayout4);
            String cleanText = MessageDisplay.cleanText(next.text, next.from, next.ack);
            TextView text4 = text(cleanText, 16, INK);
            text4.setPadding(0, dp(1), 0, 0);
            linearLayout3.addView(text4);
            if (next.encrypted && !cleanText.contains("Encrypted message")) {
                linearLayout3.addView(text("🔒 encrypted", 11, i8));
            }
            String relayLabel = relayLabel(next);
            if (relayLabel.isEmpty()) {
                i2 = scrollY;
            } else {
                i2 = scrollY;
                linearLayout3.addView(text(relayLabel, 11, Color.parseColor("#3F7A1E")));
            }
            if (next.mine && next.ackEntry != null && next.ackEntry.state == AckTracker.State.ACKED) {
                linearLayout3.addView(text("✓ delivered", 12, Color.parseColor("#3F7A1E")));
                z2 = chatNearBottom;
            } else {
                if (!next.mine || next.ackEntry == null) {
                    z2 = chatNearBottom;
                } else {
                    z2 = chatNearBottom;
                    if (next.ackEntry.state == AckTracker.State.GAVE_UP) {
                        StringBuilder append = new StringBuilder().append("⚠ ");
                        if (next.ackEntry.maxAttempts > 0) {
                            i3 = next.ackEntry.maxAttempts;
                        } else {
                            i3 = this.ackAttempts;
                        }
                        linearLayout3.addView(text(append.append(AckRetry.gaveUpLabel(i3)).toString(), 12, Color.parseColor("#B45309")));
                    }
                }
                if (next.mine && next.resend.state() == ResendState.State.WAITING) {
                    linearLayout3.addView(text("… " + (next.status == null ? "waiting" : next.status), 11, i8));
                } else if (next.mine && next.failReason != null && !next.failReason.isEmpty()) {
                    linearLayout3.addView(text("⚠ " + next.failReason, 12, Color.parseColor("#B45309")));
                }
            }
            if (next.resend.canResend(next.mine, (next.rawText == null || next.rawText.isEmpty()) ? false : true)) {
                final Button creamButton = creamButton("↻ Resend", true);
                creamButton.setTextSize(13.0f);
                creamButton.setContentDescription("Resend this message");
                LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(-2, -2);
                layoutParams2.topMargin = dp(4);
                creamButton.setLayoutParams(layoutParams2);
                creamButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda208
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MainActivity.this.m190lambda$refreshChat$76$nldxjunglejl1MainActivity(creamButton, next, view);
                    }
                });
                linearLayout3.addView(creamButton);
            } else if (next.mine && next.resend.state() == ResendState.State.RESENDING) {
                linearLayout3.addView(text("… resending", 11, i8));
            }
            if (!next.mine || next.ackEntry == null || next.ackEntry.state != AckTracker.State.PENDING) {
                linearLayout = linearLayout3;
            } else if (next.failReason == null || next.failReason.isEmpty()) {
                linearLayout = linearLayout3;
                long currentTimeMillis = System.currentTimeMillis();
                if (next.viaBt) {
                    sb = "… " + AckRetry.radioWaitingLabel(next.at, currentTimeMillis);
                    i5 = i8;
                } else {
                    StringBuilder append2 = new StringBuilder().append("… ");
                    int max = Math.max(1, next.ackEntry.attempt);
                    if (next.ackEntry.maxAttempts > 0) {
                        i4 = next.ackEntry.maxAttempts;
                    } else {
                        i4 = this.ackAttempts;
                    }
                    i5 = i8;
                    sb = append2.append(AckRetry.waitingLabel(max, i4, next.ackEntry.nextAttemptAt, currentTimeMillis)).toString();
                }
                linearLayout.addView(text(sb, 11, i5));
            } else {
                linearLayout = linearLayout3;
            }
            linearLayout2.addView(linearLayout, new LinearLayout.LayoutParams(0, -2, 1.0f));
            linearLayout2.setContentDescription(effectiveIdentity + ": " + cleanText + ". Tap for details.");
            linearLayout2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda209
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m191lambda$refreshChat$77$nldxjunglejl1MainActivity(next, view);
                }
            });
            linearLayout2.setOnLongClickListener(new View.OnLongClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda210
                @Override // android.view.View.OnLongClickListener
                public final boolean onLongClick(View view) {
                    return MainActivity.this.m192lambda$refreshChat$78$nldxjunglejl1MainActivity(next, view);
                }
            });
            this.chatList.addView(linearLayout2, new LinearLayout.LayoutParams(-1, -2));
            it = it2;
            equals2 = z;
            simpleDateFormat = simpleDateFormat2;
            scrollY = i2;
            chatNearBottom = z2;
            i7 = 0;
        }
        boolean z4 = chatNearBottom;
        final int i9 = scrollY;
        if (equals) {
            r11 = false;
            i = Math.max(0, chatFor.size() - i6);
        } else {
            r11 = false;
            i = 0;
        }
        this.chatRenderedKey = this.currentChat;
        this.chatRenderedCount = chatFor.size();
        this.chatForceScrollBottom = r11;
        ChatScrollPolicy.Action decide = ChatScrollPolicy.decide(z4, z3, i);
        if (decide == ChatScrollPolicy.Action.SCROLL_TO_BOTTOM) {
            this.chatNewBelow = 0;
            updateChatNewBelowPill();
            ScrollView scrollView2 = this.chatScroll;
            if (scrollView2 != null) {
                scrollView2.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda211
                    @Override // java.lang.Runnable
                    public final void run() {
                        MainActivity.this.m193lambda$refreshChat$79$nldxjunglejl1MainActivity();
                    }
                });
                return;
            }
            return;
        }
        if (decide == ChatScrollPolicy.Action.KEEP_POSITION_NEW_BELOW) {
            this.chatNewBelow += i;
        }
        updateChatNewBelowPill();
        ScrollView scrollView3 = this.chatScroll;
        if (scrollView3 != null) {
            scrollView3.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda212
                @Override // java.lang.Runnable
                public final void run() {
                    MainActivity.this.m194lambda$refreshChat$80$nldxjunglejl1MainActivity(i9);
                }
            });
        }
    }

    /* renamed from: lambda$refreshChat$76$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m190lambda$refreshChat$76$nldxjunglejl1MainActivity(Button button, Msg msg, View view) {
        button.setEnabled(false);
        button.setText("Resending…");
        resendNotSent(msg);
        if (this.currentTab == 0) {
            refreshChat();
        }
    }

    /* renamed from: lambda$refreshChat$77$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m191lambda$refreshChat$77$nldxjunglejl1MainActivity(Msg msg, View view) {
        showMessageDetails(msg);
    }

    /* renamed from: lambda$refreshChat$78$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m192lambda$refreshChat$78$nldxjunglejl1MainActivity(Msg msg, View view) {
        showMessageDetails(msg);
        return true;
    }

    /* renamed from: lambda$refreshChat$79$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m193lambda$refreshChat$79$nldxjunglejl1MainActivity() {
        this.chatScroll.fullScroll(130);
    }

    /* renamed from: lambda$refreshChat$80$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m194lambda$refreshChat$80$nldxjunglejl1MainActivity(int i) {
        this.chatScroll.scrollTo(0, i);
    }

    private void showMessageDetails(final Msg msg) {
        int i;
        int i2;
        String waitingLabel;
        MessageDisplay.Display display = MessageDisplay.display(msg.text, msg.from, msg.ack);
        StringBuilder sb = new StringBuilder();
        sb.append("From: ").append(msg.mine ? "You (" + msg.from + ")" : msg.from).append('\n');
        sb.append("To: ").append("*".equals(msg.dst) ? "Channel (all stations)" : msg.dst).append('\n');
        sb.append("Time: ").append(new SimpleDateFormat("dd MMM HH:mm:ss", Locale.US).format(new Date(msg.at))).append('\n');
        String str = display.grid;
        Station station = this.stations.get(msg.from);
        if (str.isEmpty() && station != null && !station.grid.isEmpty()) {
            str = station.grid;
        }
        if (!str.isEmpty()) {
            sb.append("Grid: ").append(str).append('\n');
        }
        if (!display.gps.isEmpty()) {
            sb.append("GPS: ").append(display.gps).append('\n');
        }
        if (!msg.mine) {
            Distance.Parsed parse = Distance.parse(msg.text);
            if (parse == null && !str.isEmpty()) {
                parse = Distance.parseGrid(str);
            }
            String distanceLabel = distanceLabel(parse);
            if (!distanceLabel.isEmpty()) {
                sb.append("Distance: ").append(distanceLabel).append('\n');
            }
        }
        if (msg.snr != null) {
            sb.append("SNR: ").append(SignalMeter.formatDb(msg.snr.doubleValue())).append("\n");
        }
        if (msg.ackEntry != null) {
            sb.append("ACK: ");
            long currentTimeMillis = System.currentTimeMillis();
            switch (msg.ackEntry.state) {
                case ACKED:
                    sb.append("received ✓");
                    if (msg.ackEntry.ackAt > 0) {
                        sb.append(" at ").append(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(msg.ackEntry.ackAt)));
                        break;
                    }
                    break;
                case GAVE_UP:
                    if (msg.ackEntry.maxAttempts > 0) {
                        i = msg.ackEntry.maxAttempts;
                    } else {
                        i = this.ackAttempts;
                    }
                    sb.append(AckRetry.gaveUpLabel(i));
                    sb.append("\nSend again below resends it manually as a new message.");
                    break;
                case FAILED:
                    sb.append("failed — ").append(msg.ackEntry.failReason);
                    break;
                case UNKNOWN:
                    sb.append(AckRetry.unknownLabel());
                    sb.append("\nSend again below resends it manually as a new message.");
                    break;
                default:
                    if (msg.viaBt) {
                        waitingLabel = AckRetry.radioWaitingLabel(msg.at, currentTimeMillis);
                    } else {
                        int max = Math.max(1, msg.ackEntry.attempt);
                        if (msg.ackEntry.maxAttempts > 0) {
                            i2 = msg.ackEntry.maxAttempts;
                        } else {
                            i2 = this.ackAttempts;
                        }
                        waitingLabel = AckRetry.waitingLabel(max, i2, msg.ackEntry.nextAttemptAt, currentTimeMillis);
                    }
                    sb.append(waitingLabel);
                    break;
            }
            sb.append('\n');
        }
        if (msg.status != null && !msg.status.isEmpty()) {
            sb.append("Status: ").append(msg.status).append('\n');
        }
        if (msg.repeatCount > 1) {
            sb.append("Heard ").append(msg.repeatCount).append("x (retransmitted)\n");
        }
        if (msg.relayCount > 0) {
            sb.append("↻ Repeated ").append(msg.relayCount).append("x");
            if (msg.relayVia != null && !msg.relayVia.isEmpty()) {
                sb.append(" via ").append(msg.relayVia);
            }
            sb.append('\n');
            if (msg.relayDetail != null && !msg.relayDetail.isEmpty()) {
                sb.append(msg.relayDetail).append('\n');
            }
        }
        if (msg.text != null && !msg.text.equals(display.text)) {
            sb.append("\n\nOn air: ").append(msg.text);
        }
        TextView text = text(sb.toString().trim(), 15, TEXT);
        text.setPadding(dp(20), dp(16), dp(20), dp(8));
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.addView(text);
        Button button = new Button(this);
        button.setText("🗑 Delete message");
        button.setTextColor(AMBER);
        button.setAllCaps(false);
        button.setBackground(rounded(SECONDARY, dp(12), SECONDARY_BORDER));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(dp(20), dp(8), dp(20), dp(16));
        linearLayout.addView(button, layoutParams);
        AlertDialog.Builder view = new AlertDialog.Builder(this).setTitle(display.text).setView(linearLayout);
        String str2 = null;
        AlertDialog.Builder negativeButton = view.setNegativeButton("Close", (DialogInterface.OnClickListener) null);
        if (msg.mine) {
            if (!"*".equals(msg.dst)) {
                str2 = msg.dst;
            }
        } else if (msg.chatKey != null && !"*".equals(msg.chatKey)) {
            str2 = msg.chatKey;
        } else if (!ChatRouting.sameStation(msg.from, effectiveIdentity())) {
            str2 = msg.from;
        }
        if (str2 != null && !"?".equals(str2)) {
            final String fstr2 = str2;
            negativeButton.setPositiveButton("Reply to " + str2, new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda160
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i3) {
                    MainActivity.this.m219lambda$showMessageDetails$81$nldxjunglejl1MainActivity(fstr2, dialogInterface, i3);
                }
            });
        } else if (msg.chatKey != null && !msg.chatKey.equals(this.currentChat)) {
            negativeButton.setPositiveButton("Open chat", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda161
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i3) {
                    MainActivity.this.m220lambda$showMessageDetails$82$nldxjunglejl1MainActivity(msg, dialogInterface, i3);
                }
            });
        }
        if (msg.mine && msg.ackEntry != null && msg.rawText != null && !msg.rawText.isEmpty() && msg.ackEntry.state != AckTracker.State.ACKED) {
            negativeButton.setNeutralButton("Send again", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda162
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i3) {
                    MainActivity.this.m221lambda$showMessageDetails$83$nldxjunglejl1MainActivity(msg, dialogInterface, i3);
                }
            });
        }
        final AlertDialog create = negativeButton.create();
        button.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda163
            @Override // android.view.View.OnClickListener
            public final void onClick(View view2) {
                MainActivity.this.m222lambda$showMessageDetails$84$nldxjunglejl1MainActivity(create, msg, view2);
            }
        });
        create.show();
    }

    /* renamed from: lambda$showMessageDetails$81$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m219lambda$showMessageDetails$81$nldxjunglejl1MainActivity(String str, DialogInterface dialogInterface, int i) {
        openStationChat(str);
    }

    /* renamed from: lambda$showMessageDetails$82$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m220lambda$showMessageDetails$82$nldxjunglejl1MainActivity(Msg msg, DialogInterface dialogInterface, int i) {
        openChat(msg.chatKey);
    }

    /* renamed from: lambda$showMessageDetails$83$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m221lambda$showMessageDetails$83$nldxjunglejl1MainActivity(Msg msg, DialogInterface dialogInterface, int i) {
        resendMessage(msg);
    }

    /* renamed from: lambda$showMessageDetails$84$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m222lambda$showMessageDetails$84$nldxjunglejl1MainActivity(AlertDialog alertDialog, Msg msg, View view) {
        alertDialog.dismiss();
        deleteMessage(msg);
    }

    private void resendMessage(Msg msg) {
        if (msg == null || msg.rawText == null || msg.dst == null) {
            return;
        }
        setStatus("Sending again to " + msg.dst + "…");
        sendText(msg.rawText, msg.dst);
    }

    private void showStationDetails(final Station station) {
        String str;
        String str2;
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);
        StringBuilder sb = new StringBuilder();
        StringBuilder append = sb.append("Last heard: ").append(simpleDateFormat.format(new Date(station.lastAt)));
        if (station.viaRelay) {
            str = " (↻ via " + (station.lastVia.isEmpty() ? "repeater" : station.lastVia) + " — originator plotted, SNR/distance are direct-path only)";
        } else {
            str = "";
        }
        append.append(str).append('\n');
        if (!station.grid.isEmpty()) {
            sb.append("Grid: ").append(station.grid).append('\n');
        }
        String distanceLabel = distanceLabel(Distance.parseGrid(station.grid));
        if (!distanceLabel.isEmpty()) {
            sb.append("Distance: ").append(distanceLabel).append('\n');
        }
        if (station.snr != null) {
            sb.append("SNR: ").append(SignalMeter.formatDb(station.snr.doubleValue())).append("\n");
        }
        TextView text = text(sb.toString().trim(), 15, INK);
        text.setPadding(dp(20), dp(16), dp(20), dp(4));
        LinearLayout linearLayout = new LinearLayout(this);
        boolean z = true;
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(CREAM);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setGravity(16);
        linearLayout2.setPadding(dp(20), dp(16), dp(20), 0);
        ImageView imageView = new ImageView(this);
        imageView.setImageResource(avatarResId(station.identity));
        imageView.setContentDescription("Monkey avatar of " + station.identity);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        layoutParams.rightMargin = dp(12);
        linearLayout2.addView(imageView, layoutParams);
        TextView text2 = text(station.identity, 20, nameColor(station.identity));
        text2.setTypeface(Typeface.DEFAULT_BOLD);
        linearLayout2.addView(text2);
        linearLayout.addView(linearLayout2);
        linearLayout.addView(text);
        LinearLayout meters = new LinearLayout(this);
        meters.setOrientation(LinearLayout.VERTICAL);
        meters.setPadding(dp(20), dp(4), dp(20), dp(2));
        meters.addView(signalMeters(station, true));
        meters.addView(text(pingHistoryText(station), 14,
                INK_MUTED));
        linearLayout.addView(meters);
        this.pingPopupIdentity = station.identity;
        boolean sameStation = ChatRouting.sameStation(station.identity, effectiveIdentity());
        if (sameStation) {
            str2 = "That is your own station.";
        } else if (this.pingTracker.isPending(station.identity)) {
            str2 = "📡 Ping sent — waiting for "
                    + (this.pingTracker.kindOf(station.identity) == PingTracker.Kind.ACK ? "ACK" : "PONG")
                    + " from " + station.identity + "…";
        } else if (this.connectionMode == 1) {
            str2 = "Ping via Monkey Talkie sends a directed PING message; the station's automatic ACK is the answer (the peer sees PING in chat).";
        } else {
            str2 = "Ping sends a directed PING and waits for PONG.";
        }
        TextView text3 = text(str2, 14, INK_MUTED);
        this.pingStatusView = text3;
        text3.setPadding(dp(20), dp(6), dp(20), dp(4));
        linearLayout.addView(this.pingStatusView);
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(0);
        linearLayout3.setPadding(dp(14), dp(8), dp(14), dp(14));
        Button creamButton = creamButton("💬 Chat", true);
        Button creamButton2 = creamButton("📡 Ping", false);
        this.pingButton = creamButton2;
        if (sameStation || this.pingTracker.isPending(station.identity)) {
            z = false;
        }
        creamButton2.setEnabled(z);
        Button creamButton3 = creamButton("Close", false);
        LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams2.rightMargin = dp(8);
        linearLayout3.addView(creamButton, layoutParams2);
        LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(0, -2, 1.0f);
        layoutParams3.rightMargin = dp(8);
        linearLayout3.addView(creamButton2, layoutParams3);
        linearLayout3.addView(creamButton3, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout3);
        final AlertDialog create = new AlertDialog.Builder(this).setView(linearLayout).create();
        create.setOnDismissListener(new DialogInterface.OnDismissListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda2
            @Override // android.content.DialogInterface.OnDismissListener
            public final void onDismiss(DialogInterface dialogInterface) {
                MainActivity.this.m225lambda$showStationDetails$85$nldxjunglejl1MainActivity(dialogInterface);
            }
        });
        creamButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m226lambda$showStationDetails$86$nldxjunglejl1MainActivity(create, station, view);
            }
        });
        creamButton2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda4
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m227lambda$showStationDetails$87$nldxjunglejl1MainActivity(station, view);
            }
        });
        creamButton3.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda5
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                create.dismiss();
            }
        });
        create.show();
    }

    /* renamed from: lambda$showStationDetails$85$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m225lambda$showStationDetails$85$nldxjunglejl1MainActivity(DialogInterface dialogInterface) {
        this.pingStatusView = null;
        this.pingButton = null;
        this.pingPopupIdentity = "";
    }

    /* renamed from: lambda$showStationDetails$86$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m226lambda$showStationDetails$86$nldxjunglejl1MainActivity(AlertDialog alertDialog, Station station, View view) {
        alertDialog.dismiss();
        openStationChat(station.identity);
    }

    /* renamed from: lambda$showStationDetails$87$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m227lambda$showStationDetails$87$nldxjunglejl1MainActivity(Station station, View view) {
        pingStation(station.identity);
    }

    private LinearLayout creamCard() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackground(rounded(CREAM_PANEL, dp(14), CREAM_LINE));
        linearLayout.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(8);
        linearLayout.setLayoutParams(layoutParams);
        return linearLayout;
    }

    private TextView creamSectionTitle(String str) {
        TextView text = text(str, 18, Color.parseColor("#14532D"));
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setPadding(0, dp(14), 0, dp(6));
        return text;
    }

    private Button creamActionButton(String str, boolean z) {
        Button creamButton = creamButton(str, z);
        creamButton.setGravity(17);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.topMargin = dp(8);
        creamButton.setLayoutParams(layoutParams);
        return creamButton;
    }

    private Button creamButton(String str, boolean z) {
        Button button = new Button(this);
        button.setText(str);
        button.setTextSize(15.0f);
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        button.setTextColor(z ? YELLOW_TEXT : INK);
        if (z) {
            button.setTypeface(Typeface.DEFAULT_BOLD);
        }
        button.setBackground(z ? rounded(YELLOW, dp(14)) : rounded(CREAM_PANEL, dp(14), CREAM_LINE));
        return button;
    }

    private View buildStationsTab() {
        pruneOwnStation();
        boolean z;
        String str;
        String str2;
        String sb;
        String str3;
        ScrollView scrollView = new ScrollView(this);
        int i = CREAM;
        scrollView.setBackgroundColor(i);
        LinearLayout page = page();
        page.setBackgroundColor(i);
        scrollView.addView(page);
        page.addView(creamSectionTitle("Heard stations"));
        int i2 = INK_MUTED;
        page.addView(text("Tap a station to chat with it right away; long-press for details and ping.", 13, i2));
        if (this.stations.isEmpty()) {
            page.addView(text("Nobody heard yet. Stations appear here when a JL1 frame is decoded.", 15, i2));
        }
        SimpleDateFormat simpleDateFormat = new SimpleDateFormat("HH:mm:ss", Locale.US);
        Iterator<Station> it = this.stations.values().iterator();
        while (true) {
            z = false;
            if (!it.hasNext()) {
                break;
            }
            final Station next = it.next();
            LinearLayout creamCard = creamCard();
            TextView text = text(next.identity, 17, nameColor(next.identity));
            text.setTypeface(Typeface.DEFAULT_BOLD);
            String distanceLabel = distanceLabel(Distance.parseGrid(next.grid));
            StringBuilder append = new StringBuilder().append("Last ").append(simpleDateFormat.format(new Date(next.lastAt)));
            String str4 = "";
            if (next.viaRelay) {
                str3 = " · ↻ via " + (next.lastVia.isEmpty() ? "repeater" : next.lastVia);
            } else {
                str3 = "";
            }
            StringBuilder append2 = append.append(str3).append(next.snr != null ? " · SNR " + SignalMeter.formatDb(next.snr.doubleValue()) : "").append(next.grid.isEmpty() ? "" : " · " + next.grid);
            if (!distanceLabel.isEmpty()) {
                str4 = " · 📍 " + distanceLabel;
            }
            String sb2 = append2.append(str4).toString();
            LinearLayout linearLayout = new LinearLayout(this);
            linearLayout.setOrientation(0);
            linearLayout.setGravity(16);
            ImageView imageView = new ImageView(this);
            imageView.setImageResource(avatarResId(next.identity));
            imageView.setContentDescription("Monkey avatar of " + next.identity);
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(dp(44), dp(44));
            layoutParams.rightMargin = dp(10);
            linearLayout.addView(imageView, layoutParams);
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(1);
            linearLayout2.addView(text);
            linearLayout2.addView(text(sb2, 13, INK_MUTED));
            linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
            linearLayout.addView(signalMeters(next, false));
            creamCard.addView(linearLayout);
            boolean onMap = MapMath.heardOnMapEnabled(
                    next.hasPos);
            Button heardOnMap = creamButton(onMap
                    ? "🗺 Heard on map"
                    : "🗺 Heard on map — no position yet",
                    false);
            heardOnMap.setEnabled(onMap);
            heardOnMap.setAlpha(onMap ? 1.0f : 0.45f);
            heardOnMap.setContentDescription(onMap
                    ? "Show " + next.identity + " on the map"
                    : next.identity
                            + " has no position yet");
            heardOnMap.setOnClickListener(v -> {
                this.mapSelected = next.identity;
                this.mapFocusIdentity = next.identity;
                this.mapChromeVisible = true;
                showTab(TAB_MAP);
            });
            creamCard.addView(heardOnMap);
            creamCard.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda63
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m153lambda$buildStationsTab$89$nldxjunglejl1MainActivity(next, view);
                }
            });
            creamCard.setOnLongClickListener(new View.OnLongClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda64
                @Override // android.view.View.OnLongClickListener
                public final boolean onLongClick(View view) {
                    return MainActivity.this.m154lambda$buildStationsTab$90$nldxjunglejl1MainActivity(next, view);
                }
            });
            page.addView(creamCard);
        }
        Button creamActionButton = creamActionButton("Send HELLO (broadcast)", true);
        creamActionButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda65
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m155lambda$buildStationsTab$91$nldxjunglejl1MainActivity(view);
            }
        });
        page.addView(creamActionButton);
        Button creamActionButton2 = creamActionButton("Send CQ", false);
        creamActionButton2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda66
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m156lambda$buildStationsTab$92$nldxjunglejl1MainActivity(view);
            }
        });
        page.addView(creamActionButton2);
        BeaconController beaconController = this.beacon;
        if (beaconController != null && beaconController.isOn()) {
            z = true;
        }
        if (z) {
            str = "Beacon: ON (HELLO every 5 min) — tap to stop";
        } else {
            str = "Beacon: OFF — tap to send HELLO every 5 min";
        }
        Button creamActionButton3 = creamActionButton(str, z);
        creamActionButton3.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda67
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m157lambda$buildStationsTab$93$nldxjunglejl1MainActivity(view);
            }
        });
        page.addView(creamActionButton3);
        if (this.connectionMode == 1) {
            sb = "HELLO, CQ and the beacon go through the Monkey Talkie over Bluetooth (binary JL1); the header and a toast show queued/refused.";
        } else {
            StringBuilder append3 = new StringBuilder().append("HELLO, CQ and the beacon go out acoustically; ");
            if (voxActive()) {
                str2 = "VOX keys the radio automatically.";
            } else {
                str2 = "hold the radio PTT for each tone.";
            }
            sb = append3.append(str2).toString();
        }
        page.addView(text(sb, 13, INK_MUTED));
        return scrollView;
    }

    /* renamed from: lambda$buildStationsTab$89$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m153lambda$buildStationsTab$89$nldxjunglejl1MainActivity(Station station, View view) {
        openStationChat(station.identity);
    }

    /* renamed from: lambda$buildStationsTab$90$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m154lambda$buildStationsTab$90$nldxjunglejl1MainActivity(Station station, View view) {
        showStationDetails(station);
        return true;
    }

    /* renamed from: lambda$buildStationsTab$91$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m155lambda$buildStationsTab$91$nldxjunglejl1MainActivity(View view) {
        sendHello();
    }

    /* renamed from: lambda$buildStationsTab$92$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m156lambda$buildStationsTab$92$nldxjunglejl1MainActivity(View view) {
        sendCq();
    }

    /* renamed from: lambda$buildStationsTab$93$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m157lambda$buildStationsTab$93$nldxjunglejl1MainActivity(View view) {
        if (this.beacon.isOn()) {
            this.beacon.stop();
            setStatus("Beacon stopped");
            toast("Beacon stopped");
        } else if (this.beacon.start()) {
            setStatus("Beacon on — HELLO now, then every 5 min");
            toast("Beacon on — HELLO every 5 min");
        }
        showTab(1);
    }

    private View buildQuickTab() {
        String str;
        ScrollView scrollView = new ScrollView(this);
        int i = CREAM;
        scrollView.setBackgroundColor(i);
        LinearLayout page = page();
        page.setBackgroundColor(i);
        scrollView.addView(page);
        page.addView(creamSectionTitle("⚡ Quick Send templates"));
        int i2 = INK_MUTED;
        page.addView(text("Opened from the + in the composer; tap Chat below to go back to the chats.", 13, i2));
        if (this.connectionMode == 1) {
            str = "Tap sends the template through the Monkey Talkie over Bluetooth; the radio puts its own callsign in front, e.g. \"QRV VOICE\" goes out as the radio's callsign + QRV VOICE. ✎ edits a template, long-press sets your favourite.";
        } else {
            str = "Tap sends to the channel with your callsign in front, e.g. \"" + this.callsign + " QRV VOICE\". ✎ edits a template, long-press sets your favourite.";
        }
        page.addView(text(str, 14, i2));
        Button creamActionButton = creamActionButton("★ Favourite: " + (this.connectionMode == 1 ? "" : this.callsign + " ") + this.quickTemplates[this.favourite], true);
        creamActionButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda120
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m127lambda$buildQuickTab$94$nldxjunglejl1MainActivity(view);
            }
        });
        page.addView(creamActionButton);
        int i3 = 0;
        while (i3 < 16) {
            final int fi3 = i3;
            LinearLayout linearLayout = new LinearLayout(this);
            linearLayout.setOrientation(0);
            Locale locale = Locale.US;
            Object[] objArr = new Object[4];
            int i4 = i3 + 1;
            objArr[0] = Integer.valueOf(i4);
            String[] strArr = this.quickTemplates;
            objArr[1] = strArr[i3];
            objArr[2] = i3 == this.favourite ? "  ★" : "";
            objArr[3] = QuickTemplates.isStock(strArr, i3) ? "" : "  (edited)";
            Button creamActionButton2 = creamActionButton(String.format(locale, "%02d  %s%s%s", objArr), false);
            creamActionButton2.setGravity(8388627);
            creamActionButton2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda121
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m128lambda$buildQuickTab$95$nldxjunglejl1MainActivity(fi3, view);
                }
            });
            creamActionButton2.setOnLongClickListener(new View.OnLongClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda122
                @Override // android.view.View.OnLongClickListener
                public final boolean onLongClick(View view) {
                    return MainActivity.this.m129lambda$buildQuickTab$96$nldxjunglejl1MainActivity(fi3, view);
                }
            });
            linearLayout.addView(creamActionButton2, new LinearLayout.LayoutParams(0, -2, 1.0f));
            Button button = new Button(this);
            button.setText("✎");
            button.setTextSize(16.0f);
            button.setAllCaps(false);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(dp(16), dp(8), dp(16), dp(8));
            button.setTextColor(INK);
            button.setBackground(rounded(CREAM_PANEL, dp(12), CREAM_LINE));
            button.setContentDescription("Edit template " + i4 + ": " + this.quickTemplates[i3]);
            button.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda123
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m130lambda$buildQuickTab$97$nldxjunglejl1MainActivity(fi3, view);
                }
            });
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-2, -2);
            layoutParams.leftMargin = dp(8);
            layoutParams.topMargin = dp(8);
            linearLayout.addView(button, layoutParams);
            page.addView(linearLayout);
            i3 = i4;
        }
        if (QuickTemplates.anyEdited(this.quickTemplates)) {
            Button creamActionButton3 = creamActionButton("↺ Reset all templates to defaults", false);
            creamActionButton3.setTextColor(RED);
            creamActionButton3.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda124
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m132lambda$buildQuickTab$99$nldxjunglejl1MainActivity(view);
                }
            });
            page.addView(creamActionButton3);
        }
        return scrollView;
    }

    /* renamed from: lambda$buildQuickTab$94$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m127lambda$buildQuickTab$94$nldxjunglejl1MainActivity(View view) {
        sendQuick(this.favourite);
    }

    /* renamed from: lambda$buildQuickTab$95$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m128lambda$buildQuickTab$95$nldxjunglejl1MainActivity(int i, View view) {
        sendQuick(i);
    }

    /* renamed from: lambda$buildQuickTab$96$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ boolean m129lambda$buildQuickTab$96$nldxjunglejl1MainActivity(int i, View view) {
        this.favourite = i;
        this.prefs.edit().putInt("favourite", this.favourite).apply();
        toast("Favourite: " + this.quickTemplates[i]);
        showTab(2);
        return true;
    }

    /* renamed from: lambda$buildQuickTab$97$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m130lambda$buildQuickTab$97$nldxjunglejl1MainActivity(int i, View view) {
        editQuickTemplate(i);
    }

    /* renamed from: lambda$buildQuickTab$99$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m132lambda$buildQuickTab$99$nldxjunglejl1MainActivity(View view) {
        new AlertDialog.Builder(this).setTitle("Reset all templates?").setMessage("All 16 Quick Send templates go back to the stock texts. Your favourite slot stays the favourite.").setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton("Reset all", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda130
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m131lambda$buildQuickTab$98$nldxjunglejl1MainActivity(dialogInterface, i);
            }
        }).show();
    }

    /* renamed from: lambda$buildQuickTab$98$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m131lambda$buildQuickTab$98$nldxjunglejl1MainActivity(DialogInterface dialogInterface, int i) {
        this.quickTemplates = QuickTemplates.defaults();
        saveQuickTemplates();
        toast("Templates reset to defaults");
        showTab(2);
    }

    private void saveQuickTemplates() {
        this.prefs.edit().putString("quickTemplates", QuickTemplates.encode(this.quickTemplates)).apply();
    }

    private void editQuickTemplate(final int i) {
        final EditText editText = new EditText(this);
        editText.setText(this.quickTemplates[i]);
        editText.setSelection(editText.getText().length());
        editText.setSingleLine(true);
        editText.setTextColor(TEXT);
        editText.setBackground(rounded(TILE, dp(10), LINE));
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(20), dp(8), dp(20), dp(4));
        linearLayout.addView(editText);
        linearLayout.addView(text("Default: " + QuickTemplates.DEFAULTS[i] + "\nMax 48 bytes on air — the callsign (and grid) is added around it (64 bytes total), and an emoji counts as 4 bytes, so keep it short.", 13, MUTED));
        AlertDialog.Builder positiveButton = new AlertDialog.Builder(this).setTitle(String.format(Locale.US, "Edit template %02d", Integer.valueOf(i + 1))).setView(linearLayout).setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton("Save", (DialogInterface.OnClickListener) null);
        if (!QuickTemplates.isStock(this.quickTemplates, i)) {
            positiveButton.setNeutralButton("Reset to default", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda81
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i2) {
                    MainActivity.this.m160lambda$editQuickTemplate$100$nldxjunglejl1MainActivity(i, dialogInterface, i2);
                }
            });
        }
        final AlertDialog create = positiveButton.create();
        create.show();
        create.getButton(-1).setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda82
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m161lambda$editQuickTemplate$101$nldxjunglejl1MainActivity(editText, i, create, view);
            }
        });
    }

    /* renamed from: lambda$editQuickTemplate$100$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m160lambda$editQuickTemplate$100$nldxjunglejl1MainActivity(int i, DialogInterface dialogInterface, int i2) {
        this.quickTemplates = QuickTemplates.resetSlot(this.quickTemplates, i);
        saveQuickTemplates();
        toast("Template " + (i + 1) + " reset: " + this.quickTemplates[i]);
        showTab(2);
    }

    /* renamed from: lambda$editQuickTemplate$101$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m161lambda$editQuickTemplate$101$nldxjunglejl1MainActivity(EditText editText, int i, AlertDialog alertDialog, View view) {
        String str;
        String obj = editText.getText().toString();
        QuickTemplates.Validation validate = QuickTemplates.validate(obj);
        if (validate != QuickTemplates.Validation.OK) {
            toast(QuickTemplates.validationMessage(validate));
            return;
        }
        this.quickTemplates = QuickTemplates.withSlot(this.quickTemplates, i, obj);
        saveQuickTemplates();
        alertDialog.dismiss();
        if (QuickTemplates.isLong(obj)) {
            str = "Saved — long template: with callsign/grid it may pass 64 bytes on air (emoji = 4)";
        } else {
            str = "Template " + (i + 1) + " saved: " + this.quickTemplates[i];
        }
        toast(str);
        showTab(2);
    }

    private void buildEncryptionSection(LinearLayout linearLayout) {
        String str;
        String str2;
        String str3;
        String str4;
        String str5;
        linearLayout.addView(sectionTitle("Encryption 🔒"));
        int i = AMBER;
        TextView text = text("⚠ WARNING: Encrypted traffic may not be allowed on amateur, PMR or CB bands in many countries. It is your responsibility to check your local rules before switching this on. Your callsign/identification stays readable (header + prefix), both sides need the same key, and a lost key means the messages stay unreadable.\n\n⚠ WAARSCHUWING: Versleuteld verkeer is op amateur-, PMR- of CB-banden in veel landen mogelijk niet toegestaan. Het is jouw verantwoordelijkheid om de lokale regels te controleren voordat je dit aanzet. Je callsign/identificatie blijft leesbaar (header + prefix), beide kanten hebben dezelfde sleutel nodig, en een verloren sleutel betekent dat de berichten onleesbaar blijven.", 14, i);
        text.setPadding(dp(12), dp(10), dp(12), dp(10));
        text.setBackground(rounded(TILE, dp(10), i));
        linearLayout.addView(text);
        linearLayout.addView(text("⚠ Key derivation changed (8192 PBKDF2 rounds, aligned with the fixed Monkey Talkie firmware): a key set with an older build/firmware (50000 rounds) no longer matches. Re-set the same passphrase on BOTH sides (app key and/or radio key) before using encryption.\n\n⚠ De sleutelafleiding is veranderd (8192 PBKDF2-rondes, gelijk aan de herstelde Monkey Talkie-firmware): een sleutel die met een oudere build/firmware is gezet (50000 rondes) past niet meer. Zet dezelfde passphrase opnieuw aan BEIDE kanten (app-sleutel en/of porto-sleutel) voordat je versleuteling gebruikt.", 14, i));
        boolean z = false;
        if (this.connectionMode == 0) {
            String str6 = "Audio mode: the app encrypts chat, CQ and Quick Send words with the app key below. Callsign/grid prefix and header stay readable; HELLO/beacon stay plain. Incoming encrypted messages open with the app key; without the matching key you see 🔒 Encrypted message. Encrypted text is limited to about " + Jl1Crypto.maxWordsBytes(encPrefix(false)) + " bytes with your current prefix (emoji count as 4 bytes) — longer messages are refused, never cut off.";
            int i2 = MUTED;
            linearLayout.addView(text(str6, 14, i2));
            if (this.encEnabled) {
                str4 = "App encryption: ON — tap to turn off";
            } else {
                str4 = "App encryption: OFF — tap to turn on";
            }
            Button actionButton = actionButton(str4);
            actionButton.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda151
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m100lambda$buildEncryptionSection$102$nldxjunglejl1MainActivity(view);
                }
            });
            linearLayout.addView(actionButton);
            if (this.encKey == null) {
                str5 = "App key: not set";
            } else {
                str5 = "App key: set (passphrase is not stored; only the derived key is kept on this phone)";
            }
            linearLayout.addView(text(str5, 13, i2));
            final EditText maskedPassphraseInput = maskedPassphraseInput("Passphrase — same on both sides");
            linearLayout.addView(maskedPassphraseInput);
            final Button actionButton2 = actionButton(this.encDeriving ? "Deriving app key…" : "Set app key");
            actionButton2.setEnabled(!this.encDeriving);
            actionButton2.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda152
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    MainActivity.this.m103lambda$buildEncryptionSection$105$nldxjunglejl1MainActivity(maskedPassphraseInput, actionButton2, view);
                }
            });
            linearLayout.addView(actionButton2);
            if (this.encKey != null) {
                Button actionButton3 = actionButton("Clear app key");
                actionButton3.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda153
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        MainActivity.this.m105lambda$buildEncryptionSection$107$nldxjunglejl1MainActivity(view);
                    }
                });
                linearLayout.addView(actionButton3);
                return;
            }
            return;
        }
        int i3 = MUTED;
        linearLayout.addView(text("Monkey Talkie mode: encryption and the key live in the radio — the app does not encrypt app-side and the app key is not used here. Set the radio key below; the passphrase goes over Bluetooth to the radio, which keeps only the derived key. The app does not store it.", 14, i3));
        if (!this.bt.isReady()) {
            str = "Radio ENC: unknown — connect the Monkey Talkie first";
        } else if (this.radioStatus == null) {
            str = "Radio ENC: unknown — waiting for radio status";
        } else {
            str = "Radio ENC: " + this.radioStatus.encLine().replace("radio ENC ", "");
        }
        linearLayout.addView(text(str, 15, TEXT));
        FerriteLink.Jl1Status jl1Status = this.radioStatus;
        if (jl1Status != null && jl1Status.encKnown && this.radioStatus.encOn) {
            z = true;
        }
        if (z) {
            str2 = "Radio encryption: ON — tap to turn off";
        } else {
            str2 = "Radio encryption: OFF/unknown — tap to turn on";
        }
        final boolean fz = z;
        Button actionButton4 = actionButton(str2);
        actionButton4.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda154
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m107lambda$buildEncryptionSection$109$nldxjunglejl1MainActivity(fz, view);
            }
        });
        linearLayout.addView(actionButton4);
        final EditText maskedPassphraseInput2 = maskedPassphraseInput("Passphrase for the radio — same on both sides");
        linearLayout.addView(maskedPassphraseInput2);
        Button actionButton5 = actionButton(this.ferrite.isSettingKey() ? "Setting key in radio…" : "Set key in radio");
        actionButton5.setEnabled(true ^ this.ferrite.isSettingKey());
        actionButton5.setOnClickListener(new View.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda155
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                MainActivity.this.m109lambda$buildEncryptionSection$111$nldxjunglejl1MainActivity(maskedPassphraseInput2, view);
            }
        });
        linearLayout.addView(actionButton5);
        if (this.encKey == null) {
            str3 = "App key: not set (only used in Audio mode)";
        } else {
            str3 = "App key: set for Audio mode — not used in Monkey Talkie mode";
        }
        linearLayout.addView(text(str3, 13, i3));
    }

    /* renamed from: lambda$buildEncryptionSection$102$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m100lambda$buildEncryptionSection$102$nldxjunglejl1MainActivity(View view) {
        String str;
        boolean z = this.encEnabled;
        if (!z && this.encKey == null) {
            toast("Set an app key first (below), then turn encryption on");
            return;
        }
        this.encEnabled = !z;
        this.prefs.edit().putBoolean("encEnabled", this.encEnabled).apply();
        if (this.encEnabled) {
            str = "🔒 App encryption on (Audio mode)";
        } else {
            str = "App encryption off";
        }
        setStatus(str);
        showTab(6);
    }

    /* renamed from: lambda$buildEncryptionSection$105$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m103lambda$buildEncryptionSection$105$nldxjunglejl1MainActivity(EditText editText, Button button, View view) {
        if (this.encDeriving) {
            return;
        }
        final String obj = editText.getText().toString();
        if (obj.isEmpty()) {
            toast("Type a passphrase first");
            return;
        }
        editText.setText("");
        this.encDeriving = true;
        button.setEnabled(false);
        button.setText("Deriving app key…");
        setStatus("🔒 Deriving app key…");
        new Thread(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda98
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m102lambda$buildEncryptionSection$104$nldxjunglejl1MainActivity(obj);
            }
        }, "jl1-kdf").start();
    }

    /* renamed from: lambda$buildEncryptionSection$104$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m102lambda$buildEncryptionSection$104$nldxjunglejl1MainActivity(String str) {
        final byte[] deriveKey = Jl1Crypto.deriveKey(str);
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda62
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m101lambda$buildEncryptionSection$103$nldxjunglejl1MainActivity(deriveKey);
            }
        });
    }

    /* renamed from: lambda$buildEncryptionSection$103$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m101lambda$buildEncryptionSection$103$nldxjunglejl1MainActivity(byte[] bArr) {
        this.encDeriving = false;
        this.encKey = bArr;
        this.prefs.edit().putString("encKeyHex", Jl1Crypto.toHex(bArr)).apply();
        synchronized (this.session) {
            this.session.setEncryptionKey(this.encKey);
        }
        toast("🔒 App key set");
        setStatus("🔒 App key set — turn app encryption on above to send encrypted");
        showTab(6);
    }

    /* renamed from: lambda$buildEncryptionSection$107$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m105lambda$buildEncryptionSection$107$nldxjunglejl1MainActivity(View view) {
        new AlertDialog.Builder(this).setTitle("Clear app key?").setMessage("Encrypted messages can no longer be read or sent in Audio mode until you set the same passphrase again. Encryption turns off.").setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton("Clear key", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda147
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m104lambda$buildEncryptionSection$106$nldxjunglejl1MainActivity(dialogInterface, i);
            }
        }).show();
    }

    /* renamed from: lambda$buildEncryptionSection$106$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m104lambda$buildEncryptionSection$106$nldxjunglejl1MainActivity(DialogInterface dialogInterface, int i) {
        this.encKey = null;
        this.encEnabled = false;
        this.prefs.edit().remove("encKeyHex").putBoolean("encEnabled", false).apply();
        synchronized (this.session) {
            this.session.setEncryptionKey(null);
        }
        toast("App key cleared");
        showTab(6);
    }

    /* renamed from: lambda$buildEncryptionSection$109$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m107lambda$buildEncryptionSection$109$nldxjunglejl1MainActivity(boolean z, View view) {
        String str;
        if (!this.bt.isReady()) {
            toast("Connect the Monkey Talkie first (Settings → Connection)");
            return;
        }
        final boolean z2 = !z;
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        if (z2) {
            str = "Turn radio encryption ON?";
        } else {
            str = "Turn radio encryption OFF?";
        }
        builder.setTitle(str).setMessage("This changes the encryption setting in the Monkey Talkie itself (key in the radio is kept). Both sides need the same key to read each other. Check your local rules — see the warning above.").setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton(z2 ? "Turn ON" : "Turn OFF", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda190
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                MainActivity.this.m106lambda$buildEncryptionSection$108$nldxjunglejl1MainActivity(z2, dialogInterface, i);
            }
        }).show();
    }

    /* renamed from: lambda$buildEncryptionSection$108$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m106lambda$buildEncryptionSection$108$nldxjunglejl1MainActivity(boolean z, DialogInterface dialogInterface, int i) {
        setRadioEncryption(z, null);
    }

    /* renamed from: lambda$buildEncryptionSection$111$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m109lambda$buildEncryptionSection$111$nldxjunglejl1MainActivity(final EditText editText, View view) {
        if (!this.bt.isReady()) {
            toast("Connect the Monkey Talkie first (Settings → Connection)");
            return;
        }
        final String obj = editText.getText().toString();
        if (obj.isEmpty()) {
            toast("Type a passphrase first");
        } else {
            new AlertDialog.Builder(this).setTitle("Set key in radio?").setMessage("The passphrase is sent over Bluetooth to the Monkey Talkie and stored there as a derived key; the app does not keep it. Radio encryption turns ON with this key. The other side needs the same passphrase.").setNegativeButton("Cancel", (DialogInterface.OnClickListener) null).setPositiveButton("Set key in radio", new DialogInterface.OnClickListener() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda101
                @Override // android.content.DialogInterface.OnClickListener
                public final void onClick(DialogInterface dialogInterface, int i) {
                    MainActivity.this.m108lambda$buildEncryptionSection$110$nldxjunglejl1MainActivity(editText, obj, dialogInterface, i);
                }
            }).show();
        }
    }

    /* renamed from: lambda$buildEncryptionSection$110$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m108lambda$buildEncryptionSection$110$nldxjunglejl1MainActivity(EditText editText, String str, DialogInterface dialogInterface, int i) {
        editText.setText("");
        setRadioEncryption(true, str);
    }

    private EditText maskedPassphraseInput(String str) {
        EditText editText = new EditText(this);
        editText.setHint(str);
        editText.setInputType(129);
        editText.setTextColor(TEXT);
        editText.setHintTextColor(MUTED);
        editText.setBackground(rounded(TILE, dp(10), LINE));
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));
        return editText;
    }

    private void setRadioEncryption(final boolean z, String str) {
        String str2;
        boolean z2 = (str == null || str.isEmpty()) ? false : true;
        if (this.ferrite.isSettingKey()) {
            toast("Already setting key in radio… wait for it to finish");
            return;
        }
        if (z2) {
            str2 = "🔒 Setting key in radio… this can take a while (radio derives the key) — keep the phone close";
        } else {
            str2 = "Setting radio encryption…";
        }
        setStatus(str2);
        this.ferrite.jl1SetEncryption(z, str, new FerriteClient.CommandCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda217
            @Override // nl.dxjungle.jl1.FerriteClient.CommandCallback
            public final void onDone(int i, String str3) {
                MainActivity.this.m216lambda$setRadioEncryption$115$nldxjunglejl1MainActivity(z, i, str3);
            }
        });
    }

    /* renamed from: lambda$setRadioEncryption$115$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m216lambda$setRadioEncryption$115$nldxjunglejl1MainActivity(final boolean z, final int i, final String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda20
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m215lambda$setRadioEncryption$114$nldxjunglejl1MainActivity(i, str, z);
            }
        });
    }

    /* renamed from: lambda$setRadioEncryption$114$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m215lambda$setRadioEncryption$114$nldxjunglejl1MainActivity(int i, String str, boolean z) {
        String statusName;
        String str2;
        if (i == -2) {
            if (str == null || str.trim().isEmpty()) {
                str2 = "Key-set interrupted — will check the radio ENC state after reconnect";
            } else {
                str2 = str.trim();
            }
            toast(str2);
            setStatus(str2);
            if (this.currentTab == 6) {
                showTab(6);
                return;
            }
            return;
        }
        if (i == 0) {
            String str3 = "Radio encryption off";
            toast(z ? "🔒 Radio encryption on" : "Radio encryption off");
            if (z) {
                str3 = "🔒 Radio encryption on (key in radio)";
            }
            setStatus(str3);
        } else {
            StringBuilder append = new StringBuilder().append("Radio encryption not set: ");
            if (str == null || str.trim().isEmpty()) {
                statusName = FerriteLink.statusName(i);
            } else {
                statusName = str.trim();
            }
            String sb = append.append(statusName).toString();
            toast(sb);
            setStatus(sb);
        }
        this.ferrite.jl1Status(new FerriteClient.CommandCallback() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda181
            @Override // nl.dxjungle.jl1.FerriteClient.CommandCallback
            public final void onDone(int i2, String str4) {
                MainActivity.this.m214lambda$setRadioEncryption$113$nldxjunglejl1MainActivity(i2, str4);
            }
        });
    }

    /* renamed from: lambda$setRadioEncryption$113$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m214lambda$setRadioEncryption$113$nldxjunglejl1MainActivity(int i, String str) {
        this.ui.post(new Runnable() { // from class: nl.dxjungle.jl1.MainActivity$$ExternalSyntheticLambda44
            @Override // java.lang.Runnable
            public final void run() {
                MainActivity.this.m213lambda$setRadioEncryption$112$nldxjunglejl1MainActivity();
            }
        });
    }

    /* renamed from: lambda$setRadioEncryption$112$nl-dxjungle-jl1-MainActivity, reason: not valid java name */
    /* synthetic */ void m213lambda$setRadioEncryption$112$nldxjunglejl1MainActivity() {
        if (this.currentTab == 6) {
            showTab(6);
        }
    }

    private View buildBbsTab() {
        // Chat-style BBS terminal (v0.2.44-test): small
        // one-line status bar, terminal fills the middle,
        // thin info line under it, composer [+] [message]
        // [Send] fixed at the bottom. The + panel overlays
        // the terminal instead of shifting layout. Radio
        // room is the primary offgrid route; internet
        // stays separate. BBS runs on a Jungle PC /
        // offgrid gateway; app + radio are the client.
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CREAM);
        root.setPadding(dp(10), dp(6), dp(10), dp(6));
        bbsLedRow = new LinearLayout(this);
        bbsLedRow.setOrientation(LinearLayout.HORIZONTAL);
        bbsLedRow.setGravity(Gravity.CENTER_VERTICAL);
        bbsLedRow.setBackground(rounded(
                Color.parseColor("#0B1F14"), dp(12),
                Color.parseColor("#2E6B45")));
        bbsLedRow.setPadding(dp(10), dp(4), dp(10), dp(4));
        TextView routeLabel = text(bbsShowInternet
                ? "🌐 Internet" : "📻 Radio", 12,
                Color.parseColor("#B9E986"));
        routeLabel.setTypeface(Typeface.DEFAULT_BOLD);
        bbsLedRow.addView(routeLabel);
        bbsLeds.clear();
        for (String name : (!bbsShowInternet
                && bbsConnectionless
                ? new String[]{"TX", "RX", "WAIT",
                        "ONLINE", "TIMEOUT"}
                : new String[]{"RADIO", "GATEWAY",
                        "SESSION", "TX", "RX"})) {
            TextView led = text("● " + name, 11, MUTED);
            led.setTypeface(Typeface.DEFAULT_BOLD);
            led.setGravity(Gravity.CENTER);
            bbsLeds.put(name, led);
            bbsLedRow.addView(led,
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams
                                    .WRAP_CONTENT, 1f));
        }
        root.addView(bbsLedRow,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(36)));

        // Fixed BBS menu bar (connectionless redraw
        // terminal): classic keys, always in place
        // between the LED header and the screen.
        if (!bbsShowInternet && bbsConnectionless) {
            LinearLayout menuBar = new LinearLayout(this);
            menuBar.setOrientation(
                    LinearLayout.HORIZONTAL);
            menuBar.setGravity(Gravity.CENTER_VERTICAL);
            menuBar.setPadding(0, dp(6), 0, 0);
            String[][] keys = {
                    {"LIST", "BBS LIST"},
                    {"POST", null},
                    {"USERS", "BBS USERS"},
                    {"NEXT", "BBS NEXT"},
                    {"PREV", "BBS PREV"},
                    {"HELP", "BBS HELP"}};
            for (String[] key : keys) {
                Button b = chatChip(key[0], false);
                b.setTextSize(12);
                b.setPadding(dp(10), dp(4), dp(10),
                        dp(4));
                final String wire = key[1];
                b.setOnClickListener(v -> {
                    if (wire == null) {
                        prefillBbsComposer("POST ");
                        setBbsClStatus("Type your "
                                + "message after POST, "
                                + "then Send");
                    } else {
                        bbsClSend(wire);
                    }
                });
                menuBar.addView(b,
                        new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams
                                        .WRAP_CONTENT,
                                1f));
            }
            root.addView(menuBar,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams
                                    .MATCH_PARENT,
                            ViewGroup.LayoutParams
                                    .WRAP_CONTENT));
        }

        // THE terminal: big dark square, most of the
        // screen, both routes. One view; the text swaps
        // with the route, scrollback kept per route.
        ScrollView termScroll = new ScrollView(this);
        termScroll.setBackground(rounded(
                Color.parseColor("#0B1F14"), dp(14),
                Color.parseColor("#2E6B45")));
        termScroll.setFillViewport(true);
        TextView term = text(bbsTerminalTextForRoute(),
                13, !bbsShowInternet && bbsConnectionless
                        ? Color.parseColor("#8FE388")
                        : TEXT);
        term.setTypeface(Typeface.MONOSPACE);
        term.setTextIsSelectable(true);
        term.setPadding(dp(12), dp(10), dp(12), dp(10));
        termScroll.addView(term, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        // Terminal fills the middle; the + panel overlays
        // its bottom edge instead of pushing layout
        // around ("niet te veel schuiven").
        FrameLayout termFrame = new FrameLayout(this);
        LinearLayout.LayoutParams frameLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0, 1f);
        frameLp.topMargin = dp(6);
        root.addView(termFrame, frameLp);
        termFrame.addView(termScroll,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        bbsRadioTerminalScroll = termScroll;
        bbsTerminalScroll = termScroll;
        bbsRadioTerminalView = term;
        bbsTerminalView = term;
        termScroll.post(() ->
                scrollTerminalToBottom(termScroll));
        term.setOnLongClickListener(v -> {
            copyBbsTerminalLog();
            return true;
        });

        // Thin info line directly under the terminal:
        // last event / connect stage, fixed height.
        TextView status = text("", 12,
                Color.parseColor("#14532D"));
        status.setMaxLines(2);
        status.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        status.setPadding(dp(2), dp(4), dp(2), dp(2));
        bbsRadioStatusView = status;
        bbsStatusView = status;
        bbsRadioPromptView = status;
        bbsPromptView = status;
        root.addView(status,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(40)));

        // + options panel: scrollable, above the composer,
        // hidden until + is tapped. Login fields live here
        // (not in a fixed form), so with the keyboard up
        // the panel + composer stay above it and the
        // focused field scrolls into view.
        bbsOptionsScroll = new ScrollView(this);
        bbsOptionsScroll.setBackground(rounded(CREAM_PANEL,
                dp(14), CREAM_LINE));
        bbsOptionsPanel = new LinearLayout(this);
        bbsOptionsPanel.setOrientation(
                LinearLayout.VERTICAL);
        bbsOptionsPanel.setPadding(dp(12), dp(8),
                dp(12), dp(10));
        bbsOptionsScroll.addView(bbsOptionsPanel);
        FrameLayout.LayoutParams optLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(320), Gravity.BOTTOM);
        optLp.setMargins(dp(6), 0, dp(6), dp(6));
        termFrame.addView(bbsOptionsScroll, optLp);
        bbsOptionsScroll.setVisibility(bbsOptionsOpen
                ? View.VISIBLE : View.GONE);
        buildBbsOptions(bbsOptionsPanel);

        // Composer row, identical to chat: + / pill / Send.
        LinearLayout composerRow = new LinearLayout(this);
        composerRow.setOrientation(LinearLayout.HORIZONTAL);
        composerRow.setGravity(Gravity.CENTER_VERTICAL);
        composerRow.setPadding(0, dp(6), 0, dp(2));
        bbsPlusButton = new Button(this);
        bbsPlusButton.setText(bbsOptionsOpen ? "−" : "+");
        bbsPlusButton.setTextSize(20);
        bbsPlusButton.setAllCaps(false);
        bbsPlusButton.setSingleLine(true);
        bbsPlusButton.setMinWidth(0);
        bbsPlusButton.setMinimumWidth(0);
        bbsPlusButton.setPadding(dp(14), dp(4),
                dp(14), dp(6));
        bbsPlusButton.setTextColor(INK);
        bbsPlusButton.setTypeface(Typeface.DEFAULT_BOLD);
        bbsPlusButton.setBackground(rounded(CREAM_PANEL,
                dp(22), CREAM_LINE));
        bbsPlusButton.setContentDescription(
                "BBS options — commands, route and login");
        bbsPlusButton.setOnClickListener(v -> {
            bbsOptionsOpen = !bbsOptionsOpen;
            if (bbsOptionsScroll != null) {
                bbsOptionsScroll.setVisibility(
                        bbsOptionsOpen ? View.VISIBLE
                                : View.GONE);
            }
            bbsPlusButton.setText(
                    bbsOptionsOpen ? "−" : "+");
            refreshBbsOptions();
        });
        LinearLayout.LayoutParams plusLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        plusLp.rightMargin = dp(8);
        composerRow.addView(bbsPlusButton, plusLp);

        EditText input = new EditText(this);
        input.setHint(bbsComposerHint());
        input.setTextColor(INK);
        input.setHintTextColor(INK_MUTED);
        input.setBackground(rounded(CREAM_PANEL, dp(22),
                CREAM_LINE));
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        input.setSingleLine(true);
        input.setImeOptions(android.view.inputmethod
                .EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, actionId,
                event) -> {
            bbsComposerSend();
            return true;
        });
        keepBbsFieldVisible(input);
        bbsCommandInput = input;
        bbsRadioCommandInput = input;
        composerRow.addView(input,
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f));

        bbsSendButton = new Button(this);
        bbsSendButton.setText("Send");
        bbsSendButton.setAllCaps(false);
        bbsSendButton.setSingleLine(true);
        bbsSendButton.setMinWidth(0);
        bbsSendButton.setMinimumWidth(0);
        bbsSendButton.setPadding(dp(18), dp(10),
                dp(18), dp(10));
        bbsSendButton.setTextColor(YELLOW_TEXT);
        bbsSendButton.setTypeface(Typeface.DEFAULT_BOLD);
        bbsSendButton.setBackground(rounded(YELLOW, dp(22)));
        bbsSendButton.setOnClickListener(
                v -> bbsComposerSend());
        LinearLayout.LayoutParams sendLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
        sendLp.leftMargin = dp(8);
        composerRow.addView(bbsSendButton, sendLp);
        root.addView(composerRow);

        if (bbsShowInternet) {
            setBbsStatus(bbsStatusText);
            if (bbsPromptView != null) {
                bbsPromptView.setText(bbsPrompt);
            }
        } else {
            refreshBbsRadioUi();
        }
        refreshBbsLeds();
        refreshBbsOptions();
        return root;
    }

    /** Terminal text for the route on screen. */
    private String bbsTerminalTextForRoute() {
        if (bbsShowInternet) {
            return bbsTerminal.length() == 0
                    ? "JungleBBS terminal (internet) — "
                            + "tap + and log in.\n"
                            + "Commands: B M U O L F N G S "
                            + "H Q, AREA, LIST, READ <id>, "
                            + "POST, REPLY <id>, SEND. "
                            + "While writing, a line with "
                            + "just . saves, /cancel aborts."
                    : bbsTerminal.toString();
        }
        if (bbsConnectionless) {
            if (bbsClShowDebug) {
                return bbsClDebugLog.length() == 0
                        ? "(debug log empty)"
                        : bbsClDebugLog.toString();
            }
            return bbsClCurrentScreen().render();
        }
        return bbsRadioTerminal.length() == 0
                ? "JUNGLE PUBLIC ROOM — not connected "
                        + "yet, no login needed.\n"
                        + "1. Gateway station on, same "
                        + "frequency, ENC off.\n"
                        + "2. Tap + , check the gateway ID "
                        + "(login@19XX01-1), tap Connect "
                        + "— or just type CONNECT below.\n"
                        + "3. LIST / READ / POST — leave a "
                        + "message for the station."
                : bbsRadioTerminal.toString();
    }

    private String bbsComposerHint() {
        if (bbsShowInternet) {
            return bbsClient != null
                    && bbsClient.hasSession()
                    ? "BBS command, e.g. B"
                    : "Tap + to log in, then type B";
        }
        if (bbsConnectionless) {
            return "LIST, POST <text>, or free text…";
        }
        if (bbsConnectInFlight()) {
            return "Connecting… (BYE cancels)";
        }
        return bbsRadioSession.connected
                ? "BBS command, e.g. LIST"
                : "Type CONNECT, or tap + for options";
    }

    /** Composer Send: route decides the existing client. */
    private void bbsComposerSend() {
        if (bbsShowInternet) {
            bbsSendCommandFromInput();
        } else if (bbsConnectionless) {
            bbsClCommandFromInput();
        } else {
            bbsRadioCommandFromInput();
        }
    }

    /**
     * Keep a BBS field visible above the keyboard: the
     * root already pads for the IME inset (chat mechanic),
     * and the focused field scrolls itself into the
     * options panel once the keyboard has settled. Field
     * bug 2026-12-31: keyboard slid over the login field.
     */
    private void keepBbsFieldVisible(EditText field) {
        field.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) scrollBbsFieldIntoView(field);
        });
        field.setOnClickListener(
                v -> scrollBbsFieldIntoView(field));
    }

    private void scrollBbsFieldIntoView(View field) {
        if (field == null) return;
        field.postDelayed(() -> {
            if (bbsOptionsScroll != null
                    && bbsOptionsOpen
                    && field.getParent() != null) {
                int[] fieldLoc = new int[2];
                int[] scrollLoc = new int[2];
                field.getLocationOnScreen(fieldLoc);
                bbsOptionsScroll.getLocationOnScreen(
                        scrollLoc);
                int target = bbsOptionsScroll.getScrollY()
                        + fieldLoc[1] - scrollLoc[1]
                        - dp(12);
                bbsOptionsScroll.smoothScrollTo(0,
                        Math.max(0, target));
            }
            field.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0,
                            field.getWidth(),
                            field.getHeight()), false);
        }, 320);
    }

    /**
     * + options panel content for the current route:
     * route switch, command buttons (enabled only when
     * they can really run, hint says why not), login
     * settings, clear terminal. One route, no duplicate
     * chips row.
     */
    private void buildBbsOptions(LinearLayout panel) {
        LinearLayout routeRow = new LinearLayout(this);
        routeRow.setOrientation(LinearLayout.HORIZONTAL);
        Button radioRoute = chatChip(
                "📻 Radio room (offgrid)", !bbsShowInternet);
        Button internetRoute = chatChip(
                "🌐 Internet (separate)", bbsShowInternet);
        radioRoute.setOnClickListener(v -> {
            bbsShowInternet = false;
            showTab(TAB_BBS);
        });
        internetRoute.setOnClickListener(v -> {
            bbsShowInternet = true;
            showTab(TAB_BBS);
        });
        routeRow.addView(radioRoute);
        routeRow.addView(internetRoute);
        panel.addView(routeRow);
        panel.addView(text(bbsShowInternet
                ? "Full JungleBBS over the internet. "
                        + "Separate from the radio room: "
                        + "that one needs no login at all."
                : "Public room via the ether — offgrid, "
                        + "no login. BBS on a Jungle PC / "
                        + "offgrid gateway; app + Monkey "
                        + "Talkie are the on-air terminal. "
                        + "Public traffic, ENC off, same "
                        + "frequency as the gateway "
                        + "(usually 434.750 FM).",
                12, INK_MUTED));

        if (!bbsShowInternet) {
            LinearLayout modeRow = new LinearLayout(this);
            modeRow.setOrientation(
                    LinearLayout.HORIZONTAL);
            Button clMode = chatChip(
                    "⚡ Connectionless (default)",
                    bbsConnectionless);
            Button connMode = chatChip(
                    "🔌 Connected (session)",
                    !bbsConnectionless);
            clMode.setOnClickListener(v -> {
                bbsConnectionless = true;
                prefs.edit().putString("bbsMode",
                        BbsConnectionless
                                .MODE_CONNECTIONLESS)
                        .apply();
                showTab(TAB_BBS);
            });
            connMode.setOnClickListener(v -> {
                bbsConnectionless = false;
                prefs.edit().putString("bbsMode",
                        BbsConnectionless.MODE_CONNECTED)
                        .apply();
                showTab(TAB_BBS);
            });
            modeRow.addView(clMode);
            modeRow.addView(connMode);
            panel.addView(modeRow);
            panel.addView(text(bbsConnectionless
                    ? "One normal JL1 message per "
                            + "command — no connect, "
                            + "no session, answers in "
                            + "this terminal."
                    : "Connected public1 session with "
                            + "ACKs — reliable transfer, "
                            + "more airtime.",
                    12, INK_MUTED));
        }
        bbsOptionButtons.clear();
        bbsOptionHints.clear();
        if (bbsShowInternet) {
            buildBbsInternetOptions(panel);
        } else if (bbsConnectionless) {
            buildBbsClOptions(panel);
        } else {
            buildBbsRadioOptions(panel);
        }
        CheckBox debugBox = new CheckBox(this);
        debugBox.setText("Debug info in terminal");
        debugBox.setTextColor(INK);
        debugBox.setChecked(bbsDebugOn());
        debugBox.setOnCheckedChangeListener((v, checked) -> {
            bbsDebugEnabled = checked;
            prefs.edit().putBoolean("bbsDebug", checked)
                    .apply();
            bbsDebug(bbsShowInternet,
                    "debug " + (checked ? "on" : "off"));
        });
        panel.addView(debugBox);
        Button copyLog = actionButton(
                "📋 Copy terminal log");
        copyLog.setOnClickListener(
                v -> copyBbsTerminalLog());
        panel.addView(copyLog);
        if (!bbsShowInternet && bbsConnectionless) {
            Button debugToggle = actionButton(
                    bbsClShowDebug
                            ? "🖥 Back to BBS screen"
                            : "🐞 Debug log");
            debugToggle.setOnClickListener(v -> {
                bbsClShowDebug = !bbsClShowDebug;
                bbsClRedraw();
                refreshBbsOptions();
            });
            panel.addView(debugToggle);
        }
        Button clear = actionButton("🧹 Clear terminal");
        clear.setOnClickListener(v -> {
            if (bbsShowInternet) {
                bbsTerminal.setLength(0);
            } else if (bbsConnectionless) {
                bbsClTerminal.setLength(0);
                bbsClDebugLog.setLength(0);
                bbsClShowDebug = false;
                bbsClScreen = null;
                bbsClCyclePosts.clear();
                bbsClCyclePageLine = null;
            } else {
                bbsRadioTerminal.setLength(0);
            }
            if (bbsTerminalView != null) {
                bbsTerminalView.setText(
                        bbsTerminalTextForRoute());
            }
        });
        panel.addView(clear);
    }

    /** One + option row: button + honest hint when off. */
    private void addBbsOption(LinearLayout panel,
                              String key, String label,
                              Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Button b = actionButton(label);
        b.setOnClickListener(v -> action.run());
        row.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView hint = text("", 12, INK_MUTED);
        hint.setPadding(dp(8), 0, 0, 0);
        row.addView(hint);
        panel.addView(row);
        bbsOptionButtons.put(key, b);
        bbsOptionHints.put(key, hint);
    }


    // ---- Connectionless Public BBS (v0.2.54-test) ----
    // Normal directed JL1 texts, no session. Answers are
    // intercepted before the chat bubble path (audio
    // onChat/onChatRelay + BT log handler) and rendered
    // only here; normal chat is otherwise untouched.

    private void buildBbsClOptions(LinearLayout panel) {
        bbsRadioIdentityView = text("", 13,
                Color.parseColor("#14532D"));
        panel.addView(bbsRadioIdentityView);
        refreshBbsRadioIdentity();
        panel.addView(text("Gateway call (e.g. 19XX01-1, "
                + "or login@19XX01-1)", 12, INK_MUTED));
        bbsRadioGatewayInput = bbsField(
                prefs.getString("bbsRadioGateway", ""),
                "19XX01-1");
        bbsRadioGatewayInput.setSingleLine(true);
        keepBbsFieldVisible(bbsRadioGatewayInput);
        panel.addView(bbsRadioGatewayInput);
        panel.addView(text("Commands", 13, INK_MUTED));
        addBbsOption(panel, "HELP", "❓ HELP",
                () -> bbsClSend("BBS HELP"));
        addBbsOption(panel, "LIST", "📋 LIST — messages",
                () -> bbsClSend("BBS LIST"));
        addBbsOption(panel, "READ", "📖 READ <id>…",
                () -> prefillBbsComposer("READ "));
        addBbsOption(panel, "POST", "✍ POST <text>…",
                () -> {
                    prefillBbsComposer("POST ");
                    setBbsClStatus("Type your message "
                            + "after POST, then Send");
                });
        addBbsOption(panel, "USERS", "👥 USERS",
                () -> bbsClSend("BBS USERS"));
        addBbsOption(panel, "INFO", "ℹ INFO",
                () -> bbsClSend("BBS INFO"));
        addBbsOption(panel, "NEXT", "⏩ NEXT — next page",
                () -> bbsClSend("BBS NEXT"));
        addBbsOption(panel, "PREV", "⏪ PREV — prev page",
                () -> bbsClSend("BBS PREV"));
        addBbsOption(panel, "REFRESH",
                "🔄 Refresh (resend / LIST)",
                () -> bbsClSend(BbsConnectionless
                        .refreshCommand(bbsClLastCommand)));
    }

    private String bbsClGateway() {
        String typed = bbsRadioGatewayInput == null
                ? prefs.getString("bbsRadioGateway", "")
                : bbsRadioGatewayInput.getText().toString();
        String gateway = BbsConnectionless
                .gatewayFromInput(typed);
        if (!gateway.isEmpty()) {
            prefs.edit().putString("bbsRadioGateway",
                    typed.trim()).apply();
        }
        return gateway;
    }

    private void bbsClCommandFromInput() {
        if (bbsRadioCommandInput == null) return;
        String raw =
                bbsRadioCommandInput.getText().toString();
        bbsRadioCommandInput.setText("");
        if (BbsConnectionless.isLocalOnly(raw)) {
            bbsClAppend("— connectionless: nothing to "
                    + "connect or disconnect; LIST / "
                    + "POST just work —");
            bbsClScreen = null; // back to main menu
            bbsClRedraw();
            setBbsClStatus("Connectionless — no session");
            return;
        }
        String wire = BbsConnectionless.buildCommand(raw);
        if (wire.isEmpty()) {
            setBbsClStatus("Not sent — READ needs an id, "
                    + "POST needs text");
            return;
        }
        bbsClSend(wire);
    }

    private void bbsClSend(String wire) {
        String gateway = bbsClGateway();
        if (gateway.isEmpty()) {
            setBbsClStatus("Enter the gateway call via "
                    + "+ (e.g. 19XX01-1)");
            toast("BBS: set the gateway call first");
            return;
        }
        if (Jl1Protocol.sameStation(gateway,
                effectiveIdentity())) {
            setBbsClStatus("Gateway and your identity "
                    + "must differ");
            return;
        }
        boolean encOn = connectionMode == 1
                ? radioStatus != null
                        && radioStatus.encKnown
                        && radioStatus.encOn
                : encEnabled;
        if (encOn) {
            setBbsClStatus("ENC is on — public BBS is "
                    + "plain text; turn ENC off first");
            bbsClAppend("⚠ ENC on, nothing sent");
            bbsClShowScreen(BbsScreen.error(gateway,
                    "ENC is on — public BBS is "
                            + "plain text. Turn ENC "
                            + "off, nothing was sent."));
            return;
        }
        long now = System.currentTimeMillis();
        boolean waiting = bbsClWaitSinceMs > 0
                && now - bbsClWaitSinceMs
                        <= BbsConnectionless.WAIT_MS
                && bbsClLastAnswerMs < bbsClWaitSinceMs;
        if (waiting && BbsConnectionless.isPost(wire)) {
            // No automatic double post while an answer is
            // still expected; refresh lists instead.
            setBbsClStatus("Waiting for the gateway — "
                    + "POST held (no double post)");
            return;
        }
        if (connectionMode == 1 && !bt.isReady()) {
            setBbsClStatus("Monkey Talkie not connected "
                    + "(Settings) — nothing sent");
            return;
        }
        bbsClLastCommand = wire;
        bbsClWaitSinceMs = now;
        bbsClTimedOut = false;
        bbsLastTxAtMs = now;
        final int gen = ++bbsClWaitGen;
        bbsClCyclePosts.clear();
        bbsClCyclePageLine = null;
        bbsClAppend("> " + wire + "  → " + gateway);
        bbsClShowScreen(BbsScreen.waiting(gateway,
                wire));
        setBbsClStatus("Sent to " + gateway
                + " — waiting for answer…");
        if (connectionMode == 1) {
            ferrite.jl1Send(gateway, wire,
                    (status, output) -> ui.post(() -> {
                        if (status
                                != FerriteLink.STATUS_OK) {
                            if (gen == bbsClWaitGen) {
                                bbsClWaitSinceMs = 0;
                            }
                            bbsClAppend("⚠ radio did not "
                                    + "accept it: "
                                    + (output == null
                                            ? FerriteLink
                                                    .statusName(
                                                            status)
                                            : output.trim()));
                            setBbsClStatus("Not sent — "
                                    + "radio refused");
                            bbsClShowScreen(BbsScreen
                                    .error(gateway,
                                            "Radio did "
                                            + "not accept "
                                            + "the message."));
                            refreshBbsLeds();
                            refreshBbsOptions();
                        }
                    }));
        } else {
            try {
                synchronized (session) {
                    session.sendChat(wire, gateway);
                }
            } catch (Exception e) {
                bbsClWaitSinceMs = 0;
                bbsClAppend("⚠ " + e.getMessage());
                setBbsClStatus("Not sent");
                bbsClShowScreen(BbsScreen.error(gateway,
                        "Not sent: " + e.getMessage()));
            }
        }
        ui.postDelayed(() -> {
            if (gen != bbsClWaitGen) return;
            if (bbsClWaitSinceMs > 0
                    && bbsClLastAnswerMs
                            < bbsClWaitSinceMs) {
                bbsClTimedOut = true;
                bbsClAppend("✗ No answer from " + gateway
                        + " in 60 s — gateway on, same "
                        + "frequency, ENC off? "
                        + "Refresh resends.");
                bbsClShowScreen(BbsScreen.timeout(
                        gateway, bbsClLastCommand));
                setBbsClStatus("Timeout — no answer from "
                        + gateway);
                refreshBbsLeds();
                refreshBbsOptions();
            }
        }, BbsConnectionless.WAIT_MS + 1000);
        refreshBbsLeds();
        refreshBbsOptions();
    }

    /**
     * BBS traffic interception (v0.2.56-test): true =
     * consumed by the BBS terminal/debug log, no chat
     * bubble, no All messages, no unread. Recognition is
     * robust (gateway any SSID/alias, strict answer
     * pattern, relay copies, own command echo) and runs
     * in every mode — connected/internet tab included —
     * so answers never leak into chat. The full message
     * with sender + recognition reason always lands in
     * the BBS debug log (debug mode shows everything).
     */
    private boolean handleBbsClAnswer(String from,
                                      String dst,
                                      boolean broadcast,
                                      String text,
                                      Double snr) {
        String gateway = BbsConnectionless.gatewayFromInput(
                prefs.getString("bbsRadioGateway", ""));
        BbsConnectionless.Recognized rec =
                BbsConnectionless.recognize(from, dst,
                        broadcast, text, gateway,
                        effectiveIdentity());
        if (rec == null) return false;
        bbsClAppend("[BBS hidden from chat] " + from
                + " > " + dst + ": " + text + " ("
                + rec.reason + ")");
        if (rec.kind
                == BbsConnectionless.Traffic.OWN_COMMAND) {
            return true; // echo of our own command
        }
        String answer = rec.text;
        long now = System.currentTimeMillis();
        bbsClLastAnswerMs = now;
        bbsLastRxAtMs = now;
        bbsClTimedOut = false;
        if (bbsClWaitSinceMs > 0) bbsClWaitSinceMs = 0;
        noteStation(rec.from, snr, "");
        if (bbsClDedupe.isRepeat(rec.from, answer, now)) {
            bbsClAppend("(duplicate answer ignored) "
                    + BbsConnectionless
                            .formatAnswer(answer));
            if (bbsConnectionless) {
                setBbsClStatus("Gateway " + rec.from
                        + " answered (duplicate ignored)");
            }
        } else {
            bbsClAppend(BbsConnectionless
                    .formatAnswer(answer));
            java.util.List<BbsConnectionless.Post> posts =
                    BbsConnectionless.parsePosts(answer);
            for (BbsConnectionless.Post post : posts) {
                boolean known = false;
                for (BbsConnectionless.Post old
                        : bbsClCyclePosts) {
                    if (old.id == post.id
                            && old.call.equals(post.call)
                            && old.text.equals(
                                    post.text)) {
                        known = true;
                        break;
                    }
                }
                if (!known) bbsClCyclePosts.add(post);
            }
            String page = BbsScreen.pageLineOf(answer);
            if (page != null) bbsClCyclePageLine = page;
            if (!posts.isEmpty()) {
                bbsClCache.addAll(posts);
                prefs.edit().putString("bbsClCache",
                        bbsClCache.serialize()).apply();
            }
            // Full redraw: the answer replaces the
            // whole screen, never appends to a log.
            // Screen state updates in every mode; the
            // redraw itself only paints the
            // connectionless terminal.
            boolean keepDebug = bbsClShowDebug;
            bbsClShowScreen(BbsScreen.fromAnswer(
                    rec.from, bbsClLastCommand, answer,
                    new java.util.ArrayList<>(
                            bbsClCyclePosts),
                    bbsClCyclePageLine));
            // Debug mode stays open: answers/commands
            // are fully visible there (v0.2.56-test).
            bbsClShowDebug = keepDebug;
            if (keepDebug) bbsClRedraw();
            if (bbsConnectionless) {
                setBbsClStatus("Gateway " + rec.from
                        + " answered — ONLINE");
            }
        }
        refreshBbsLeds();
        refreshBbsOptions();
        return true;
    }

    private void setBbsClStatus(String status) {
        bbsRadioStatusText = status;
        if (bbsRadioStatusView != null
                && !bbsShowInternet) {
            bbsRadioStatusView.setText(
                    "⚡ Connectionless · no session\n"
                            + status);
        }
    }

    /** Debug/log line: kept, but off-screen. */
    private void bbsClAppend(String text) {
        if (text == null || text.isEmpty()) return;
        if (bbsClDebugLog.length() > 0) {
            bbsClDebugLog.append('\n');
        }
        bbsClDebugLog.append(text);
        if (bbsClDebugLog.length() > 60000) {
            bbsClDebugLog.delete(0,
                    bbsClDebugLog.length() - 50000);
        }
        bbsClTerminal.setLength(0);
        bbsClTerminal.append(bbsClDebugLog);
        if (bbsClShowDebug) bbsClRedraw();
    }

    private BbsScreen bbsClCurrentScreen() {
        if (bbsClScreen == null) {
            bbsClScreen = BbsScreen.welcome(
                    BbsConnectionless.gatewayFromInput(
                            prefs.getString(
                                    "bbsRadioGateway",
                                    "")),
                    bbsClCache.posts());
        }
        return bbsClScreen;
    }

    private void bbsClShowScreen(BbsScreen screen) {
        bbsClScreen = screen;
        bbsClShowDebug = false;
        bbsClRedraw();
    }

    /** Replace the whole terminal text (redraw). */
    private void bbsClRedraw() {
        if (bbsRadioTerminalView == null
                || bbsShowInternet
                || !bbsConnectionless) {
            return;
        }
        bbsRadioTerminalView.setText(
                bbsTerminalTextForRoute());
        if (bbsRadioTerminalScroll != null) {
            bbsRadioTerminalScroll.post(() ->
                    bbsRadioTerminalScroll.scrollTo(
                            0, bbsClShowDebug
                                    ? Integer.MAX_VALUE
                                    : 0));
        }
    }

    private void buildBbsRadioOptions(LinearLayout panel) {
        bbsRadioIdentityView = text("", 13,
                Color.parseColor("#14532D"));
        panel.addView(bbsRadioIdentityView);
        refreshBbsRadioIdentity();
        if (connectionMode == 1 && bt.isReady()
                && !ferrite.hasJl1Bbs()) {
            panel.addView(text("⚠ This Monkey Talkie "
                    + "firmware is too old for BBS via "
                    + "radio: update it to a JL1 Chat "
                    + "Edition with JL1 BBS frames (caps "
                    + "bit 16), then reconnect. Nothing "
                    + "is sent meanwhile.", 14, AMBER));
        }
        panel.addView(text("Gateway radio ID (e.g. "
                + "login@19XX01-1)", 12, INK_MUTED));
        bbsRadioGatewayInput = bbsField(
                prefs.getString("bbsRadioGateway", ""),
                "login@19XX01");
        bbsRadioGatewayInput.setSingleLine(true);
        keepBbsFieldVisible(bbsRadioGatewayInput);
        panel.addView(bbsRadioGatewayInput);
        bbsLegacyGrantBox = new CheckBox(this);
        bbsLegacyGrantBox.setText("Legacy online grant "
                + "instead (optional, needs internet "
                + "login)");
        bbsLegacyGrantBox.setTextColor(INK);
        bbsLegacyGrantBox.setChecked(prefs.getBoolean(
                "bbsLegacyGrant", false));
        bbsLegacyGrantBox.setOnCheckedChangeListener(
                (v, checked) -> {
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
        panel.addView(bbsLegacyGrantBox);

        bbsRadioConnectButton = actionButton(
                "Connect via Monkey Talkie");
        bbsRadioConnectButton.setOnClickListener(
                v -> bbsRadioConnectAction());
        panel.addView(bbsRadioConnectButton);
        bbsGatewaysButton = actionButton("Active gateways");
        bbsGatewaysButton.setOnClickListener(
                v -> bbsRadioListGateways());
        panel.addView(bbsGatewaysButton);

        panel.addView(text("Commands", 13, INK_MUTED));
        addBbsOption(panel, "CONNECT",
                "🔌 Connect / login (no account)",
                this::bbsRadioConnectAction);
        addBbsOption(panel, "LIST", "📋 LIST — messages",
                () -> bbsRadioCommand("LIST"));
        addBbsOption(panel, "READ", "📖 READ <id>…",
                () -> prefillBbsComposer("READ "));
        addBbsOption(panel, "POST", "✍ POST <text>…",
                () -> {
                    if (bbsPublicSession.connected()) {
                        prefillBbsComposer("POST ");
                        setBbsRadioStatus("Type your "
                                + "message after POST, "
                                + "then Send — it stays "
                                + "in the public room");
                    } else {
                        bbsRadioCommand("POST");
                    }
                });
        addBbsOption(panel, "MORE", "⏩ MORE — next part",
                () -> bbsRadioCommand("MORE"));
        addBbsOption(panel, "HELP", "❓ HELP",
                () -> bbsRadioCommand("HELP"));
        addBbsOption(panel, "BYE",
                "👋 BYE — disconnect / cancel",
                () -> bbsRadioConnectAction());
    }

    private void buildBbsInternetOptions(
            LinearLayout panel) {
        panel.addView(text("Server", 12, INK_MUTED));
        bbsServerInput = bbsField(
                prefs.getString("bbsServer",
                        BbsClient.DEFAULT_BASE_URL),
                "https://dxjungle.nl");
        bbsServerInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        bbsServerInput.setSingleLine(true);
        keepBbsFieldVisible(bbsServerInput);
        panel.addView(bbsServerInput);
        TextView cleartextWarning = text("", 13, AMBER);
        panel.addView(cleartextWarning);
        Runnable refreshWarning = () -> {
            String normalized = BbsClient.normalizeBaseUrl(
                    bbsServerInput.getText().toString());
            if (normalized == null) {
                cleartextWarning.setText("⚠ That server "
                        + "address does not look right yet.");
            } else if (BbsClient.isCleartext(normalized)) {
                cleartextWarning.setText("⚠ Plain HTTP: "
                        + "your password crosses the "
                        + "network unencrypted. Only use "
                        + "this for your own home server "
                        + "on your LAN"
                        + (BbsClient.isLocalHost(normalized)
                                ? "." : " — this address is "
                                        + "not on a local "
                                        + "network!"));
            } else {
                cleartextWarning.setText("");
            }
        };
        bbsServerInput.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(
                            CharSequence s, int a, int b,
                            int c) { }
                    @Override public void onTextChanged(
                            CharSequence s, int a, int b,
                            int c) {
                        refreshWarning.run();
                    }
                    @Override public void afterTextChanged(
                            android.text.Editable s) { }
                });
        refreshWarning.run();
        panel.addView(text("Home server? Enter its "
                + "address, e.g. http://192.168.1.10:8080 "
                + "— same DX Jungle login as the website.",
                12, INK_MUTED));
        panel.addView(text("Username", 12, INK_MUTED));
        bbsUserInput = bbsField(
                prefs.getString("bbsUser", ""),
                "DX Jungle username");
        bbsUserInput.setSingleLine(true);
        keepBbsFieldVisible(bbsUserInput);
        panel.addView(bbsUserInput);
        panel.addView(text("Password", 12, INK_MUTED));
        boolean remember = prefs.getBoolean("bbsRemember",
                false) && bbsSecrets.hasRemembered();
        bbsPassInput = bbsField(
                remember ? bbsSecrets.remembered() : "",
                "DX Jungle password");
        bbsPassInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        bbsPassInput.setSingleLine(true);
        keepBbsFieldVisible(bbsPassInput);
        panel.addView(bbsPassInput);
        bbsRememberBox = new CheckBox(this);
        bbsRememberBox.setText("Remember password on "
                + "this phone (encrypted, Android "
                + "Keystore)");
        bbsRememberBox.setTextColor(INK);
        bbsRememberBox.setChecked(remember);
        bbsRememberBox.setOnCheckedChangeListener(
                (v, checked) -> {
                    if (!checked) {
                        bbsSecrets.clear();
                        prefs.edit().putBoolean(
                                "bbsRemember", false)
                                .apply();
                    }
                });
        panel.addView(bbsRememberBox);

        LinearLayout loginRow = new LinearLayout(this);
        loginRow.setOrientation(LinearLayout.HORIZONTAL);
        bbsLoginButton = actionButton(bbsClient != null
                && bbsClient.hasSession()
                ? "Reconnect" : "Login");
        bbsLoginButton.setOnClickListener(v -> bbsLogin(
                bbsServerInput.getText().toString(),
                bbsUserInput.getText().toString(),
                bbsPassInput.getText().toString(),
                bbsRememberBox.isChecked()));
        LinearLayout.LayoutParams loginLp =
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f);
        loginLp.rightMargin = dp(8);
        loginRow.addView(bbsLoginButton, loginLp);
        Button logout = actionButton("Logout");
        logout.setOnClickListener(v -> bbsLogout(
                bbsPassInput, bbsRememberBox));
        loginRow.addView(logout,
                new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f));
        panel.addView(loginRow);

        panel.addView(text("Commands", 13, INK_MUTED));
        String[][] quick = {
                {"B", "📋 B — bulletins"},
                {"M", "✉ M — mail"},
                {"O", "👥 O — who is on"},
                {"L", "🕐 L — last callers"},
                {"H", "❓ H — help"},
                {"Q", "👋 Q — bye"}};
        for (String[] q : quick) {
            final String cmd = q[0];
            addBbsOption(panel, cmd, q[1],
                    () -> bbsSendCommand(cmd));
        }
        Button reporter = actionButton("📡 Signal "
                + "Reporter (latest PSK spots)");
        reporter.setOnClickListener(
                v -> bbsSignalReporter());
        panel.addView(reporter);
        panel.addView(text("Internet client for the "
                + "JungleBBS on dxjungle.nl / your home "
                + "server. Credits: DX Jungle · "
                + "DXJungle.nl", 12, INK_MUTED));
    }

    /** Prefill composer + focus, keyboard up, + closes. */
    private void prefillBbsComposer(String text) {
        if (bbsRadioCommandInput == null) return;
        bbsOptionsOpen = false;
        if (bbsOptionsScroll != null) {
            bbsOptionsScroll.setVisibility(View.GONE);
        }
        if (bbsPlusButton != null) {
            bbsPlusButton.setText("+");
        }
        bbsRadioCommandInput.setText(text);
        bbsRadioCommandInput.setSelection(text.length());
        bbsRadioCommandInput.requestFocus();
        InputMethodManager imm = (InputMethodManager)
                getSystemService(
                        Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(bbsRadioCommandInput,
                    InputMethodManager.SHOW_IMPLICIT);
        }
    }

    /**
     * Paint + options enabled/hint from real state
     * (BbsTerminalState.optionEnabled/Hint): nothing
     * looks dead, the hint says why it is off.
     */
    private void refreshBbsOptions() {
        if (bbsOptionButtons.isEmpty()) return;
        if (!bbsShowInternet && bbsConnectionless) {
            boolean waiting = bbsClWaitSinceMs > 0
                    && System.currentTimeMillis()
                            - bbsClWaitSinceMs
                            <= BbsConnectionless.WAIT_MS;
            for (java.util.Map.Entry<String, Button> e
                    : bbsOptionButtons.entrySet()) {
                boolean postBlocked = waiting
                        && "POST".equals(e.getKey());
                e.getValue().setEnabled(!postBlocked);
                e.getValue().setAlpha(
                        postBlocked ? 0.45f : 1f);
                TextView hint = bbsOptionHints.get(
                        e.getKey());
                if (hint != null) {
                    hint.setText(postBlocked
                            ? "waiting — no double post"
                            : "");
                }
            }
            if (bbsRadioCommandInput != null) {
                bbsRadioCommandInput.setHint(
                        bbsComposerHint());
            }
            return;
        }
        boolean btReady = connectionMode == 1
                && bt.isReady() && ferrite.hasJl1Bbs();
        boolean connecting = bbsConnectInFlight();
        boolean connected = bbsPublicSession.connected()
                || bbsRadioSession.connected;
        boolean pending = bbsRadioSession.pending()
                || bbsRadioBusy || bbsBusy;
        boolean more = bbsRadioSession.more
                || bbsPublicSession.more();
        boolean loggedIn = bbsClient != null
                && bbsClient.hasSession();
        for (java.util.Map.Entry<String, Button> e
                : bbsOptionButtons.entrySet()) {
            String key = e.getKey();
            // Internet quick letters share the session
            // rule; map them onto LIST for the state fn.
            String probe = bbsShowInternet
                    && key.length() == 1
                    && !"Q".equals(key) ? "LIST"
                    : bbsShowInternet && "Q".equals(key)
                            ? "BYE" : key;
            boolean enabled = BbsTerminalState
                    .optionEnabled(probe, bbsShowInternet,
                            btReady, connecting, connected,
                            pending, more, loggedIn);
            e.getValue().setEnabled(enabled);
            e.getValue().setAlpha(enabled ? 1f : 0.45f);
            TextView hint = bbsOptionHints.get(key);
            if (hint != null) {
                hint.setText(BbsTerminalState.optionHint(
                        probe, bbsShowInternet, btReady,
                        connecting, connected, pending,
                        more, loggedIn));
            }
        }
        if (bbsRadioCommandInput != null) {
            bbsRadioCommandInput.setHint(bbsComposerHint());
        }
    }

    // ---- Connect stages (v0.2.44-test) ----
    // Every transition is logged to the terminal and the
    // status line ticks the elapsed seconds, so CONNECT
    // visibly shows what it is doing. Stages come from
    // the existing client events only.
    private boolean bbsConnectInFlight() {
        return BbsTerminalState.connectBusy(bbsConnectStage)
                || bbsPublicSession.active()
                        && !bbsPublicSession.connected()
                || bbsRadioSession.pending()
                        && !bbsRadioSession.connected;
    }

    private long bbsConnectElapsedMs() {
        return bbsConnectStartedAtMs <= 0 ? 0
                : System.currentTimeMillis()
                        - bbsConnectStartedAtMs;
    }

    private void bbsConnectStage(
            BbsTerminalState.ConnectStage stage,
            boolean logToTerminal) {
        if (stage == BbsTerminalState.ConnectStage.QUEUED
                && !BbsTerminalState.connectBusy(
                        bbsConnectStage)) {
            bbsConnectStartedAtMs =
                    System.currentTimeMillis();
        }
        bbsConnectStage = stage;
        String line = BbsTerminalState.connectStageLine(
                stage, bbsConnectGateway,
                bbsRadioIdentity(), bbsConnectElapsedMs());
        if (logToTerminal && !line.isEmpty()) {
            bbsRadioAppend(line);
        }
        if (!line.isEmpty()) {
            setBbsRadioStatus(line);
        }
        if (BbsTerminalState.connectBusy(stage)) {
            startBbsConnectTicker();
        } else {
            stopBbsConnectTicker();
        }
        refreshBbsRadioUi();
    }

    private void startBbsConnectTicker() {
        if (bbsConnectTicker != null) return;
        bbsConnectTicker = new Runnable() {
            @Override public void run() {
                if (!bbsConnectInFlight()) {
                    bbsConnectTicker = null;
                    return;
                }
                long elapsed = bbsConnectElapsedMs();
                String line = BbsTerminalState
                        .connectStageLine(bbsConnectStage,
                                bbsConnectGateway,
                                bbsRadioIdentity(),
                                elapsed);
                if (!line.isEmpty()) {
                    setBbsRadioStatus(line);
                }
                // Terminal heartbeat every ~15 s so a
                // long wait is visible there too.
                if (elapsed > 0
                        && elapsed / 1000 % 15 == 0
                        && elapsed / 1000
                                != bbsConnectLastTickSec) {
                    bbsConnectLastTickSec = elapsed / 1000;
                    bbsRadioAppend(line);
                }
                if (bbsRadioConnectButton != null) {
                    bbsRadioConnectButton.setText(
                            "✕ Cancel connect ("
                                    + elapsed / 1000
                                    + " s)");
                }
                ui.postDelayed(this, 1000);
            }
        };
        ui.postDelayed(bbsConnectTicker, 1000);
    }

    private void stopBbsConnectTicker() {
        if (bbsConnectTicker != null) {
            ui.removeCallbacks(bbsConnectTicker);
            bbsConnectTicker = null;
        }
        bbsConnectLastTickSec = -1;
    }


    /** Connect/disconnect button + CONNECT/LOGIN command. */
    private void bbsRadioConnectAction() {
        if (bbsConnectInFlight()
                && !bbsPublicSession.connected()
                && !bbsRadioSession.connected) {
            // BYE/cancel during a connect attempt: stop
            // locally, say so in the terminal. Nothing
            // else is sent; a late WELCOME for the
            // cancelled attempt is ignored by the reset
            // session.
            String gw = bbsConnectGateway;
            resetBbsRadio("");
            bbsConnectGateway = gw;
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.CANCELLED,
                    true);
            refreshBbsRadioUi();
            return;
        }
        if (bbsPublicSession.connected()) {
            bbsPublicCommand("BYE");
        } else if (bbsRadioSession.connected) {
            bbsRadioRequest("close", "");
        } else if (bbsLegacyGrant()) {
            bbsRadioRequest("connect", "");
        } else {
            bbsPublicConnect();
        }
        refreshBbsLeds();
    }

    /**
     * Paint the terminal LED row from real state only
     * (BbsTerminalState): BT link, gateway answered,
     * session connected, recent TX/RX activity.
     */
    private void refreshBbsLeds() {
        if (bbsLeds.isEmpty()) return;
        if (!bbsShowInternet && bbsConnectionless) {
            BbsConnectionless.Leds cl =
                    BbsConnectionless.leds(bbsLastTxAtMs,
                            bbsClLastAnswerMs,
                            bbsClWaitSinceMs,
                            bbsClTimedOut,
                            System.currentTimeMillis());
            paintLedBool("TX", cl.tx, false);
            paintLedBool("RX", cl.rx, false);
            paintLedBool("WAIT", cl.wait, true);
            paintLedBool("ONLINE", cl.online, false);
            paintLedBool("TIMEOUT", cl.timeout, true);
            return;
        }
        boolean connecting = bbsPublicSession.active()
                && !bbsPublicSession.connected()
                || bbsRadioSession.pending();
        boolean connected = bbsPublicSession.connected()
                || bbsRadioSession.connected;
        BbsTerminalState.Leds leds = BbsTerminalState.leds(
                connectionMode == 1 && bt.isReady(),
                connectionMode == 1 && ferrite.hasJl1Bbs(),
                connecting, connected,
                bbsGatewayHeard || connected,
                bbsPublicSession.pending()
                        || bbsRadioSession.pending(),
                bbsTxOutcome, bbsLastTxAtMs, bbsLastRxAtMs,
                System.currentTimeMillis());
        paintLed("RADIO", leds.radio);
        paintLed("GATEWAY", leds.gateway);
        paintLed("SESSION", leds.session);
        paintLed("TX", leds.tx);
        paintLed("RX", leds.rx);
    }

    private void paintLed(String name,
                          BbsTerminalState.Led led) {
        TextView view = bbsLeds.get(name);
        if (view == null) return;
        int color;
        switch (led) {
            case ON: color = GREEN2; break;
            case WAIT: color = AMBER; break;
            case BAD: color = Color.parseColor("#F87171");
                break;
            default: color = Color.parseColor("#5B7263");
        }
        view.setTextColor(color);
    }

    private void paintLedBool(String name, boolean on,
                              boolean warn) {
        TextView view = bbsLeds.get(name);
        if (view == null) return;
        view.setTextColor(!on
                ? Color.parseColor("#5B7263")
                : warn ? ("TIMEOUT".equals(name)
                        ? Color.parseColor("#F87171")
                        : AMBER)
                : GREEN2);
    }

    /**
     * Terminal scroll: follow new output only when the
     * reader is already at the bottom (chat scroll-fix
     * rule), so scrolling back to read is never yanked.
     */
    private void appendTerminalKeepingPosition(
            ScrollView scroll, Runnable update) {
        if (scroll == null) { update.run(); return; }
        View child = scroll.getChildCount() > 0
                ? scroll.getChildAt(0) : null;
        boolean atBottom = child == null
                || scroll.getScrollY() + scroll.getHeight()
                >= child.getHeight() - dp(48);
        int keepY = scroll.getScrollY();
        update.run();
        scroll.post(() -> {
            if (atBottom) {
                scrollTerminalToBottom(scroll);
            } else {
                scroll.scrollTo(0, keepY);
            }
        });
    }

    private void scrollTerminalToBottom(ScrollView scroll) {
        if (scroll != null) {
            scroll.fullScroll(View.FOCUS_DOWN);
        }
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
        if (bbsRadioStatusView != null
                && !bbsShowInternet) {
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
        if (bbsRadioTerminalView != null
                && !bbsShowInternet) {
            appendTerminalKeepingPosition(
                    bbsRadioTerminalScroll,
                    () -> bbsRadioTerminalView.setText(
                            bbsRadioTerminal.toString()));
        }
    }

    /** Debug lines on/off (default on, persistent). */
    private boolean bbsDebugOn() {
        if (bbsDebugEnabled == null) {
            bbsDebugEnabled = prefs.getBoolean(
                    "bbsDebug", true);
        }
        return bbsDebugEnabled;
    }

    /**
     * Debug line into the route terminal (v0.2.44-test):
     * time + route + exact event, secrets stripped by
     * BbsTerminalState. For comparing app behaviour with
     * the gateway side while debugging together.
     */
    private void bbsDebug(boolean internet, String event) {
        if (!bbsDebugOn()) return;
        String time = new SimpleDateFormat("HH:mm:ss",
                Locale.US).format(new Date());
        String line = BbsTerminalState.debugLine(time,
                internet ? "internet" : "radio", event);
        if (internet) bbsAppend(line);
        else if (bbsConnectionless) bbsClAppend(line);
        else bbsRadioAppend(line);
    }

    private void copyBbsTerminalLog() {
        String log = bbsShowInternet
                ? bbsTerminal.toString()
                : bbsConnectionless
                        ? bbsClCurrentScreen().render()
                                + "\n--- debug log ---\n"
                                + bbsClDebugLog.toString()
                        : bbsRadioTerminal.toString();
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(
                    "JungleBBS terminal", log));
            toast("BBS terminal log copied");
        }
    }

    private void refreshBbsRadioUi() {
        if (bbsConnectionless && !bbsShowInternet) {
            if (bbsRadioCommandInput != null) {
                bbsRadioCommandInput.setEnabled(true);
                bbsRadioCommandInput.setHint(
                        bbsComposerHint());
            }
            setBbsClStatus(bbsRadioStatusText == null
                    || bbsRadioStatusText.startsWith(
                            "Not connected")
                    ? "No session — LIST / POST just work"
                    : bbsRadioStatusText);
            refreshBbsRadioIdentity();
            refreshBbsOptions();
            refreshBbsLeds();
            return;
        }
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
            boolean connecting = bbsConnectInFlight()
                    && !bbsRadioSession.connected;
            bbsRadioConnectButton.setText(
                    bbsRadioSession.connected
                            ? "Disconnect (BYE)"
                            : connecting
                                    ? "✕ Cancel connect ("
                                            + bbsConnectElapsedMs()
                                                    / 1000
                                            + " s)"
                                    : "Connect via Monkey Talkie");
            // Busy state is visible and cancellable, never
            // a dead disabled button; double-tap connect
            // is impossible (second tap = cancel above).
            bbsRadioConnectButton.setEnabled(true);
        }
        // Composer input always usable (type CONNECT /
        // login / BYE); the + options carry the enabled
        // state + hints.
        if (bbsRadioCommandInput != null
                && !bbsShowInternet) {
            bbsRadioCommandInput.setEnabled(true);
            bbsRadioCommandInput.setHint(bbsComposerHint());
        }
        refreshBbsOptions();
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
        refreshBbsLeds();
    }

    /** Forget the radio visit (mode/identity/logout/stop). */
    private void resetBbsRadio(String why) {
        stopBbsConnectTicker();
        if (BbsTerminalState.connectBusy(bbsConnectStage)) {
            bbsConnectStage =
                    BbsTerminalState.ConnectStage.IDLE;
        }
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
            bbsGatewayHeard = false;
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
                                ui.post(() -> bbsDebug(false,
                                        "TX frame type=0x"
                                        + Integer.toHexString(
                                                type)
                                        + " dst=" + dst
                                        + " msgId=" + msgId
                                        + " frag=" + fragIndex
                                        + " bytes="
                                        + frame.length));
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
                                    ui.post(() -> {
                                        bbsDebug(false,
                                                "RX frame type=0x"
                                                + Integer
                                                .toHexString(type)
                                                + " from=" + from
                                                + " msgId=" + msgId
                                                + " bytes="
                                                + text.length());
                                        bbsRadioReceived(
                                                from, type,
                                                text);
                                    });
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
                                public void onIgnored(
                                        String reason) {
                                    ui.post(() -> bbsDebug(
                                            false, reason));
                                }
                                @Override
                                public void onRxFragment(
                                        String from, int type,
                                        int msgId,
                                        int fragIndex,
                                        int fragCount,
                                        int bytes, int have) {
                                    ui.post(() -> {
                                        bbsLastRxAtMs =
                                            System.currentTimeMillis();
                                        bbsGatewayHeard = true;
                                        bbsDebug(false,
                                                "RX fragment type=0x"
                                                + Integer.toHexString(type)
                                                + " from=" + from
                                                + " msgId=" + msgId
                                                + " frag "
                                                + (fragIndex + 1)
                                                + "/" + fragCount
                                                + " bytes=" + bytes
                                                + " have=" + have
                                                + "/" + fragCount);
                                        refreshBbsLeds();
                                    });
                                }
                                @Override
                                public void onReassembled(
                                        String from, int type,
                                        int msgId, int bytes) {
                                    ui.post(() -> bbsDebug(
                                            false,
                                            "RX reassembled type=0x"
                                            + Integer.toHexString(type)
                                            + " from=" + from
                                            + " msgId=" + msgId
                                            + " bytes=" + bytes));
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
                                @Override
                                public void onImplicitAck(
                                        int msgId,
                                        int fragIndex,
                                        int fragCount,
                                        String from) {
                                    ui.post(() -> {
                                        bbsTxImplicitAck = true;
                                        bbsRadioAppend("· "
                                                + bbsTxLabel
                                                + " fragment "
                                                + (fragIndex + 1)
                                                + "/" + fragCount
                                                + ": gateway reply"
                                                + " (0xC) received"
                                                + " from " + from
                                                + " — "
                                                + bbsTxLabel
                                                + " implicitly"
                                                + " ACKed, stopping"
                                                + " retransmit");
                                    });
                                }
                                @Override
                                public void onGatewayActivity(
                                        String from, int type) {
                                    ui.post(() -> bbsDebug(
                                            false,
                                            "gateway activity"
                                            + " type=0x"
                                            + Integer
                                            .toHexString(type)
                                            + " from=" + from
                                            + " — ACK timer"
                                            + " reset, no"
                                            + " retransmit into"
                                            + " gateway TX"));
                                }
                                @Override
                                public void onRxProgress(
                                        String from, int type,
                                        int msgId, int have,
                                        int fragCount,
                                        String missing) {
                                    ui.post(() -> bbsDebug(
                                            false,
                                            "RX progress type=0x"
                                            + Integer
                                            .toHexString(type)
                                            + " from=" + from
                                            + " msgId=" + msgId
                                            + " have=" + have
                                            + "/" + fragCount
                                            + (missing.isEmpty()
                                                ? " missing=none"
                                                : " missing="
                                                  + missing
                                                  + " (gateway"
                                                  + " retries"
                                                  + " those)")));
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
        bbsLastTxAtMs = System.currentTimeMillis();
        bbsTxLabel = label;
        bbsTxGateway = gateway;
        bbsTxPublicRoom = publicRoom;
        bbsTxOutcome = BbsRadio.TX_OUTCOME_UNKNOWN;
        bbsTxRefusedReason = "";
        bbsTxImplicitAck = false;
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
        if ("CONNECT".equals(bbsTxLabel)
                && bbsConnectInFlight()) {
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.HANDING,
                    false);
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
        if ("CONNECT".equals(bbsTxLabel)
                && bbsConnectInFlight()) {
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.ACKED,
                    true);
        }
    }

    private void bbsTxDelivered() {
        bbsTxPollGen++;
        String text = bbsTxImplicitAck
                ? bbsTxLabel + ": gateway reply already"
                        + " arriving (implicit ACK) —"
                        + " reassembling it"
                : bbsTxLabel + ": all fragments ACKed"
                        + " by gateway " + bbsTxGateway
                        + " (0xD) — waiting for the"
                        + " gateway reply";
        bbsRadioAppend("· " + text);
        if (bbsRadioSession.pending()) {
            setBbsRadioStatus(text);
        }
        if ("CONNECT".equals(bbsTxLabel)
                && bbsConnectInFlight()) {
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.ACKED,
                    false);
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
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.FAILED,
                    true);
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
        String command = BbsTerminalState.normaliseCommand(
                BbsRadio.cleanCommand(raw));
        if (command.isEmpty()) return;
        if (BbsTerminalState.isConnectCommand(command)
                && !bbsPublicSession.connected()
                && !bbsRadioSession.connected) {
            // LOGIN/CONNECT typed in the terminal: same
            // offgrid connect, no account anywhere.
            bbsRadioAppend("> CONNECT (public room, "
                    + "no login)");
            bbsRadioConnectAction();
            return;
        }
        if ("CANCEL".equals(command)
                && bbsPublicSession.active()
                && !bbsCancelPendingPublic().isEmpty()) {
            return;
        }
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
        bbsConnectGateway = gateway;
        bbsConnectStartedAtMs = System.currentTimeMillis();
        bbsTxBegin("CONNECT", gateway, true);
        bbsRadioAppend("> CONNECT " + gateway
                + " (public room, no login, MTU "
                + bt.mtu() + ", "
                + BbsRadio.fragmentSizeForMtu(bt.mtu())
                + "-byte fragments)");
        bbsDebug(false, "CONNECT json bytes="
                + json.length() + " id="
                + bbsRadioIdentity() + " gw=" + gateway
                + " mtu=" + bt.mtu() + " fragBytes="
                + BbsRadio.fragmentSizeForMtu(bt.mtu()));
        bbsConnectStage(
                BbsTerminalState.ConnectStage.QUEUED, true);
        if (!bbsPublicSend(json)) {
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.FAILED,
                    true);
            return;
        }
        // Fragment stages come from transport events;
        // the ticker shows elapsed waiting time.
        refreshBbsRadioUi();
    }

    /**
     * Cancel a wedged pending public-room command locally
     * (field 2027-01-01: LIST deadlocked and BYE was
     * unreachable until the 300 s deadline). Session stays
     * connected; returns the cancelled command or "".
     */
    private String bbsCancelPendingPublic() {
        String was = bbsPublicSession.cancelPendingCommand();
        if (was.isEmpty()) return "";
        synchronized (bbsRadioLock) {
            if (bbsRadioTransport != null) {
                bbsRadioTransport.cancel();
            }
        }
        bbsTxPollGen++;
        bbsRadioSession.clearPending();
        bbsRadioAppend("\u2715 " + was
                + " cancelled locally \u2014 session stays"
                + " connected, BYE is possible again");
        setBbsRadioStatus(was + " cancelled \u2014 connected"
                + " to " + bbsPublicSession.gateway());
        refreshBbsRadioUi();
        return was;
    }

    /** One public-room command (LIST/READ/POST/MORE/BYE). */
    private void bbsPublicCommand(String command) {
        if (!bbsPublicSession.connected()) {
            setBbsRadioStatus("Not connected yet — "
                    + "waiting for the gateway welcome");
            return;
        }
        if (bbsPublicSession.pending()) {
            if (BbsPublic.Session.isBye(command)
                    && !bbsCancelPendingPublic().isEmpty()) {
                // BYE while a command is wedged: cancel it
                // first, then BYE goes out below.
            } else {
                setBbsRadioStatus("Waiting for the radio "
                        + "reply to "
                        + bbsPublicSession.pendingCommand()
                        + "… (BYE cancels it)");
                return;
            }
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
        bbsDebug(false, "CMD " + command + " gw="
                + bbsPublicSession.gateway() + " sid="
                + bbsPublicSession.sid() + " jsonBytes="
                + json.length());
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
        bbsDebug(false, "gateway reply kind=" + r.kind
                + " from=" + from + " bytes=" + wire.length()
                + " sid=" + bbsPublicSession.sid()
                + " station=" + r.station + " code="
                + r.code + " more=" + r.more
                + " sessionAlive=" + r.sessionAlive
                + " textBytes=" + r.text.length());
        if (!r.note.isEmpty()) {
            bbsDebug(false, "gateway reply note: "
                    + r.note);
        }
        if (r.kind == BbsPublic.Kind.IGNORED) {
            // Never silent (v0.2.48-test): the exact
            // reason lands in the terminal, so a dropped
            // WELCOME is diagnosable from the log alone.
            bbsRadioAppend("· gateway reply ignored: "
                    + r.reason);
            return;
        }
        bbsTxPollGen++;
        bbsPublicMirror();
        bbsRadioTimedOut = false;
        if (r.kind == BbsPublic.Kind.WELCOME) {
            bbsConnectGateway = bbsPublicSession.gateway();
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.WELCOME,
                    true);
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
            if (!r.sessionAlive) {
                bbsConnectStage(
                        BbsTerminalState.ConnectStage.FAILED,
                        false);
            }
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
        if ("connect".equals(operation)) {
            bbsConnectGateway = gatewayInput;
            bbsConnectStartedAtMs =
                    System.currentTimeMillis();
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.QUEUED,
                    true);
            bbsRadioAppend("· legacy route: fetching "
                    + "one-use grant over internet…");
        }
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
        if ("connect".equals(operation)) {
            bbsConnectGateway = grant.gateway;
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.HANDING,
                    true);
        }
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
        bbsLastRxAtMs = System.currentTimeMillis();
        bbsGatewayHeard = true;
        refreshBbsLeds();
        if (bbsPublicSession.active()) {
            bbsPublicReceived(from, wire);
            return;
        }
        BbsRadio.Response response =
                BbsRadio.parseResponse(wire);
        bbsDebug(false, "legacy reply from=" + from
                + " bytes=" + wire.length() + " parsed="
                + (response != null) + " accepted="
                + (response != null && bbsRadioSession
                        .accepts(from, response)));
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
                ui.post(() -> bbsDebug(false,
                        "receipt verify attempt=" + attempt
                        + " verified=" + verified));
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
            bbsDebug(false, "public session timeout gw="
                    + bbsPublicSession.gateway()
                    + " sid=" + bbsPublicSession.sid());
            resetBbsRadio("");
            bbsRadioTimedOut = true;
            bbsConnectStage(
                    BbsTerminalState.ConnectStage.TIMEOUT,
                    true);
            setBbsRadioStatus("No radio reply from the "
                    + "gateway — session ended. Check "
                    + "frequency/gateway, then tap Connect "
                    + "again (no login needed).");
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
        if (bbsStatusView != null && bbsShowInternet) {
            bbsStatusView.setText(status);
        }
        refreshBbsOptions();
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
        if (bbsTerminalView != null && bbsShowInternet) {
            appendTerminalKeepingPosition(bbsTerminalScroll,
                    () -> bbsTerminalView.setText(
                            bbsTerminal.toString()));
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
        setBbsStatus("⏳ Logging in to " + normalized
                + " …");
        bbsAppend("→ login to " + normalized + " as "
                + user.trim() + "…");
        bbsDebug(true, "login server=" + normalized
                + " user=" + user.trim()
                + " remember=" + remember);
        refreshBbsOptions();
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
                    setBbsStatus("✓ Connected to "
                            + "JungleBBS at " + normalized
                            + " as " + user.trim());
                    if (bbsLoginButton != null) {
                        bbsLoginButton.setText("Reconnect");
                    }
                    bbsAppend("— connected to " + normalized
                            + " —");
                    bbsDebug(true, "login ok server="
                            + normalized + " startBytes="
                            + started.text.length()
                            + " prompt=" + started.prompt);
                    bbsShowResult(started);
                    startBbsHeartbeat();
                });
            } catch (BbsClient.BbsException e) {
                ui.post(() -> {
                    bbsBusy = false;
                    setBbsStatus("✗ Login failed: "
                            + e.getMessage());
                    bbsAppend("✗ login failed: "
                            + e.getMessage());
                    bbsDebug(true, "login failed kind="
                            + e.kind + " msg="
                            + e.getMessage());
                    refreshBbsOptions();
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
        bbsDebug(true, "CMD " + command + " server="
                + bbsClient.baseUrl());
        BbsClient client = bbsClient;
        new Thread(() -> {
            try {
                BbsClient.Result result = client.command(command);
                ui.post(() -> {
                    bbsBusy = false;
                    bbsDebug(true, "reply bytes="
                            + result.text.length()
                            + " prompt=" + result.prompt
                            + " disconnected="
                            + result.disconnected
                            + " clear=" + result.clear);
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
        page.addView(text("DX Jungle JL1 Chat v0.2.53-test — audio tool or Monkey Talkie "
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
                + "App: v0.2.53-test\n"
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
     * Startup screen: the ape picture full-bleed over the
     * whole screen, wordmark + DXJungle.nl credits on a
     * bottom scrim.
     */
    private View buildSplash(FrameLayout parent) {
        // Full-bleed ape (2026-12-31): the picture itself
        // fills the whole screen (CENTER_CROP, edge to
        // edge incl. under status/nav bars via negative
        // inset margins in applyKeyboardInsets) — no black
        // bars above/below on any aspect ratio. Wordmark
        // + credits sit on a bottom scrim so they stay
        // readable over the image.
        FrameLayout splash = new FrameLayout(this);
        splash.setBackgroundColor(BG);
        ImageView ape = new ImageView(this);
        ape.setImageResource(R.drawable.aap_splash);
        ape.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ape.setContentDescription(
                "DX Jungle ape — JL1 Chat");
        splash.addView(ape, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // Bottom scrim: transparent -> dark jungle green.
        View scrim = new View(this);
        scrim.setBackground(new android.graphics.drawable
                .GradientDrawable(
                        android.graphics.drawable
                                .GradientDrawable
                                .Orientation.TOP_BOTTOM,
                        new int[]{Color.TRANSPARENT,
                                Color.argb(235, 5, 18, 9)}));
        FrameLayout.LayoutParams scrimLp =
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(240), Gravity.BOTTOM);
        splash.addView(scrim, scrimLp);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL
                | Gravity.BOTTOM);
        column.setPadding(dp(24), dp(24), dp(24), dp(36));
        splash.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        TextView mark = new TextView(this);
        mark.setText(wordmark(""));
        mark.setTextSize(40);
        mark.setTypeface(Typeface.DEFAULT_BOLD);
        mark.setGravity(Gravity.CENTER);
        mark.setShadowLayer(dp(6), 0, dp(2), Color.BLACK);
        column.addView(mark);
        TextView jl1 = text("JL1 Chat", 22, GREEN2);
        jl1.setTypeface(Typeface.DEFAULT_BOLD);
        jl1.setGravity(Gravity.CENTER);
        jl1.setShadowLayer(dp(6), 0, dp(2), Color.BLACK);
        column.addView(jl1);
        TextView credits = text("JungleLink radio chat · by DXJungle.nl 🍌📻", 15, TEXT);
        credits.setGravity(Gravity.CENTER);
        credits.setPadding(0, dp(6), 0, dp(10));
        credits.setShadowLayer(dp(6), 0, dp(2), Color.BLACK);
        column.addView(credits);
        splashView = splash;
        Runnable dismiss = () -> splash.animate().alpha(0f).setDuration(350)
                .withEndAction(() -> {
                    parent.removeView(splash);
                    if (splashView == splash) {
                        splashView = null;
                    }
                }).start();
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
