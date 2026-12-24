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
 *     or the destination when the sender is our own callsign), and
 *     that chat/station is auto-created by the caller;
 *   - directed traffic that is not addressed to our identity
 *     ALSO goes to Channel with a "to DST" label, so third-party
 *     traffic stays visible there too.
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
        /** DST addresses our identity (identity@… tolerant). */
        public boolean forMe;
        /** Sender is our own callsign (e.g. our radio in the log). */
        public boolean fromMe;
        public String status = "";
    }

    /** Callsign part of an identity ("PD1XYZ@JO22" -> "PD1XYZ"). */
    public static String callsignOf(String identity) {
        if (identity == null) return "";
        String s = identity.trim();
        int at = s.indexOf('@');
        if (at > 0) s = s.substring(0, at);
        return s.toUpperCase(Locale.US);
    }

    /** True when two identities are the same station. */
    public static boolean sameStation(String a, String b) {
        String ca = callsignOf(a);
        return !ca.isEmpty() && ca.equals(callsignOf(b));
    }

    public static Route route(String from, String dst, boolean broadcast,
                              String myCallsign) {
        Route r = new Route();
        String sender = from == null || from.trim().isEmpty()
                ? "?" : from.trim();
        String dest = dst == null || dst.trim().isEmpty()
                ? "*" : dst.trim();
        r.fromMe = sameStation(sender, myCallsign);
        r.forMe = !broadcast && sameStation(dest, myCallsign);
        if (broadcast || "*".equals(dest)) {
            r.chatKey = "*";
            r.status = "broadcast";
            return r;
        }
        // Group by the other party, whoever addressed whom.
        r.chatKey = r.fromMe ? dest : sender;
        if (r.forMe) {
            r.status = "directed to you";
        } else if (r.fromMe) {
            r.status = "from your callsign · to " + dest;
            r.alsoChannel = true;
        } else {
            // Addressed to the radio or a third station: visible
            // under the sender AND in Channel, never hidden.
            r.status = "to " + dest;
            r.alsoChannel = true;
        }
        return r;
    }
}
