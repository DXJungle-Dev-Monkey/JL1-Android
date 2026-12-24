package nl.dxjungle.jl1;

import android.Manifest;
import android.app.Activity;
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
import android.view.Gravity;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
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
 * Monkey Talkie mode talks to the radio over Bluetooth using the
 * Ferrite link protocol (docs/BT-COMPANION.md, experimental): the
 * radio's own JL1 decoder feeds Chats, no audio involved.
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
    private AudioEngine.SourceChoice audioSource = AudioEngine.SourceChoice.AUTO;
    private int rxTrimDb; // -24..+12, digital, before the decoder
    private TextView audioDebugView;
    private boolean audioDebugLoopRunning;
    private int favourite; // template index
    private String currentChat = BROADCAST;
    private int currentTab = 0;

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
        audioSource = AudioEngine.SourceChoice.fromOrdinal(
                prefs.getInt("audioSource", 0));
        rxTrimDb = Math.max(-24, Math.min(12, prefs.getInt("rxTrimDb", 0)));
        favourite = prefs.getInt("favourite", 1);
        connectionMode = prefs.getInt("connectionMode", 0);
        btPin = prefs.getString("btPin", "");
        btAddress = prefs.getString("btAddress", "");
        btName = prefs.getString("btName", "");
        chats.put(BROADCAST, new ArrayList<>());

        buildSession();
        decoder = new Jl1Modem.StreamDecoder(result -> {
            if (result.bytes != null) {
                synchronized (session) { session.receive(result.bytes, result.snrDb); }
            }
        });
        audio = new AudioEngine(this, samples -> decoder.push(samples));
        audio.setSourceChoice(audioSource);
        audio.setTrimDb(rxTrimDb);
        psk = new PskReporter(status -> ui.post(() -> {
            if (pskStatusView != null) pskStatusView.setText(status);
        }));
        psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
        bt = new BtManager(this, btListener);
        ferrite = new FerriteClient(
                bytes -> bt.write(bytes),
                (ms, r) -> ui.postDelayed(r, ms),
                ferriteListener);
        ferrite.setPin(btPin);
        ferrite.setResumeLogSeq(prefs.getLong("btLastLogSeq", -1));
        BtForegroundService.setDisconnectCallback(
                () -> ui.post(this::disconnectMonkey));
        if (sendLocation != SendLocation.Mode.OFF) startLocationUpdates();

        FrameLayout rootFrame = new FrameLayout(this);
        rootFrame.addView(buildRoot());
        rootFrame.addView(buildSplash(rootFrame));
        setContentView(rootFrame);
        showTab(0);
        requestPermissionsIfNeeded();
        ui.postDelayed(this::tickLoop, 1000);
    }

    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        // Whatever arrived with the screen off is seen now.
        if (currentTab == 0) unread.openChat(currentChat);
        updateUnreadBadges();
    }

    @Override protected void onPause() {
        activityResumed = false;
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (isFinishing()) disconnectMonkey();
        super.onDestroy();
    }

    private void buildSession() {
        session = new Jl1Protocol.Session(callsign, this::transmitFrame, new Jl1Protocol.Session.Events() {
            @Override public void onChat(String from, String dst, boolean broadcast,
                                         String text, int msgId, Double snr) {
                ui.post(() -> { addIncoming(from, dst, broadcast, text, snr); playRxSound(); });
            }
            @Override public void onAck(String from, int msgId, int bitmap, Double snr) {
                ui.post(() -> markAck(msgId));
            }
            @Override public void onDelivery(int msgId, boolean ok, boolean confirmed,
                                             boolean broadcast) {
                ui.post(() -> markDelivery(msgId, ok, confirmed, broadcast));
            }
            @Override public void onHeard(String identity, Double snr, String grid) {
                ui.post(() -> noteStation(identity, snr, grid));
            }
            @Override public void onCq(String from, String text, Double snr) {
                ui.post(() -> { addIncoming(from, BROADCAST, true, "CQ: " + text, snr);
                        playRxSound(); });
            }
            @Override public void onHello(String from, String grid, String info) {
                ui.post(() -> { addIncoming(from, BROADCAST, true,
                        "HELLO" + (grid == null || grid.isEmpty() ? "" : " " + grid)
                                + (info.isEmpty() ? "" : " — " + info), null);
                        playRxSound(); });
            }
        });
    }

    private void tickLoop() {
        synchronized (session) { session.tick(); }
        if (psk != null) psk.tick();
        ui.postDelayed(this::tickLoop, 1000);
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
            if (psk != null) psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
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
        if (psk != null) psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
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
        if (connectionMode != 0) {
            rxOn = false;
            setStatus("Monkey Talkie mode — audio RX/TX off");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            setStatus("Microphone permission needed for acoustic RX");
            return;
        }
        rxOn = audio.startRx();
        setStatus(rxOn ? "Listening (acoustic) · " + SPEED_NAMES[speed]
                : "Could not start microphone");
    }

    // ------------------------------------------------------------ TX path
    /** Session transmit callback: modulate and play, with PTT prompt. */
    private void transmitFrame(byte[] frame, int type, String dst, int msgId) {
        float[] samples = Jl1Modem.modulate(frame, speed);
        double seconds = samples.length / (double) Jl1Modem.SAMPLE_RATE;
        ui.post(() -> showPttDialog(samples, seconds));
    }

    private void showPttDialog(float[] samples, double seconds) {
        TextView body = text("Hold the radio PTT, keep the phone speaker near "
                + "the radio mic, then tap Transmit.\n\nAirtime about "
                + String.format(Locale.US, "%.1f", seconds) + " s at "
                + SPEED_NAMES[speed] + ". Keep PTT held until the tone ends.",
                16, TEXT);
        body.setPadding(dp(20), dp(16), dp(20), dp(8));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("🍌 Transmit JL1")
                .setView(body)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Transmit", (d, w) -> {
                    setStatus("Transmitting… keep PTT held");
                    new Thread(() -> {
                        audio.playTx(samples, txLevel / 100f);
                        ui.post(() -> {
                            setStatus("Sent. Release PTT. Listening…");
                            if (currentTab == 0) refreshChat();
                        });
                    }, "jl1-tx").start();
                })
                .create();
        dialog.show();
    }

    private void sendText(String rawText, String dst) {
        if (connectionMode == 1) {
            sendTextViaMonkey(rawText, dst);
            return;
        }
        String text = withLocation(rawText);
        try {
            int msgId; synchronized (session) { msgId = session.sendChat(text, dst); }
            Msg m = new Msg();
            m.from = callsign; m.dst = dst; m.text = text;
            m.at = System.currentTimeMillis(); m.msgId = msgId; m.mine = true;
            m.status = BROADCAST.equals(dst) ? "broadcast · no ACK" : "sent · waiting ACK";
            addOwnMessage(dst, m);
            if (currentTab == 0) refreshChat();
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    /**
     * Send through the Monkey Talkie decoder/transmitter over Bluetooth
     * (experimental): the proposed terminal command from
     * docs/BT-COMPANION.md. Current firmware has no jl1 command yet, so
     * a refusal is shown in the chat status and console, never faked.
     */
    private void sendTextViaMonkey(String rawText, String dst) {
        String text = withLocation(rawText);
        String command = BROADCAST.equals(dst)
                ? "jl1 cq " + text
                : "jl1 send " + dst + " " + text;
        Msg m = new Msg();
        m.from = callsign; m.dst = dst; m.text = text;
        m.at = System.currentTimeMillis(); m.mine = true;
        if (!bt.isReady()) {
            m.status = "not sent — Monkey Talkie not connected (Settings)";
            addOwnMessage(dst, m);
            if (currentTab == 0) refreshChat();
            toast("Connect the Monkey Talkie in Settings first");
            return;
        }
        m.status = "via Monkey Talkie · experimental — waiting for radio…";
        addOwnMessage(dst, m);
        if (currentTab == 0) refreshChat();
        btConsole("> " + command);
        ferrite.command(command, (status, output) -> ui.post(() -> {
            if (status == FerriteLink.STATUS_OK) {
                m.status = "radio accepted the jl1 command (experimental)";
                btConsole(output.trim().isEmpty()
                        ? "jl1: accepted" : output.trim());
            } else {
                m.status = "radio refused: " + output.trim()
                        + " — firmware jl1 command needed (experimental)";
                btConsole("jl1 refused (" + FerriteLink.statusName(status)
                        + "): " + output.trim());
            }
            if (currentTab == 0) refreshChat();
        }));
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
                btStatusText = "Connected · Ferrite "
                        + (hello == null ? "" : hello.firmwareVersion)
                        + " · JL1 via radio decoder (experimental)";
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
        if (record.isPart()) {
            Msg head = btLongMessages.get(jl1.from + "/" + record.id);
            if (head != null) {
                head.text = head.text + jl1.text;
                if (currentTab == 0) refreshChat();
                return;
            }
            // Head never seen (app started mid-message): fall through
            // and show the fragment rather than dropping it.
        }
        Msg m = addIncoming(jl1.from, jl1.dst, jl1.broadcast, jl1.text,
                null, jl1.ack ? "ACK" : null);
        if (record.isLongHead()) {
            btLongMessages.put(jl1.from + "/" + record.id, m);
        }
        // Sound for received messages, never for ACKs or our own
        // callsign. The 2.5 s throttle in playRxSound makes a
        // catch-up batch (live == false) beep at most once; seed
        // history is never delivered, so it never beeps.
        if (!jl1.ack && !ChatRouting.sameStation(jl1.from, callsign)) {
            playRxSound();
        }
        setStatus("Heard " + jl1.from + " via Monkey Talkie");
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
        chatFor(dst).add(m);
        allMessages.add(m);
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
        unread.openChat(key);
        showTab(0);
    }

    private Msg addIncoming(String from, String dst, boolean broadcast,
                            String text, Double snr) {
        return addIncoming(from, dst, broadcast, text, snr, null);
    }

    /**
     * Every received message lands in All messages; directed ones
     * group under the peer (auto-created, chip included) and, when
     * not addressed to the app callsign, also in Channel — see
     * ChatRouting. An unknown sender can never silently vanish.
     */
    private Msg addIncoming(String from, String dst, boolean broadcast,
                            String text, Double snr, String statusOverride) {
        ChatRouting.Route route =
                ChatRouting.route(from, dst, broadcast, callsign);
        Msg m = new Msg();
        m.from = from == null || from.trim().isEmpty() ? "?" : from;
        m.dst = dst; m.text = text;
        m.at = System.currentTimeMillis(); m.snr = snr; m.mine = false;
        m.status = statusOverride != null ? statusOverride
                : route.status + (route.forMe && connectionMode == 0
                        ? " · ACK sent" : "");
        m.chatKey = route.chatKey;
        chatFor(route.chatKey).add(m);
        if (route.alsoChannel) chatFor(BROADCAST).add(m);
        allMessages.add(m);
        ensureChatChip(route.chatKey);
        boolean visible = activityResumed && currentTab == 0
                && (route.chatKey.equals(currentChat)
                        || UnreadChats.ALL.equals(currentChat)
                        || (route.alsoChannel
                                && BROADCAST.equals(currentChat)));
        unread.incoming(route.chatKey, visible);
        updateUnreadBadges();
        // A grid sent with the message also places the station (and
        // feeds PSK Reporter), not just the distance label. The
        // station is auto-created: no manual adding needed.
        Distance.Parsed heard = Distance.parse(text);
        noteStation(m.from, snr, heard == null ? "" : heard.grid);
        if (currentTab == 0) refreshChat();
        setStatus("Heard " + m.from + (snr != null
                ? " · SNR " + String.format(Locale.US, "%.0f", snr) + " dB" : ""));
        return m;
    }

    /** Picker chip for a chat that just appeared, if the picker is up. */
    private void ensureChatChip(String key) {
        if (chatPickerLayout == null
                || chatPickerButtons.containsKey(key)) return;
        Button chip = chip(chatChipLabel(key), key.equals(currentChat));
        chip.setOnClickListener(v -> openChat(key));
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
        return ChatRouting.sameStation(dst, callsign);
    }

    private void markAck(int msgId) {
        for (List<Msg> list : chats.values()) {
            for (Msg m : list) {
                if (m.mine && m.msgId == msgId) m.status = "ACK received ✓";
            }
        }
        if (currentTab == 0) refreshChat();
    }

    private void markDelivery(int msgId, boolean ok, boolean confirmed, boolean broadcast) {
        for (List<Msg> list : chats.values()) {
            for (Msg m : list) {
                if (m.mine && m.msgId == msgId && !broadcast) {
                    m.status = ok && confirmed ? "ACK received ✓" : "no ACK";
                }
            }
        }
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

        // Audio scope: always visible, RX and TX, fed from the existing
        // capture/playback paths so the decoder is never disturbed.
        scope = new AudioScopeView(this);
        LinearLayout.LayoutParams scopeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        scopeLp.setMargins(dp(10), dp(8), dp(10), dp(2));
        root.addView(scope, scopeLp);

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
                if (scope != null) scope.pushSamples(samples, AudioScopeView.Mode.RX);
            }
            @Override public void onTxSamples(float[] samples) {
                if (scope != null) scope.pushSamples(samples, AudioScopeView.Mode.TX);
            }
            @Override public void onLevels(AudioLevels.Stats stats, boolean tx) {
                if (scope != null) scope.setLevelAlert(stats, tx);
            }
        });
        return root;
    }

    private void setStatus(String s) {
        if (headerStatus != null) headerStatus.setText(s);
    }

    private void showTab(int tab) {
        currentTab = tab;
        if (tab == 0) unread.openChat(currentChat);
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
            b.setOnClickListener(v -> openChat(key));
            chatPickerButtons.put(key, b);
            picker.addView(b);
        }
        Button newChat = chip("+ Station", false);
        newChat.setOnClickListener(v -> promptNewChat());
        picker.addView(newChat);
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
                    chatFor(call);
                    openChat(call);
                })
                .show();
    }

    private void refreshChat() {
        if (chatList == null) return;
        chatList.removeAllViews();
        List<Msg> list = UnreadChats.ALL.equals(currentChat)
                ? allMessages : chatFor(currentChat);
        if (list.isEmpty()) {
            TextView empty = text("No messages yet.\n\nPut the phone near your radio "
                    + "speaker, watch the audio scope come alive, or send a Quick "
                    + "Send template like " + callsign + " QRV JL1.", 15, MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(16));
            chatList.addView(empty);
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        for (Msg m : list) {
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackground(m.mine ? rounded(SECONDARY, dp(14), SECONDARY_BORDER)
                    : rounded(TILE, dp(14), LINE));
            bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
            String route = (m.mine ? "You" : m.from) + " > "
                    + (BROADCAST.equals(m.dst) ? "Channel" : m.dst);
            String head = route + " · " + fmt.format(new Date(m.at))
                    + (m.snr != null ? " · SNR " + String.format(Locale.US, "%.0f", m.snr) + " dB" : "");
            TextView headView = text(head, 12, m.mine ? MUTED : GREEN2);
            TextView bodyView = text(m.text, 16, TEXT);
            TextView statusView = text(m.status == null ? "" : m.status, 11, MUTED);
            if (UnreadChats.ALL.equals(currentChat)
                    && m.chatKey != null) {
                bubble.setOnClickListener(v -> openChat(m.chatKey));
            }
            bubble.addView(headView);
            bubble.addView(bodyView);
            if (m.status != null && !m.status.isEmpty()) bubble.addView(statusView);
            if (!m.mine) {
                String distance = distanceLabel(Distance.parse(m.text));
                if (!distance.isEmpty()) {
                    bubble.addView(text("📍 " + distance, 12, AMBER));
                }
            }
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

    // ------------------------------------------------------------ Stations
    private View buildStationsTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(sectionTitle("Heard stations"));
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
            row.setOnClickListener(v -> {
                chatFor(s.identity);
                openChat(s.identity);
            });
            page.addView(row);
        }
        Button hello = actionButton("Send HELLO (broadcast)");
        hello.setOnClickListener(v -> {
            if (connectionMode == 1) {
                sendTextViaMonkey("HELLO " + callsign, BROADCAST);
            } else {
                synchronized (session) { session.hello("JL1 Chat Android",
                        sendLocation == SendLocation.Mode.OFF ? "" : effectiveGrid()); }
                Msg m = new Msg();
                m.from = callsign; m.dst = BROADCAST;
                m.text = "HELLO " + callsign
                        + (sendLocation == SendLocation.Mode.OFF
                                ? "" : " " + effectiveGrid());
                m.at = System.currentTimeMillis(); m.mine = true;
                m.status = "broadcast · no ACK";
                addOwnMessage(BROADCAST, m);
            }
        });
        page.addView(hello);
        Button cq = actionButton("Send CQ");
        cq.setOnClickListener(v -> {
            if (connectionMode == 1) {
                sendTextViaMonkey("CQ " + callsign, BROADCAST);
            } else {
                String cqText = withLocation("CQ " + callsign);
                synchronized (session) { session.cq(cqText); }
                Msg m = new Msg();
                m.from = callsign; m.dst = BROADCAST; m.text = cqText;
                m.at = System.currentTimeMillis(); m.mine = true;
                m.status = "broadcast · no ACK";
                addOwnMessage(BROADCAST, m);
            }
        });
        page.addView(cq);
        return scroll;
    }

    // ------------------------------------------------------------ Quick Send
    private View buildQuickTab() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = page();
        scroll.addView(page);
        page.addView(sectionTitle("Quick Send"));
        page.addView(text("Tap sends to the channel with your callsign in front, "
                + "e.g. \"" + callsign + " QRV VOICE\". Long-press sets your favourite.",
                14, MUTED));
        Button fav = actionButton("★ Favourite: " + callsign + " " + TEMPLATES[favourite]);
        fav.setOnClickListener(v -> sendText(callsign + " " + TEMPLATES[favourite], BROADCAST));
        page.addView(fav);
        for (int i = 0; i < TEMPLATES.length; i++) {
            final int index = i;
            Button b = actionButton(String.format(Locale.US, "%02d  %s%s",
                    i + 1, TEMPLATES[i], i == favourite ? "  ★" : ""));
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> sendText(callsign + " " + TEMPLATES[index], BROADCAST));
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
            psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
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
            psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
            toast(grid.isEmpty()
                    ? "Manual grid cleared — phone grid is used again"
                    : "Grid " + grid + " saved (manual)");
        });
        page.addView(saveGrid);
        page.addView(text("Amateur and CB callsigns both work (PD1XYZ, 19XX01…). "
                + "A fresh install starts as NOCALL until you set your own. "
                + "Your callsign and grid are only sent to PSK Reporter when "
                + "reporting is on, below.", 13, MUTED));

        page.addView(sectionTitle("Connection"));
        page.addView(text("Audio (default) uses the phone microphone and "
                + "speaker next to a radio. Monkey Talkie talks to the "
                + "radio over Bluetooth (Ferrite link protocol, "
                + "experimental, receiving confirmed on hardware): its own JL1 decoder feeds Chats and "
                + "sending goes through the radio — no audio.", 14, MUTED));
        page.addView(dropdown(
                new String[]{"Audio (microphone / speaker)",
                        "Monkey Talkie (Bluetooth)"},
                connectionMode,
                index -> {
                    if (index == connectionMode) return;
                    connectionMode = index;
                    prefs.edit().putInt("connectionMode", index).apply();
                    if (index == 1) {
                        audio.stopRx();
                        rxOn = false;
                        btUserDisconnected = false;
                        setStatus("Monkey Talkie mode");
                        autoConnectMonkey();
                    } else {
                        disconnectMonkey();
                        startRx();
                    }
                    showTab(3);
                }));
        if (connectionMode == 1) page.addView(buildMonkeyPanel());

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
        page.addView(text("This app is a pure audio tool: it does not set any "
                + "frequency. Tune the radio yourself — 434.750 FM is the "
                + "frequency most JL1 stations use. Keep levels low: FM limiters "
                + "distort loud data audio.", 14, MUTED));
        Button rxToggle = actionButton(rxOn ? "Stop acoustic RX" : "Start acoustic RX");
        rxToggle.setOnClickListener(v -> {
            if (rxOn) { audio.stopRx(); rxOn = false; setStatus("RX stopped"); }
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
        page.addView(text("Report heard JL1 stations to pskreporter.info "
                + "(mode JL1), like JungleLink Studio does. The app only hears "
                + "audio, so pick the band your radio is on: that band's JL1 "
                + "frequency is what gets reported.", 14, MUTED));
        Button pskToggle = actionButton(pskEnabled
                ? "PSK Reporter: ON — tap to turn off"
                : "PSK Reporter: OFF — tap to turn on");
        pskToggle.setOnClickListener(v -> {
            pskEnabled = !pskEnabled;
            prefs.edit().putBoolean("pskEnabled", pskEnabled).apply();
            psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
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
            psk.configure(pskEnabled, callsign, effectiveGrid(), pskBand);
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
        page.addView(text("DX Jungle JL1 Chat v0.2.11 — audio tool or Monkey Talkie "
                + "Bluetooth companion (experimental). Audio scope + "
                + "waterfall, PSK Reporter reporting, Quick Send templates "
                + "and directed chats with ACK, raw-audio capture and an "
                + "audio debug panel with clipping alert.", 14, MUTED));
        return scroll;
    }

    // ------------------------------------------------- Monkey Talkie panel
    private View buildMonkeyPanel() {
        LinearLayout panel = card();
        panel.addView(text("Monkey Talkie Bluetooth (experimental) — "
                + "Ferrite link protocol, no audio. Receiving is "
                + "confirmed on hardware: JL1 from the radio decoder "
                + "lands in Chats and All messages. Sending uses the "
                + "proposed jl1 terminal command; until the firmware has "
                + "it, the radio will refuse and you will see that here.",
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

        panel.addView(text("Terminal (Ferrite CMD) — try: help, slot, ui",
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
                if (rxOn) {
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
        if (st == null) {
            sb.append("Peak/RMS: no audio yet");
        } else {
            sb.append(String.format(Locale.US,
                    "Peak %.1f dBFS · RMS %.1f dBFS · headroom %.1f dB\n",
                    st.peakDbfs, st.rmsDbfs, st.headroomDb));
            sb.append(String.format(Locale.US,
                    "Clipping last 10 s: %d samples (%.2f%%)",
                    audio.getClipCountLast10s(),
                    audio.getClipPercentLast10s()));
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
                + "App: v0.2.10\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE
                + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Callsign: " + callsign + "\n"
                + "Modem speed: " + SPEED_NAMES[speed]
                + " · TX level: " + txLevel + "%\n"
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
                        + " — starting Ferrite session…";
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
