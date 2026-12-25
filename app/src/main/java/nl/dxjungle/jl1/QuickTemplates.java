package nl.dxjungle.jl1;

import java.nio.charset.StandardCharsets;

/**
 * The 16 Quick Send templates, editable by the operator
 * (2026-12-25). Pure Java, unit-tested; MainActivity owns the
 * UI and the SharedPreferences storage, this class owns the
 * defaults, the persisted encoding and the validation.
 *
 * Send-path rule (see MainActivity.sendQuick): a slot whose
 * text still equals the stock default below can go out as a
 * template index — Bluetooth sub-op 3, the radio prepends its
 * own callsign — exactly as before editing existed. An edited
 * slot has no index the radio knows, so it goes out as plain
 * text instead: directed sub-op 1 / broadcast sub-op 2 over
 * Bluetooth (the radio composes callsign/grid, the app never
 * prepends identity in Monkey Talkie mode), and in Audio mode
 * as the composed "CALLSIGN text" chat text with the usual
 * location append. Resetting a slot to its default therefore
 * also restores the index path for that slot.
 *
 * By DX Jungle — dxjungle.nl.
 */
public final class QuickTemplates {
    private QuickTemplates() { }

    /** Number of Quick Send slots; the radio knows 1..16. */
    public static final int COUNT = 16;

    /**
     * Longest template text the editor accepts, in UTF-8 BYTES
     * (v0.2.20: emoji/accented templates are allowed). On air the
     * callsign (and grid/GPS when send-location is on) is
     * composed around the template, and the radio's composed
     * on-air text budget is 64 bytes including that identity;
     * 48 bytes leaves room for it instead of letting the
     * composed text run over. Counting bytes, not chars, is
     * what keeps an emoji template (4 bytes per emoji, 2 per
     * accented letter) inside that budget: 48 chars of emoji
     * would be 192 bytes on air.
     */
    public static final int MAX_BYTES = 48;

    /**
     * Back-compat alias: the limit used to count UTF-16 chars.
     * It is a byte limit now — prefer {@link #MAX_BYTES}.
     */
    public static final int MAX_CHARS = MAX_BYTES;

    /**
     * Above this many UTF-8 bytes the editor still saves, but
     * warns: with callsign + grid the composed on-air text gets
     * close to (or past) the 64-byte JL1 text budget and takes
     * noticeably longer to transmit.
     */
    public static final int WARN_BYTES = 40;

    /** Back-compat alias for {@link #WARN_BYTES} (bytes now). */
    public static final int WARN_CHARS = WARN_BYTES;

    /** UTF-8 byte length of a template (normalised first). */
    public static int utf8Bytes(String text) {
        return normalize(text)
                .getBytes(StandardCharsets.UTF_8).length;
    }

    /** The stock templates, exact and in radio index order. */
    public static final String[] DEFAULTS = {
            "CQ CQ CQ", "QRV VOICE", "QRV JL1", "QSL", "ROGER",
            "PSE REPEAT", "STANDBY", "CALL ME", "QSY VOICE",
            "SIGNAL TEST", "REPORT PSE", "ALL OK", "NEED HELP",
            "QRT", "73", "BEER TIME"
    };

    /** A fresh copy of the stock templates. */
    public static String[] defaults() {
        return DEFAULTS.clone();
    }

    /**
     * Canonical form of a template: trimmed, every run of
     * whitespace (including newlines) collapsed to one space.
     * Null becomes "". The persisted encoding relies on this:
     * a normalised template never contains a newline.
     */
    public static String normalize(String text) {
        if (text == null) return "";
        return text.trim().replaceAll("\\s+", " ");
    }

    /** Why a candidate template text is (not) acceptable. */
    public enum Validation {
        OK,
        EMPTY,
        TOO_LONG
    }

    /** Validate raw editor input (normalised first). */
    public static Validation validate(String text) {
        String t = normalize(text);
        if (t.isEmpty()) return Validation.EMPTY;
        if (t.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Validation.TOO_LONG;
        }
        return Validation.OK;
    }

    /** Operator-facing reason for a failed validation, or "". */
    public static String validationMessage(Validation v) {
        switch (v) {
            case EMPTY:
                return "Template is empty — type a text or reset "
                        + "the slot to its default.";
            case TOO_LONG:
                return "Template is too long — max " + MAX_BYTES
                        + " bytes on air (callsign/grid is added "
                        + "around it; an emoji counts as 4 bytes, "
                        + "an accented letter as 2).";
            default:
                return "";
        }
    }

    /**
     * True when a valid template is long enough to warn about
     * the composed on-air length; saving still goes ahead.
     */
    public static boolean isLong(String text) {
        return utf8Bytes(text) > WARN_BYTES;
    }

    private static boolean validSlot(int slot) {
        return slot >= 0 && slot < COUNT;
    }

    /**
     * True when this slot's text is still (or again) the stock
     * default, so it may use the template-index send path.
     * Comparison is on the normalised text, so re-typing the
     * default with stray spaces counts as stock.
     */
    public static boolean isStock(String[] templates, int slot) {
        if (!validSlot(slot) || templates == null
                || slot >= templates.length) {
            return false;
        }
        return DEFAULTS[slot].equals(normalize(templates[slot]));
    }

    /** How a Quick Send tap must be transmitted. */
    public enum SendKind {
        /** Stock text: template index (BT sub-op 3 / audio). */
        STOCK_INDEX,
        /** Edited text: plain text, identity composed around it. */
        PLAIN_TEXT
    }

    /** The send kind for one slot of the current template set. */
    public static SendKind sendKind(String[] templates, int slot) {
        return isStock(templates, slot)
                ? SendKind.STOCK_INDEX : SendKind.PLAIN_TEXT;
    }

    /**
     * A copy of {@code templates} with one slot replaced by the
     * normalised {@code text}. The caller validates first; an
     * invalid text or slot leaves that slot at its default
     * rather than storing something unsendable.
     */
    public static String[] withSlot(String[] templates, int slot,
                                    String text) {
        String[] out = sanitize(templates);
        if (validSlot(slot)) {
            out[slot] = validate(text) == Validation.OK
                    ? normalize(text) : DEFAULTS[slot];
        }
        return out;
    }

    /** A copy with one slot back to its stock default. */
    public static String[] resetSlot(String[] templates, int slot) {
        String[] out = sanitize(templates);
        if (validSlot(slot)) out[slot] = DEFAULTS[slot];
        return out;
    }

    /** True when any slot differs from its stock default. */
    public static boolean anyEdited(String[] templates) {
        for (int i = 0; i < COUNT; i++) {
            if (!isStock(templates, i)) return true;
        }
        return false;
    }

    /**
     * A safe template set from anything: exactly COUNT entries,
     * each normalised and valid, defaults filling every gap.
     * A corrupt stored value can therefore never brick Quick
     * Send or a restart.
     */
    public static String[] sanitize(String[] templates) {
        String[] out = defaults();
        if (templates == null) return out;
        for (int i = 0; i < COUNT && i < templates.length; i++) {
            if (validate(templates[i]) == Validation.OK) {
                out[i] = normalize(templates[i]);
            }
        }
        return out;
    }

    /**
     * Persisted form: the COUNT normalised templates joined by
     * newlines (normalisation guarantees none contains one).
     * Stored as one SharedPreferences string.
     */
    public static String encode(String[] templates) {
        String[] safe = sanitize(templates);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < COUNT; i++) {
            if (i > 0) sb.append('\n');
            sb.append(safe[i]);
        }
        return sb.toString();
    }

    /**
     * Inverse of {@link #encode}. Anything unexpected — null,
     * empty, wrong slot count, an invalid slot — degrades to
     * the stock default for the affected slot(s), never throws.
     */
    public static String[] decode(String stored) {
        if (stored == null || stored.isEmpty()) return defaults();
        return sanitize(stored.split("\n", -1));
    }
}
