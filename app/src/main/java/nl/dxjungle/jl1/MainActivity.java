package nl.dxjungle.jl1;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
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
 * radio protocol, in DX Jungle colours (jungle green / banana yellow).
 * v0.1 works acoustically: phone speaker + microphone next to a handheld
 * on 434.750 FM. Bluetooth to the Monkey Talkie is an experimental
 * explorer until the firmware grows a JL1 companion protocol
 * (docs/BT-COMPANION.md).
 */
public class MainActivity extends Activity {
    // DX Jungle palette (same as the DX Jungle Tools app / site).
    static final int BG = Color.parseColor("#071F15");
    static final int SURFACE = Color.parseColor("#0B2E1F");
    static final int SURFACE2 = Color.parseColor("#143D2B");
    static final int ACCENT = Color.parseColor("#2A6B4A");
    static final int BANANA = Color.parseColor("#FFD23F");
    static final int TEXT = Color.parseColor("#EAF6EE");
    static final int MUTED = Color.parseColor("#C8E6D5");

    static final String[] TEMPLATES = {
            "CQ CQ CQ", "QRV VOICE", "QRV JL1", "QSL", "ROGER", "PSE REPEAT",
            "STANDBY", "CALL ME", "QSY VOICE", "SIGNAL TEST", "REPORT PSE",
            "ALL OK", "NEED HELP", "QRT", "73", "BEER TIME"
    };
    static final String[] SPEED_NAMES = {"Robust (BPSK)", "Normal (QPSK)", "Fast (16-QAM)"};
    static final String BROADCAST = "*";

    static class Msg {
        String from, dst, text, status;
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

    private String callsign;
    private int speed;
    private int txLevel; // 0..100
    private int favourite; // template index
    private String currentChat = BROADCAST;
    private int currentTab = 0;

    private final Map<String, List<Msg>> chats = new LinkedHashMap<>();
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
        callsign = prefs.getString("callsign", "PD1TWO");
        speed = prefs.getInt("speed", 0);
        txLevel = prefs.getInt("txLevel", 70);
        favourite = prefs.getInt("favourite", 1);
        chats.put(BROADCAST, new ArrayList<>());

        buildSession();
        decoder = new Jl1Modem.StreamDecoder(result -> {
            if (result.bytes != null) {
                synchronized (session) { session.receive(result.bytes, result.snrDb); }
            }
        });
        audio = new AudioEngine(samples -> decoder.push(samples));
        bt = new BtManager(this, btListener);

        setContentView(buildRoot());
        showTab(0);
        requestPermissionsIfNeeded();
        ui.postDelayed(this::tickLoop, 1000);
    }

    private void buildSession() {
        session = new Jl1Protocol.Session(callsign, this::transmitFrame, new Jl1Protocol.Session.Events() {
            @Override public void onChat(String from, String dst, boolean broadcast,
                                         String text, int msgId, Double snr) {
                ui.post(() -> addIncoming(from, dst, broadcast, text, snr));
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
                ui.post(() -> addIncoming(from, BROADCAST, true, "CQ: " + text, snr));
            }
            @Override public void onHello(String from, String grid, String info) {
                ui.post(() -> {
                    noteStation(from, null, grid);
                    toast("HELLO from " + from + (info.isEmpty() ? "" : " — " + info));
                });
            }
        });
    }

    private void tickLoop() {
        synchronized (session) { session.tick(); }
        ui.postDelayed(this::tickLoop, 1000);
    }

    private void requestPermissionsIfNeeded() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO);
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
        } else {
            startRx();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        startRx();
    }

    private void startRx() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            setStatus("Microphone permission needed for acoustic RX");
            return;
        }
        rxOn = audio.startRx();
        setStatus(rxOn ? "Listening (acoustic) · 434.750 · " + SPEED_NAMES[speed]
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

    private void sendText(String text, String dst) {
        try {
            int msgId; synchronized (session) { msgId = session.sendChat(text, dst); }
            Msg m = new Msg();
            m.from = callsign; m.dst = dst; m.text = text;
            m.at = System.currentTimeMillis(); m.msgId = msgId; m.mine = true;
            m.status = BROADCAST.equals(dst) ? "broadcast · no ACK" : "sent · waiting ACK";
            chatFor(dst).add(m);
            if (currentTab == 0) refreshChat();
        } catch (Exception e) {
            toast(e.getMessage());
        }
    }

    // ------------------------------------------------------------ RX events
    private List<Msg> chatFor(String key) {
        List<Msg> list = chats.get(key);
        if (list == null) { list = new ArrayList<>(); chats.put(key, list); }
        return list;
    }

    private void addIncoming(String from, String dst, boolean broadcast,
                             String text, Double snr) {
        Msg m = new Msg();
        m.from = from; m.dst = dst; m.text = text;
        m.at = System.currentTimeMillis(); m.snr = snr; m.mine = false;
        m.status = broadcast ? "broadcast"
                : (isForMe(dst) ? "directed to you · ACK sent" : "to " + dst);
        // Directed chats group by peer; everything else lands in the
        // channel so traffic for others stays visible too.
        String key = (!broadcast && isForMe(dst)) ? from : BROADCAST;
        chatFor(key).add(m);
        noteStation(from, snr, "");
        if (currentTab == 0) refreshChat();
        setStatus("Heard " + from + (snr != null
                ? " · SNR " + String.format(Locale.US, "%.0f", snr) + " dB" : ""));
    }

    private boolean isForMe(String dst) {
        return dst.equalsIgnoreCase(callsign)
                || dst.toUpperCase(Locale.US).startsWith(callsign.toUpperCase(Locale.US) + "@");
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
        if (currentTab == 1) showTab(1);
    }

    // ------------------------------------------------------------ UI shell
    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(10));
        header.setBackgroundColor(SURFACE);
        TextView title = text("🍌 DX Jungle JL1", 22, BANANA);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView sub = text("JL1 Chat · JungleLink radio chat · 434.750", 13, MUTED);
        headerStatus = text("Starting…", 13, MUTED);
        header.addView(title);
        header.addView(sub);
        header.addView(headerStatus);
        root.addView(header);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(SURFACE);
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
        return root;
    }

    private void setStatus(String s) {
        if (headerStatus != null) headerStatus.setText(s);
    }

    private void showTab(int tab) {
        currentTab = tab;
        for (int i = 0; i < tabButtons.length; i++) {
            tabButtons[i].setTextColor(i == tab ? BANANA : MUTED);
        }
        content.removeAllViews();
        switch (tab) {
            case 0: content.addView(buildChatsTab()); break;
            case 1: content.addView(buildStationsTab()); break;
            case 2: content.addView(buildQuickTab()); break;
            default: content.addView(buildSettingsTab()); break;
        }
    }

    // ------------------------------------------------------------ Chats tab
    private View buildChatsTab() {
        LinearLayout page = page();
        // Conversation picker (MeshCore-style list, compact chips row).
        LinearLayout picker = new LinearLayout(this);
        picker.setOrientation(LinearLayout.HORIZONTAL);
        ScrollView pickerScroll = new ScrollView(this);
        pickerScroll.addView(picker);
        for (String key : chats.keySet()) {
            Button b = chip(BROADCAST.equals(key) ? "📻 Channel 434.750" : key,
                    key.equals(currentChat));
            b.setOnClickListener(v -> { currentChat = key; showTab(0); });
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
        composer.setHint(BROADCAST.equals(currentChat)
                ? "Message to all stations…" : "Message to " + currentChat + "…");
        composer.setTextColor(TEXT);
        composer.setHintTextColor(MUTED);
        composer.setBackground(rounded(SURFACE2, dp(20)));
        composer.setPadding(dp(16), dp(10), dp(16), dp(10));
        composerRow.addView(composer, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button send = new Button(this);
        send.setText("Send");
        send.setTextColor(BG);
        send.setBackground(rounded(BANANA, dp(20)));
        send.setOnClickListener(v -> {
            String text = composer.getText().toString().trim();
            if (text.isEmpty()) return;
            composer.setText("");
            sendText(text, currentChat);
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
        input.setHint("Callsign, e.g. PD1RGW");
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
                    currentChat = call;
                    showTab(0);
                })
                .show();
    }

    private void refreshChat() {
        if (chatList == null) return;
        chatList.removeAllViews();
        List<Msg> list = chatFor(currentChat);
        if (list.isEmpty()) {
            TextView empty = text("No messages yet.\n\nPut the phone near your radio "
                    + "on 434.750 FM, or send a Quick Send template like "
                    + callsign + " QRV JL1.", 15, MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(40), dp(16), dp(16));
            chatList.addView(empty);
        }
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.US);
        for (Msg m : list) {
            LinearLayout bubble = new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setBackground(rounded(m.mine ? ACCENT : SURFACE2, dp(14)));
            bubble.setPadding(dp(12), dp(8), dp(12), dp(8));
            String head = (m.mine ? "You" : m.from) + " · " + fmt.format(new Date(m.at))
                    + (m.snr != null ? " · SNR " + String.format(Locale.US, "%.0f", m.snr) + " dB" : "");
            TextView headView = text(head, 12, m.mine ? MUTED : BANANA);
            TextView bodyView = text(m.text, 16, TEXT);
            TextView statusView = text(m.status == null ? "" : m.status, 11, MUTED);
            bubble.addView(headView);
            bubble.addView(bodyView);
            if (m.status != null && !m.status.isEmpty()) bubble.addView(statusView);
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
            String detail = "Last " + fmt.format(new Date(s.lastAt))
                    + (s.snr != null ? " · SNR " + String.format(Locale.US, "%.0f", s.snr) + " dB" : "")
                    + (s.grid.isEmpty() ? "" : " · " + s.grid);
            row.addView(name);
            row.addView(text(detail, 13, MUTED));
            row.setOnClickListener(v -> {
                chatFor(s.identity);
                currentChat = s.identity;
                showTab(0);
            });
            page.addView(row);
        }
        Button hello = actionButton("Send HELLO (broadcast)");
        hello.setOnClickListener(v -> { synchronized (session) { session.hello("JL1 Chat Android", ""); } });
        page.addView(hello);
        Button cq = actionButton("Send CQ");
        cq.setOnClickListener(v -> { synchronized (session) { session.cq(callsign + " CQ CQ CQ"); } });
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
        callInput.setBackground(rounded(SURFACE2, dp(10)));
        callInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        page.addView(callInput);
        Button saveCall = actionButton("Save callsign");
        saveCall.setOnClickListener(v -> {
            String call = callInput.getText().toString().trim().toUpperCase(Locale.US);
            if (call.isEmpty()) return;
            callsign = call;
            prefs.edit().putString("callsign", callsign).apply();
            buildSession();
            toast("Callsign " + callsign);
        });
        page.addView(saveCall);

        page.addView(sectionTitle("Modem"));
        page.addView(text("Speed (Robust is best for acoustic coupling)", 13, MUTED));
        LinearLayout speedRow = new LinearLayout(this);
        for (int i = 0; i < SPEED_NAMES.length; i++) {
            final int index = i;
            Button b = chip(SPEED_NAMES[i].split(" ")[0], i == speed);
            b.setOnClickListener(v -> {
                speed = index;
                prefs.edit().putInt("speed", speed).apply();
                setStatus("Listening (acoustic) · 434.750 · " + SPEED_NAMES[speed]);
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
        page.addView(text("Frequency: 434.750 MHz FM (set on the radio; the app "
                + "only does audio in v0.1). Keep levels low: FM limiters distort "
                + "loud data audio.", 14, MUTED));
        Button rxToggle = actionButton(rxOn ? "Stop acoustic RX" : "Start acoustic RX");
        rxToggle.setOnClickListener(v -> {
            if (rxOn) { audio.stopRx(); rxOn = false; setStatus("RX stopped"); }
            else startRx();
            showTab(3);
        });
        page.addView(rxToggle);

        page.addView(sectionTitle("Monkey Talkie Bluetooth (experimental)"));
        page.addView(text("BLE explorer for the RT-950 Pro module (ff31/ff32/ffe1). "
                + "The firmware has no JL1 companion protocol yet, so this scans, "
                + "connects and logs raw bytes. Acoustic mode is the working path.",
                14, MUTED));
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
            disc.setOnClickListener(v -> { bt.disconnect(); showTab(3); });
            btRow.addView(disc);
        }
        page.addView(btRow);
        btDeviceList = new LinearLayout(this);
        btDeviceList.setOrientation(LinearLayout.VERTICAL);
        page.addView(btDeviceList);
        refreshBtDevices();
        btLogView = text(joinLog(), 12, MUTED);
        btLogView.setTypeface(Typeface.MONOSPACE);
        btLogView.setBackground(rounded(SURFACE, dp(10)));
        btLogView.setPadding(dp(10), dp(8), dp(10), dp(8));
        page.addView(btLogView);

        page.addView(sectionTitle("About"));
        page.addView(text("DX Jungle JL1 Chat v0.1.0 — JungleLink JL1 protocol, "
                + "same modem as dxjungle.nl JungleLink Studio and the Monkey "
                + "Talkie JL1 decoder. 🦍🍌", 14, MUTED));
        return scroll;
    }

    private String joinLog() {
        if (btLog.isEmpty()) return "BLE log is empty.";
        StringBuilder sb = new StringBuilder();
        for (String line : btLog) sb.append(line).append('\n');
        return sb.toString();
    }

    private void refreshBtDevices() {
        if (btDeviceList == null) return;
        btDeviceList.removeAllViews();
        for (String[] d : btDevices) {
            Button b = actionButton(d[0] + "  ·  " + d[1] + "  ·  " + d[2] + " dBm");
            b.setOnClickListener(v -> bt.connect(d[1]));
            btDeviceList.addView(b);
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
            ui.post(() -> {
                btLog.add(line);
                while (btLog.size() > 80) btLog.remove(0);
                if (btLogView != null) btLogView.setText(joinLog());
            });
        }
        @Override public void onConnected(String name) {
            ui.post(() -> setStatus("BLE connected: " + name + " (experimental)"));
        }
        @Override public void onDisconnected() {
            ui.post(() -> setStatus("BLE disconnected"));
        }
    };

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
        row.setBackground(rounded(SURFACE2, dp(12)));
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 18, BANANA);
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
        b.setBackground(rounded(SURFACE2, dp(12)));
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
        b.setTextColor(selected ? BG : TEXT);
        b.setBackground(rounded(selected ? BANANA : SURFACE2, dp(18)));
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
