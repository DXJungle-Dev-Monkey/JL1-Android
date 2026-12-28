package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Local monkey-avatar assignment (v0.2.36): every sender gets
 * one of the {@link #COUNT} bundled DX Jungle monkey heads,
 * picked at random the first time the station is seen and
 * then kept for that station — across restarts, via the
 * persisted mapping the caller stores (encode/decode here,
 * SharedPreferences in the activity). Different senders get
 * different monkeys while unused ones remain; once all
 * {@link #COUNT} are in use, the least-used monkeys are
 * handed out first so the spread stays even. Fully offline:
 * nothing about avatars ever goes over the radio or the
 * internet, and two phones may show different monkeys for
 * the same station — the avatar is a local face, not an
 * identity claim.
 *
 * The key is the full sender identity including SSID:
 * "PD1XYZ" (home station / repeater PC) and "PD1XYZ-7"
 * (handheld) are different stations and may get different
 * monkeys. Keys are trimmed and upper-cased so a stray
 * lower-case spelling keeps its monkey. Pure logic with an
 * injectable Random, unit-tested.
 */
public final class AvatarAssigner {
    /** Bundled monkey heads: drawable/aap_avatar_00..39. */
    public static final int COUNT = 40;

    private final Map<String, Integer> byIdentity =
            new LinkedHashMap<>();
    private final Random random;

    public AvatarAssigner(Map<String, Integer> saved,
                          Random random) {
        this.random = random == null ? new Random() : random;
        if (saved != null) {
            for (Map.Entry<String, Integer> e
                    : saved.entrySet()) {
                String key = key(e.getKey());
                Integer value = e.getValue();
                if (!key.isEmpty() && value != null
                        && value >= 0 && value < COUNT) {
                    byIdentity.put(key, value);
                }
            }
        }
    }

    /** Canonical mapping key for a sender identity. */
    public static String key(String identity) {
        return identity == null ? ""
                : identity.trim().toUpperCase(Locale.US);
    }

    /** True when this identity already has its monkey. */
    public synchronized boolean contains(String identity) {
        return byIdentity.containsKey(key(identity));
    }

    /**
     * The monkey index (0..COUNT-1) for a sender: the stored
     * one when known, otherwise a random pick among the
     * least-used monkeys (unused ones first), remembered for
     * next time. An empty identity gets monkey 0 without
     * being stored, so a not-yet-known own identity never
     * claims a face.
     */
    public synchronized int avatarFor(String identity) {
        String key = key(identity);
        if (key.isEmpty()) return 0;
        Integer known = byIdentity.get(key);
        if (known != null) return known;
        int[] use = new int[COUNT];
        for (int index : byIdentity.values()) use[index]++;
        int least = Integer.MAX_VALUE;
        for (int n : use) least = Math.min(least, n);
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            if (use[i] == least) candidates.add(i);
        }
        int pick = candidates.get(
                random.nextInt(candidates.size()));
        byIdentity.put(key, pick);
        return pick;
    }

    /** How many identities have a monkey so far. */
    public synchronized int size() {
        return byIdentity.size();
    }

    /**
     * Persisted form: one "index<TAB>identity" line per
     * station. Identities never contain tabs or newlines
     * (callsign[-SSID][@qualifier]), so no escaping is
     * needed; decode skips anything malformed instead of
     * failing startup.
     */
    public synchronized String encode() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e
                : byIdentity.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getValue()).append('\t')
                    .append(e.getKey());
        }
        return sb.toString();
    }

    public static Map<String, Integer> decode(String stored) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (stored == null) return out;
        for (String line : stored.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            try {
                int index = Integer.parseInt(
                        line.substring(0, tab).trim());
                String key = key(line.substring(tab + 1));
                if (!key.isEmpty() && index >= 0
                        && index < COUNT) {
                    out.put(key, index);
                }
            } catch (NumberFormatException ignored) {
                // Corrupt line: that station simply gets a
                // fresh monkey next time it is heard.
            }
        }
        return out;
    }
}
