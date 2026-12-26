package nl.dxjungle.jl1;

import java.io.ByteArrayOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * PSK Reporter (pskreporter.info) reception reporting for JL1, the same
 * way JungleLink Studio on DXJungle.nl reports: the station that hears a
 * JL1 frame reports it with mode "JL1". The app itself is only an audio
 * tool, so the radio frequency cannot be measured — the user picks a
 * preferred band in Settings and that band's JL1 frequency is reported.
 *
 * Protocol: IPFIX (RFC 5101) datagrams over UDP to
 * report.pskreporter.info:4739, per https://pskreporter.info/pskdev.html.
 * Enterprise number 30351 (0x768F). Receiver template 0x9992
 * (receiverCallsign, receiverLocator, decodingSoftware), sender template
 * 0x9993 (senderCallsign, frequency Hz, sNR, mode, informationSource,
 * senderLocator, flowStartSeconds). Datagrams go out at most once per
 * five minutes, as PSK Reporter asks; the same callsign on the same band
 * is reported at most once per five minutes.
 *
 * Reporting is opt-in (default off) and needs the user's own callsign
 * (amateur or CB, e.g. 19XX01) and Maidenhead grid from Settings.
 *
 * SSID decision (v0.2.25, DX Jungle — dxjungle.nl): JL1 station
 * identities may carry an APRS SSID (PD1XYZ-7 = the handheld),
 * and heard-station parsing accepts that everywhere in the
 * app. PSK Reporter, however, is always fed the BARE callsign,
 * for the receiver and for every heard sender. Reasons: the
 * PSK Reporter callsign fields identify the licensed operator
 * (amateur/CB call), an SSID is only a local station
 * distinguisher; reporting PD1XYZ-7 would create a separate
 * pseudo-station next to PD1XYZ, split the operator's spots
 * over two identities and risk the spot not matching the
 * operator at all. Propagation reporting wants the operator,
 * so home and handheld spots aggregate under the bare call.
 * The app itself keeps PD1XYZ and PD1XYZ-7 as separate
 * stations/chats; only the PSK spot strips the SSID. A spot
 * for a relayed/RP message names the ORIGINATOR (bare call,
 * originator grid), never the repeater.
 */
public class PskReporter {
    public static final String HOST = "report.pskreporter.info";
    public static final int PORT = 4739;
    public static final String MODE = "JL1";
    public static final String SOFTWARE = "DX Jungle JL1 Chat Android";
    static final long FLUSH_INTERVAL_MS = 5 * 60 * 1000L;
    static final long DEDUPE_MS = 5 * 60 * 1000L;

    /** Preferred band for reporting; frequency is the JL1 spot frequency. */
    public enum Band {
        BAND_11M("11 m", 27_250_000L, "27.250 MHz"),
        BAND_10M("10 m", 29_600_000L, "29.600 MHz"),
        BAND_70CM("70 cm", 434_750_000L, "434.750 MHz");

        public final String label;
        public final long frequencyHz;
        public final String frequencyLabel;

        Band(String label, long frequencyHz, String frequencyLabel) {
            this.label = label;
            this.frequencyHz = frequencyHz;
            this.frequencyLabel = frequencyLabel;
        }

        public static Band fromName(String name) {
            for (Band b : values()) if (b.name().equals(name)) return b;
            return BAND_70CM;
        }
    }

    public static class Spot {
        public final String callsign;
        public final String grid;
        public final long frequencyHz;
        public final Integer snrDb;
        public final long heardAtMs;

        public Spot(String callsign, String grid, long frequencyHz, Integer snrDb, long heardAtMs) {
            this.callsign = callsign;
            this.grid = grid == null ? "" : grid;
            this.frequencyHz = frequencyHz;
            this.snrDb = snrDb;
            this.heardAtMs = heardAtMs;
        }
    }

    public interface StatusListener { void onStatus(String status); }

    // Amateur calls (PD1XYZ, PA0XYZ, DL1ABC/P) and CB calls (19XX01).
    private static final Pattern CALLSIGN =
            Pattern.compile("^[A-Z0-9]{1,3}[A-Z]{1,3}[0-9]{0,3}(/[A-Z0-9]{1,4})?$");
    private static final Pattern GRID =
            Pattern.compile("^[A-R]{2}[0-9]{2}([A-X]{2}([0-9]{2})?)?$", Pattern.CASE_INSENSITIVE);

    /**
     * The callsign as PSK Reporter gets it: bare call, APRS
     * SSID and @username stripped ("PD1XYZ-7" -> "PD1XYZ"),
     * or "" when the input is not a usable callsign (including
     * an SSID above 15 or the NOCALL placeholder).
     */
    public static String pskCallsign(String call) {
        if (call == null) return "";
        String base = Jl1Protocol.baseCallsign(call);
        if (base.isEmpty() || SendLocation.isNoCall(base)) {
            return "";
        }
        return base.length() >= 3 && base.length() <= 12
                && CALLSIGN.matcher(base).matches()
                && base.chars().anyMatch(Character::isLetter)
                ? base : "";
    }

    /** True for a bare call or a CALL-SSID station identity. */
    public static boolean isValidCallsign(String call) {
        return !pskCallsign(call).isEmpty();
    }

    public static boolean isValidGrid(String grid) {
        return grid != null && GRID.matcher(grid.trim()).matches();
    }

    public static String normalizeGrid(String grid) {
        if (!isValidGrid(grid)) return "";
        String g = grid.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            sb.append(i < 2 ? Character.toUpperCase(c) : Character.toLowerCase(c));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------- IPFIX build
    private static void u16(ByteArrayOutputStream out, int v) {
        out.write((v >> 8) & 0xFF); out.write(v & 0xFF);
    }

    private static void u32(ByteArrayOutputStream out, long v) {
        out.write((int) (v >> 24) & 0xFF); out.write((int) (v >> 16) & 0xFF);
        out.write((int) (v >> 8) & 0xFF); out.write((int) v & 0xFF);
    }

    private static void field(ByteArrayOutputStream out, int id, int length) {
        u16(out, 0x8000 | id); u16(out, length); u32(out, 30351);
    }

    private static void stringField(ByteArrayOutputStream out, String s) {
        byte[] b = s.getBytes(StandardCharsets.US_ASCII);
        out.write(Math.min(b.length, 254));
        out.write(b, 0, Math.min(b.length, 254));
    }

    private static byte[] pad4(ByteArrayOutputStream set) {
        byte[] b = set.toByteArray();
        int padded = (b.length + 3) & ~3;
        byte[] out = new byte[padded];
        System.arraycopy(b, 0, out, 0, b.length);
        out[2] = (byte) (padded >> 8); out[3] = (byte) padded;
        return out;
    }

    /**
     * Build one IPFIX datagram: header, receiver + sender templates,
     * receiver record, sender records. Pure function, unit-tested.
     */
    public static byte[] buildDatagram(String receiverCall, String receiverGrid,
                                       List<Spot> spots, long sequence,
                                       int observationDomainId, long exportTimeSec) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();

        // Receiver template set (0x9992): receiverCallsign(2),
        // receiverLocator(4), decodingSoftware(8).
        ByteArrayOutputStream rxTpl = new ByteArrayOutputStream();
        u16(rxTpl, 2); u16(rxTpl, 0);
        u16(rxTpl, 0x9992); u16(rxTpl, 3);
        field(rxTpl, 2, 0xFFFF); field(rxTpl, 4, 0xFFFF); field(rxTpl, 8, 0xFFFF);
        u16(rxTpl, 0);
        byte[] rxTplBytes = pad4(rxTpl);
        body.write(rxTplBytes, 0, rxTplBytes.length);

        // Sender template set (0x9993): senderCallsign(1), frequency(5),
        // sNR(6), mode(10), informationSource(11), senderLocator(3),
        // flowStartSeconds(150, standard IE).
        ByteArrayOutputStream txTpl = new ByteArrayOutputStream();
        u16(txTpl, 2); u16(txTpl, 0);
        u16(txTpl, 0x9993); u16(txTpl, 7);
        field(txTpl, 1, 0xFFFF); field(txTpl, 5, 4); field(txTpl, 6, 1);
        field(txTpl, 10, 0xFFFF); field(txTpl, 11, 1); field(txTpl, 3, 0xFFFF);
        u16(txTpl, 150); u16(txTpl, 4);
        byte[] txTplBytes = pad4(txTpl);
        body.write(txTplBytes, 0, txTplBytes.length);

        // Receiver record.
        ByteArrayOutputStream rx = new ByteArrayOutputStream();
        u16(rx, 0x9992); u16(rx, 0);
        stringField(rx, receiverCall);
        stringField(rx, normalizeGrid(receiverGrid));
        stringField(rx, SOFTWARE);
        byte[] rxBytes = pad4(rx);
        body.write(rxBytes, 0, rxBytes.length);

        // Sender records.
        ByteArrayOutputStream tx = new ByteArrayOutputStream();
        u16(tx, 0x9993); u16(tx, 0);
        for (Spot s : spots) {
            stringField(tx, s.callsign);
            u32(tx, s.frequencyHz);
            int snr = s.snrDb == null ? 0 : Math.max(-128, Math.min(127, s.snrDb));
            tx.write(snr & 0xFF);
            stringField(tx, MODE);
            tx.write(1); // informationSource: automatic extraction
            stringField(tx, normalizeGrid(s.grid));
            u32(tx, s.heardAtMs / 1000L);
        }
        byte[] txBytes = pad4(tx);
        body.write(txBytes, 0, txBytes.length);

        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        u16(packet, 10);                       // IPFIX version
        u16(packet, 16 + body.size());         // total length
        u32(packet, exportTimeSec);            // export time
        u32(packet, sequence);                 // sequence number
        u32(packet, observationDomainId & 0xFFFFFFFFL);
        byte[] bodyBytes = body.toByteArray();
        packet.write(bodyBytes, 0, bodyBytes.length);
        return packet.toByteArray();
    }

    // ------------------------------------------------------------- reporter
    private final StatusListener listener;
    private final List<Spot> queue = new ArrayList<>();
    private final Map<String, Long> lastReported = new HashMap<>();
    private final int observationDomainId = new Random().nextInt();
    private long sequence;
    private long lastFlushMs;
    private boolean enabled;
    private String ownCall = "";
    private String ownGrid = "";
    private Band band = Band.BAND_70CM;
    private String lastStatus = "Off";

    public PskReporter(StatusListener listener) { this.listener = listener; }

    public synchronized void configure(boolean enabled, String ownCall, String ownGrid, Band band) {
        this.enabled = enabled;
        // Receiver identity is reported bare (SSID decision
        // above): in Monkey Talkie mode this is the radio's
        // PD1XYZ-7, reported as PD1XYZ. An unusable call keeps
        // its raw form so describe() can say what is wrong.
        String bare = pskCallsign(ownCall);
        this.ownCall = !bare.isEmpty() ? bare
                : ownCall == null ? ""
                        : ownCall.trim().toUpperCase(
                                java.util.Locale.US);
        this.ownGrid = normalizeGrid(ownGrid);
        this.band = band;
        if (!enabled) queue.clear();
        setStatus(describe());
    }

    public synchronized boolean isEnabled() { return enabled; }
    public synchronized int queued() { return queue.size(); }
    public synchronized String lastStatus() { return lastStatus; }

    private String describe() {
        if (!enabled) return "Off";
        if (SendLocation.isNoCall(ownCall))
            return "On, but set your own callsign first (still NOCALL)";
        if (!isValidCallsign(ownCall)) return "On, but set a valid callsign first";
        if (ownGrid.isEmpty()) return "On, but set your grid first";
        return "On · " + band.label + " " + band.frequencyLabel + " · mode JL1";
    }

    /**
     * Queue a heard station (the originator for relayed/RP
     * traffic, never the repeater). The spot carries the bare
     * callsign; hearing any SSID of my own call is hearing
     * myself and is never reported. Returns true when it will
     * be reported.
     */
    public synchronized boolean heard(String callsign, String grid, Integer snrDb) {
        if (!enabled || callsign == null) return false;
        String call = pskCallsign(callsign);
        if (call.isEmpty() || call.equals(pskCallsign(ownCall))) return false;
        if (!isValidCallsign(ownCall) || ownGrid.isEmpty()) return false;
        long now = System.currentTimeMillis();
        String key = call + "|" + band.name();
        Long last = lastReported.get(key);
        if (last != null && now - last < DEDUPE_MS) return false;
        lastReported.put(key, now);
        queue.add(new Spot(call, grid, band.frequencyHz, snrDb, now));
        setStatus(describe() + " · " + queue.size() + " queued");
        return true;
    }

    /** Called from the app tick; flushes at most once per five minutes. */
    public void tick() {
        List<Spot> batch;
        String call, grid;
        synchronized (this) {
            long now = System.currentTimeMillis();
            if (!enabled || queue.isEmpty()) return;
            if (lastFlushMs != 0 && now - lastFlushMs < FLUSH_INTERVAL_MS
                    && queue.size() < 50) return;
            batch = new ArrayList<>(queue);
            queue.clear();
            lastFlushMs = now;
            call = ownCall; grid = ownGrid;
        }
        sendBatch(call, grid, batch);
    }

    private void sendBatch(String call, String grid, List<Spot> batch) {
        long seq;
        synchronized (this) { seq = sequence; sequence += batch.size(); }
        byte[] packet = buildDatagram(call, grid, batch, seq,
                observationDomainId, System.currentTimeMillis() / 1000L);
        new Thread(() -> {
            try (DatagramSocket socket = new DatagramSocket()) {
                InetAddress addr = InetAddress.getByName(HOST);
                socket.send(new DatagramPacket(packet, packet.length, addr, PORT));
                synchronized (PskReporter.this) {
                    setStatus("Sent " + batch.size() + " report"
                            + (batch.size() == 1 ? "" : "s") + " · " + describe());
                }
            } catch (Exception e) {
                synchronized (PskReporter.this) {
                    setStatus("Send failed (" + e.getClass().getSimpleName()
                            + ") · " + describe());
                }
            }
        }, "jl1-pskreporter").start();
    }

    private void setStatus(String s) {
        lastStatus = s;
        if (listener != null) listener.onStatus(s);
    }
}
