package nl.dxjungle.jl1;

import java.util.Locale;

/**
 * Where a received JL1 message lands in the chat UI.
 *
 * Field lesson (2026-12-24): a directed message whose DST is the
 * radio's callsign — not necessarily the callsign typed into the
 * app — used to land only in Channel, so the sender's chat never
 * appeared and the message looked lost. Since v0.2.15 the radio
 * reports its identity in the extended STATUS answer and the
 * caller passes that as "my callsign" in Monkey Talkie mode
 * (SendRouter.effectiveIdentity); the rule stays deliberately
 * generous so no received message can silently disappear, also
 * while the identity is still unknown (older firmware):
 *
 *   - every received message goes to All messages (caller's job);
 *   - broadcast/CQ/HELLO goes to Channel;
 *   - a directed message always groups under the peer (the sender,
 *     or the destination when the sender is our own station), and
 *     that chat/station is auto-created by the caller;
 *   - directed traffic that is not addressed to our identity
 *     ALSO goes to Channel with a "to DST" label, so third-party
 *     traffic stays visible there too.
 *
 * APRS SSID (v0.2.25, DX Jungle — dxjungle.nl): a station
 * identity is CALL[-SSID] with SSID 0..15, -7 the handheld,
 * SSID 0 the bare callsign. PD1XYZ and PD1XYZ-7 are separate
 * stations with separate chats — avoiding duplicate calls is
 * the point — while a directed message to the bare PD1XYZ
 * still counts as addressed to the PD1XYZ-7 handheld (legacy
 * addressing; Jl1Protocol.addressedTo). A message to another
 * SSID of my callsign is overheard traffic for that station,
 * grouped under the sender and shown in Channel, never
 * claimed as mine.
 *
 * Originator rule (v0.2.25): the caller passes the originator
 * as {@code from} for relayed/RP messages (ext-trailer ORIGIN
 * or the origin inside legacy RP text), so the chat peer,
 * station and reply target are always the originator; the
 * repeater lives only in the bubble's ↻ relay details.
 *
 * By DX Jungle — dxjungle.nl.
 */
public final class ChatRouting {
    private ChatRouting() { }

    public static final class Route {
        /** Chat key: "*" for Channel, else the peer identity. */
        public String chatKey = "*";
        /** Also show in Channel (directed, not addressed to us). */
        public boolean alsoChannel;
        /** DST addresses our station (bare-call alias tolerant). */
        public boolean forMe;
        /** Sender is our own station (exact CALL-SSID). */
        public boolean fromMe;
        public String status = "";
    }

    /**
     * Station identity of an identity, SSID kept, @username
     * stripped, -0 canonicalised away: "PD1XYZ-7@JO22" ->
     * "PD1XYZ-7", "PD1XYZ-0" -> "PD1XYZ". Unparseable input
     * (a display name, "?") passes through trimmed/upper-case
     * minus any @suffix, as before.
     */
    public static String callsignOf(String identity) {
        if (identity == null) return "";
        String station = Jl1Protocol.identityCallsign(identity);
        if (!station.isEmpty()) return station;
        String s = identity.trim();
        int at = s.indexOf('@');
        if (at > 0) s = s.substring(0, at);
        return s.toUpperCase(Locale.US);
    }

    /**
     * Bare callsign (the operator) of an identity, SSID and
     * @username stripped: "PD1XYZ-7@JO22" -> "PD1XYZ".
     */
    public static String baseCallsignOf(String identity) {
        String base = Jl1Protocol.baseCallsign(identity);
        if (!base.isEmpty()) return base;
        String station = callsignOf(identity);
        int dash = station.lastIndexOf('-');
        return dash > 0 ? station.substring(0, dash) : station;
    }

    /**
     * True when two identities are the same station: exact
     * CALL-SSID (@username ignored). PD1XYZ and PD1XYZ-7 are
     * different stations.
     */
    public static boolean sameStation(String a, String b) {
        String ca = callsignOf(a);
        return !ca.isEmpty() && ca.equals(callsignOf(b));
    }

    /**
     * True when two identities are the same operator (bare
     * callsign equal, any SSID). Echo/RP/text-dedupe matching
     * only — stations and chats stay separate per SSID.
     */
    public static boolean sameOperator(String a, String b) {
        String ca = baseCallsignOf(a);
        return !ca.isEmpty() && ca.equals(baseCallsignOf(b));
    }

    /**
     * True when {@code dst} addresses station {@code me}:
     * exact station, or the bare callsign as legacy alias for
     * my SSID station. Another SSID is not for me.
     */
    public static boolean addressedTo(String dst, String me) {
        return Jl1Protocol.addressedTo(dst, me);
    }

    /** True when {@code identity} is our own station. */
    public static boolean isOwnStation(String identity,
                                       String me) {
        return sameStation(identity, me);
    }

    /**
     * True when {@code identity} may appear as a heard
     * station for operator {@code me} (v0.2.50-test
     * attribution fix): a real station identity that is
     * not our own station. Our own CALL-SSID is never a
     * heard station — an own echo, our own ACK target or
     * a restored history row must not plot RX/TX SNR on
     * ourselves. Another SSID of the same operator (the
     * home station PD1XYZ-1 heard by handheld PD1XYZ-7)
     * IS a heard station. While {@code me} is still
     * unknown (empty) nothing is filtered here; the
     * caller prunes once the identity is known.
     */
    public static boolean isHeardStation(String identity,
                                         String me) {
        String key = stationKey(identity);
        if (key.isEmpty() || "?".equals(key)
                || "*".equals(key)) {
            return false;
        }
        return !isOwnStation(key, me);
    }

    /** Canonical chat/station key for an identity. */
    public static String stationKey(String identity) {
        String normalized = Jl1Protocol.normalizeIdentity(
                identity == null ? "" : identity);
        return normalized.isEmpty()
                ? (identity == null ? "" : identity.trim())
                : normalized;
    }

    public static Route route(String from, String dst, boolean broadcast,
                              String myCallsign) {
        Route r = new Route();
        String sender = from == null || from.trim().isEmpty()
                ? "?" : stationKey(from);
        String dest = dst == null || dst.trim().isEmpty()
                ? "*" : stationKey(dst);
        r.fromMe = sameStation(sender, myCallsign);
        r.forMe = !broadcast && addressedTo(dest, myCallsign);
        if (broadcast || "*".equals(dest)) {
            r.chatKey = "*";
            r.status = "broadcast";
            return r;
        }
        // Group by the other party, whoever addressed whom.
        // The peer keeps its full CALL-SSID identity, so the
        // home station and the handheld get separate chats.
        r.chatKey = r.fromMe ? dest : sender;
        if (r.forMe) {
            r.status = "directed to you";
        } else if (r.fromMe) {
            r.status = "from your station · to " + dest;
            r.alsoChannel = true;
        } else {
            // Addressed to another station (possibly another
            // SSID of my own callsign): visible under the
            // sender AND in Channel, never hidden, never mine.
            r.status = "to " + dest;
            r.alsoChannel = true;
        }
        return r;
    }
}
