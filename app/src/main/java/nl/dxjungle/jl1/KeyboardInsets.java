package nl.dxjungle.jl1;

/**
 * Composer-above-keyboard arithmetic (field bug 2026-12-24: the
 * on-screen keyboard covered the text field and Send button, so
 * sending needed the keyboard dismissed first).
 *
 * The manifest declares {@code adjustResize}; on API 30+
 * MainActivity also pads the root view by the IME window inset
 * (see {@code applyKeyboardInsets}). The bottom padding is
 * whichever is taller — the navigation bar or the keyboard —
 * so the composer sits directly above the keyboard while
 * typing and above the navigation bar the rest of the time,
 * in every chat view (Channel, All messages, directed chats:
 * they all share the same page layout).
 *
 * Pure functions, unit-tested. By DX Jungle — dxjungle.nl.
 */
public final class KeyboardInsets {
    private KeyboardInsets() { }

    /** Bottom padding for the root view, in pixels. */
    public static int bottomPadding(int navigationBarBottomPx,
                                    int imeBottomPx) {
        return Math.max(Math.max(0, navigationBarBottomPx),
                Math.max(0, imeBottomPx));
    }

    /** True when the IME inset means the keyboard is up. */
    public static boolean isKeyboardVisible(int imeBottomPx) {
        return imeBottomPx > 0;
    }
}
