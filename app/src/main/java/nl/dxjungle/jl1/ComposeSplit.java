package nl.dxjungle.jl1;

import java.util.ArrayList;
import java.util.List;

/**
 * Splitting an over-long composer text into sequential
 * messages that each fit the on-air byte budget (v0.2.36).
 * The caller computes the per-message word budget from
 * ComposeLength's mirror of the compose path (identity,
 * location and ENC overhead already subtracted, so every
 * part is counted with its own prefix) and sends the parts
 * in order through the existing send queue; each part is
 * its own message with its own ACK state.
 *
 * Breaks prefer the last space inside the budget so words
 * stay whole; a single word longer than the budget is cut
 * hard, but always on a character boundary — a surrogate
 * pair (emoji) or a multi-byte letter is never split.
 * Byte counts are UTF-8, same as ComposeLength. Pure
 * functions, unit-tested.
 */
public final class ComposeSplit {
    private ComposeSplit() { }

    /** UTF-8 bytes of one code point. */
    static int codePointBytes(int cp) {
        if (cp < 0x80) return 1;
        if (cp < 0x800) return 2;
        if (cp < 0x10000) return 3;
        return 4;
    }

    /**
     * Split {@code text} into parts of at most
     * {@code maxBytes} UTF-8 bytes each. Text that already
     * fits comes back as a single part, unchanged apart
     * from trimming. Empty/blank text yields no parts, and
     * a budget too small for even one character of the
     * text yields an empty list too — the caller then
     * refuses instead of sending a cut-up message.
     */
    public static List<String> split(String text,
                                     int maxBytes) {
        List<String> parts = new ArrayList<>();
        if (text == null) return parts;
        String rest = text.trim();
        if (rest.isEmpty() || maxBytes <= 0) return parts;
        while (!rest.isEmpty()) {
            if (ComposeLength.utf8Bytes(rest) <= maxBytes) {
                parts.add(rest);
                break;
            }
            // Longest prefix within budget, on a code-point
            // boundary, remembering the last space inside it.
            int bytes = 0;
            int end = 0; // char index just past the prefix
            int lastSpace = -1;
            while (end < rest.length()) {
                int cp = rest.codePointAt(end);
                int cpBytes = codePointBytes(cp);
                if (bytes + cpBytes > maxBytes) break;
                bytes += cpBytes;
                if (cp == ' ') lastSpace = end;
                end += Character.charCount(cp);
            }
            if (end == 0) {
                // One character alone busts the budget.
                return new ArrayList<>();
            }
            // Prefer a word break when it keeps at least
            // half the budget; a very early space would
            // waste a whole transmission on a few letters,
            // so then the hard cut wins.
            int cut = end;
            if (lastSpace > 0
                    && ComposeLength.utf8Bytes(
                            rest.substring(0, lastSpace))
                            * 2 >= maxBytes) {
                cut = lastSpace;
            }
            String part = rest.substring(0, cut).trim();
            if (!part.isEmpty()) parts.add(part);
            rest = rest.substring(cut).trim();
        }
        return parts;
    }
}
