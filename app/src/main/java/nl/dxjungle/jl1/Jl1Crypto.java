// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * JL1 payload encryption (v0.2.21), shared wire spec with the
 * Monkey Talkie firmware. By DX Jungle — dxjungle.nl.
 *
 * <p>Only the CHAT/CQ payload words are encrypted; the JL1 header
 * (source, destination, message id) and a short readable prefix
 * (callsign/grid, e.g. {@code "PD1XYZ JO22NC "} or
 * {@code "CQ PD1XYZ JO22NC "}) stay in the clear so stations stay
 * identifiable and heard-station/PSK logic keeps working. The
 * frame flag {@code 0x10} (Jl1Protocol.FLAG_ENCRYPTED) marks an
 * encrypted payload:
 *
 * <pre>
 *   [prefix_len u8][plain prefix][nonce 12][ciphertext][tag 16]
 * </pre>
 *
 * <p>Cipher: ChaCha20-Poly1305 IETF (RFC 8439), implemented here
 * in pure Java because Android's ChaCha20-Poly1305 Cipher needs
 * API 28 and this app supports Android 7 (API 24). Key:
 * PBKDF2-HMAC-SHA256(passphrase UTF-8 bytes, salt
 * {@code "JL1 payload encryption v1"},
 * {@link #PBKDF2_ITERATIONS} iterations, 32 bytes).
 * Only the derived key is stored (app prefs / radio), never the
 * passphrase. AAD binds the ciphertext to its frame:
 * {@code "JL1ENC1" || src || 0x00 || dst || 0x00 || msg_id u16 BE
 * || kind u8} where kind is the JL1 frame type (CHAT=4, CQ=5) and
 * src/dst are the exact header identities ("*" for broadcast).
 * Nonce: 12 fresh SecureRandom bytes per message; ARQ retries
 * reuse the exact same payload bytes (Jl1Protocol stores the
 * fragment), so a retry never re-encrypts.
 *
 * <p>Length: one fragment, payload at most {@link #MAX_PAYLOAD}
 * (120) bytes, matching the firmware cap — encrypted messages are
 * never fragmented by this app and never truncated; too-long words
 * are refused with a friendly message. Overhead is
 * {@code 1 + prefix + 12 + 16} bytes.
 *
 * <p>WARNING: encrypted traffic may not be allowed on amateur /
 * PMR / CB bands in many countries. Checking the local rules is
 * the operator's responsibility. This class is data only; nothing
 * here authenticates a station beyond "knows the shared key".
 */
public final class Jl1Crypto {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** Encrypted payload cap, single fragment (firmware parity). */
    public static final int MAX_PAYLOAD = 120;
    public static final int NONCE_LEN = 12;
    public static final int TAG_LEN = 16;
    public static final int KEY_LEN = 32;
    /** 1 (prefix_len) + 12 (nonce) + 16 (tag), prefix/words extra. */
    public static final int OVERHEAD = 1 + NONCE_LEN + TAG_LEN;

    public static final String SALT = "JL1 payload encryption v1";

    // ============================================================
    // KDF ITERATION COUNT — THE single place to change it.
    // ============================================================
    // PBKDF2-HMAC-SHA256 rounds for passphrase -> key. This value
    // MUST match the Monkey Talkie firmware exactly, or app and
    // radio derive different keys from the same passphrase.
    // Aligned 2026-12-25 with firmware fix 4cb66b9d: 8192 rounds
    // (salt "JL1 payload encryption v1", 32-byte key), derived
    // in chunks on the radio so the MCU watchdog stays fed.
    // The earlier 50000-round derivation ran long enough to
    // trip the watchdog / reset the radio while setting a key.
    // WARNING: keys derived with the old 50000 rounds do NOT
    // match keys derived now — a key set before this change
    // must be re-set (same passphrase) on BOTH sides.
    public static final int PBKDF2_ITERATIONS = 8192;
    public static final String AAD_MAGIC = "JL1ENC1";

    /** Bubble text when a message cannot be decrypted here. */
    public static final String PLACEHOLDER = "🔒 Encrypted message";

    private static final SecureRandom RANDOM = new SecureRandom();

    private Jl1Crypto() { }

    // ------------------------------------------------------------ key

    /**
     * Derive the 32-byte key from a passphrase (UTF-8 bytes, so
     * every implementation derives the same key for the same typed
     * passphrase, emoji included). {@link #PBKDF2_ITERATIONS}
     * PBKDF2 rounds take a noticeable moment on an old phone —
     * ALWAYS call this off the UI thread (MainActivity derives
     * the Audio-mode key on a background thread).
     */
    public static byte[] deriveKey(String passphrase) {
        byte[] password = (passphrase == null ? "" : passphrase)
                .getBytes(UTF8);
        return pbkdf2HmacSha256(password, SALT.getBytes(UTF8),
                PBKDF2_ITERATIONS, KEY_LEN);
    }

    /** PBKDF2-HMAC-SHA256 (RFC 2898), pure Java. */
    static byte[] pbkdf2HmacSha256(byte[] password, byte[] salt,
                                   int iterations, int dkLen) {
        byte[] out = new byte[dkLen];
        int blocks = (dkLen + 31) / 32;
        byte[] u = new byte[32];
        byte[] t = new byte[32];
        for (int block = 1; block <= blocks; block++) {
            byte[] first = new byte[salt.length + 4];
            System.arraycopy(salt, 0, first, 0, salt.length);
            first[salt.length] = (byte) (block >>> 24);
            first[salt.length + 1] = (byte) (block >>> 16);
            first[salt.length + 2] = (byte) (block >>> 8);
            first[salt.length + 3] = (byte) block;
            u = hmacSha256(password, first);
            System.arraycopy(u, 0, t, 0, 32);
            for (int i = 1; i < iterations; i++) {
                u = hmacSha256(password, u);
                for (int j = 0; j < 32; j++) t[j] ^= u[j];
            }
            int take = Math.min(32, dkLen - (block - 1) * 32);
            System.arraycopy(t, 0, out, (block - 1) * 32, take);
        }
        Arrays.fill(u, (byte) 0);
        Arrays.fill(t, (byte) 0);
        return out;
    }

    private static byte[] hmacSha256(byte[] key, byte[] message) {
        try {
            byte[] k = key.length > 64
                    ? MessageDigest.getInstance("SHA-256").digest(key)
                    : key;
            byte[] inner = new byte[64 + message.length];
            byte[] outerPad = new byte[64];
            for (int i = 0; i < 64; i++) {
                byte b = i < k.length ? k[i] : 0;
                inner[i] = (byte) (b ^ 0x36);
                outerPad[i] = (byte) (b ^ 0x5c);
            }
            System.arraycopy(message, 0, inner, 64, message.length);
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] innerHash = sha.digest(inner);
            byte[] outer = new byte[64 + innerHash.length];
            System.arraycopy(outerPad, 0, outer, 0, 64);
            System.arraycopy(innerHash, 0, outer, 64, innerHash.length);
            return sha.digest(outer);
        } catch (Exception e) {
            // SHA-256 is mandatory on Android and the JVM.
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    // ------------------------------------------------------------ AAD

    /** AAD = "JL1ENC1" || src || 0 || dst || 0 || msg_id BE || kind. */
    public static byte[] aad(String src, String dst, int msgId, int kind) {
        byte[] magic = AAD_MAGIC.getBytes(UTF8);
        byte[] s = (src == null ? "" : src).getBytes(UTF8);
        byte[] d = (dst == null ? "" : dst).getBytes(UTF8);
        byte[] out = new byte[magic.length + s.length + 1
                + d.length + 1 + 2 + 1];
        int i = 0;
        System.arraycopy(magic, 0, out, i, magic.length); i += magic.length;
        System.arraycopy(s, 0, out, i, s.length); i += s.length;
        out[i++] = 0;
        System.arraycopy(d, 0, out, i, d.length); i += d.length;
        out[i++] = 0;
        out[i++] = (byte) (msgId >>> 8);
        out[i++] = (byte) msgId;
        out[i] = (byte) kind;
        return out;
    }

    // ------------------------------------------------------- payload

    /** Max UTF-8 bytes of user words that fit with this prefix. */
    public static int maxWordsBytes(String prefix) {
        int prefixBytes = (prefix == null ? "" : prefix)
                .getBytes(UTF8).length;
        return MAX_PAYLOAD - OVERHEAD - prefixBytes;
    }

    /** True when prefix + words fit the single-fragment cap. */
    public static boolean fits(String prefix, String words) {
        int wordsBytes = (words == null ? "" : words)
                .getBytes(UTF8).length;
        return wordsBytes <= maxWordsBytes(prefix);
    }

    /**
     * Friendly refusal for too-long encrypted words, or "" when it
     * fits. Never truncates: the operator shortens the message.
     */
    public static String tooLongMessage(String prefix, String words) {
        if (fits(prefix, words)) return "";
        int wordsBytes = (words == null ? "" : words)
                .getBytes(UTF8).length;
        return "🔒 Too long to encrypt: max " + maxWordsBytes(prefix)
                + " bytes of text with your callsign/grid prefix"
                + " (yours is " + wordsBytes + " bytes; emoji count"
                + " as 4). Shorten the message — nothing was sent.";
    }

    /**
     * Encrypt user words into a JL1 payload with a readable prefix.
     * Throws IllegalArgumentException (friendly text) when the
     * result would exceed the 120-byte single-fragment cap.
     */
    public static byte[] encryptPayload(byte[] key, String prefix,
                                        String words, String src,
                                        String dst, int msgId, int kind) {
        byte[] nonce = new byte[NONCE_LEN];
        RANDOM.nextBytes(nonce);
        return encryptPayload(key, prefix, words, src, dst, msgId,
                kind, nonce);
    }

    /** As above with a caller nonce (tests / shared test vector). */
    public static byte[] encryptPayload(byte[] key, String prefix,
                                        String words, String src,
                                        String dst, int msgId, int kind,
                                        byte[] nonce) {
        String refusal = tooLongMessage(prefix, words);
        if (!refusal.isEmpty()) throw new IllegalArgumentException(refusal);
        byte[] prefixBytes = (prefix == null ? "" : prefix).getBytes(UTF8);
        if (prefixBytes.length > 255) {
            throw new IllegalArgumentException("Prefix too long.");
        }
        byte[] plain = (words == null ? "" : words).getBytes(UTF8);
        byte[] sealed = aeadEncrypt(key, nonce, plain,
                aad(src, dst, msgId, kind));
        byte[] out = new byte[1 + prefixBytes.length + NONCE_LEN
                + sealed.length];
        out[0] = (byte) prefixBytes.length;
        System.arraycopy(prefixBytes, 0, out, 1, prefixBytes.length);
        System.arraycopy(nonce, 0, out, 1 + prefixBytes.length, NONCE_LEN);
        System.arraycopy(sealed, 0, out,
                1 + prefixBytes.length + NONCE_LEN, sealed.length);
        return out;
    }

    /** Result of opening an encrypted payload. */
    public static final class Opened {
        /** Readable prefix (callsign/grid), "" when unparseable. */
        public String prefix = "";
        /** Decrypted user words; "" unless {@link #decrypted}. */
        public String words = "";
        /** True only when the tag verified with our key. */
        public boolean decrypted;
        /** Full display text: prefix+words, or the placeholder. */
        public String displayText() {
            return decrypted ? prefix + words : PLACEHOLDER;
        }
    }

    /**
     * Open an encrypted payload. Never throws on wire data: no key,
     * wrong key, tampered bytes or a malformed payload all come
     * back as {@code decrypted == false} with whatever readable
     * prefix could be parsed (for station/grid logic), so the UI
     * shows the locked placeholder instead of gibberish.
     */
    public static Opened decryptPayload(byte[] key, byte[] payload,
                                        String src, String dst,
                                        int msgId, int kind) {
        Opened opened = new Opened();
        if (payload == null || payload.length < OVERHEAD) return opened;
        int prefixLen = payload[0] & 0xff;
        if (1 + prefixLen + NONCE_LEN + TAG_LEN > payload.length) {
            return opened;
        }
        opened.prefix = new String(payload, 1, prefixLen, UTF8);
        if (key == null || key.length != KEY_LEN) return opened;
        byte[] nonce = Arrays.copyOfRange(payload, 1 + prefixLen,
                1 + prefixLen + NONCE_LEN);
        byte[] sealed = Arrays.copyOfRange(payload,
                1 + prefixLen + NONCE_LEN, payload.length);
        byte[] plain = aeadDecrypt(key, nonce, sealed,
                aad(src, dst, msgId, kind));
        if (plain == null) return opened;
        opened.words = new String(plain, UTF8);
        opened.decrypted = true;
        return opened;
    }

    /** Readable prefix of a payload without decrypting, or "". */
    public static String readablePrefix(byte[] payload) {
        if (payload == null || payload.length < 1) return "";
        int prefixLen = payload[0] & 0xff;
        if (1 + prefixLen > payload.length) return "";
        return new String(payload, 1, prefixLen, UTF8);
    }

    // ------------------------------------------- ChaCha20-Poly1305 AEAD

    /**
     * RFC 8439 AEAD encryption; returns ciphertext || tag(16).
     * Public so other JL1 developers can run the RFC test
     * vector against this implementation.
     */
    public static byte[] aeadEncrypt(byte[] key, byte[] nonce, byte[] plain,
                              byte[] aad) {
        byte[] polyKey = chachaBlock(key, nonce, 0);
        byte[] cipher = chacha20(key, nonce, 1, plain);
        byte[] tag = poly1305Tag(polyKey, aad, cipher);
        Arrays.fill(polyKey, (byte) 0);
        byte[] out = new byte[cipher.length + TAG_LEN];
        System.arraycopy(cipher, 0, out, 0, cipher.length);
        System.arraycopy(tag, 0, out, cipher.length, TAG_LEN);
        return out;
    }

    /** RFC 8439 AEAD decryption; null when the tag does not verify. */
    public static byte[] aeadDecrypt(byte[] key, byte[] nonce, byte[] sealed,
                              byte[] aad) {
        if (sealed == null || sealed.length < TAG_LEN) return null;
        byte[] cipher = Arrays.copyOfRange(sealed, 0,
                sealed.length - TAG_LEN);
        byte[] tag = Arrays.copyOfRange(sealed,
                sealed.length - TAG_LEN, sealed.length);
        byte[] polyKey = chachaBlock(key, nonce, 0);
        byte[] expected = poly1305Tag(polyKey, aad, cipher);
        Arrays.fill(polyKey, (byte) 0);
        int diff = 0;
        for (int i = 0; i < TAG_LEN; i++) diff |= tag[i] ^ expected[i];
        if (diff != 0) return null;
        return chacha20(key, nonce, 1, cipher);
    }

    private static byte[] poly1305Tag(byte[] polyKey, byte[] aad,
                                      byte[] cipher) {
        // MAC data: aad || pad16 || cipher || pad16 ||
        // len(aad) u64 LE || len(cipher) u64 LE (RFC 8439 §2.8).
        int aadPad = (16 - (aad.length % 16)) % 16;
        int cipherPad = (16 - (cipher.length % 16)) % 16;
        byte[] mac = new byte[aad.length + aadPad + cipher.length
                + cipherPad + 16];
        int i = 0;
        System.arraycopy(aad, 0, mac, i, aad.length); i += aad.length + aadPad;
        System.arraycopy(cipher, 0, mac, i, cipher.length);
        i += cipher.length + cipherPad;
        putU64Le(mac, i, aad.length);
        putU64Le(mac, i + 8, cipher.length);
        return poly1305(mac, polyKey);
    }

    private static void putU64Le(byte[] out, int pos, long value) {
        for (int i = 0; i < 8; i++) {
            out[pos + i] = (byte) (value >>> (8 * i));
        }
    }

    // ChaCha20 (RFC 8439 §2.3/2.4), 32-byte key, 12-byte nonce,
    // 32-bit block counter.
    private static byte[] chacha20(byte[] key, byte[] nonce,
                                   int counter, byte[] data) {
        byte[] out = new byte[data.length];
        int pos = 0;
        int blockCounter = counter;
        while (pos < data.length) {
            byte[] block = chachaBlock(key, nonce, blockCounter++);
            int take = Math.min(64, data.length - pos);
            for (int i = 0; i < take; i++) {
                out[pos + i] = (byte) (data[pos + i] ^ block[i]);
            }
            pos += take;
        }
        return out;
    }

    static byte[] chachaBlock(byte[] key, byte[] nonce, int counter) {
        int[] state = new int[16];
        state[0] = 0x61707865; // "expa"
        state[1] = 0x3320646e; // "nd 3"
        state[2] = 0x79622d32; // "2-by"
        state[3] = 0x6b206574; // "te k"
        for (int i = 0; i < 8; i++) state[4 + i] = le32(key, i * 4);
        state[12] = counter;
        for (int i = 0; i < 3; i++) state[13 + i] = le32(nonce, i * 4);
        int[] work = state.clone();
        for (int round = 0; round < 10; round++) {
            quarter(work, 0, 4, 8, 12);
            quarter(work, 1, 5, 9, 13);
            quarter(work, 2, 6, 10, 14);
            quarter(work, 3, 7, 11, 15);
            quarter(work, 0, 5, 10, 15);
            quarter(work, 1, 6, 11, 12);
            quarter(work, 2, 7, 8, 13);
            quarter(work, 3, 4, 9, 14);
        }
        byte[] out = new byte[64];
        for (int i = 0; i < 16; i++) {
            int v = work[i] + state[i];
            out[i * 4] = (byte) v;
            out[i * 4 + 1] = (byte) (v >>> 8);
            out[i * 4 + 2] = (byte) (v >>> 16);
            out[i * 4 + 3] = (byte) (v >>> 24);
        }
        return out;
    }

    private static void quarter(int[] x, int a, int b, int c, int d) {
        x[a] += x[b]; x[d] = rotl(x[d] ^ x[a], 16);
        x[c] += x[d]; x[b] = rotl(x[b] ^ x[c], 12);
        x[a] += x[b]; x[d] = rotl(x[d] ^ x[a], 8);
        x[c] += x[d]; x[b] = rotl(x[b] ^ x[c], 7);
    }

    private static int rotl(int v, int bits) {
        return (v << bits) | (v >>> (32 - bits));
    }

    private static int le32(byte[] bytes, int pos) {
        return (bytes[pos] & 0xff) | ((bytes[pos + 1] & 0xff) << 8)
                | ((bytes[pos + 2] & 0xff) << 16)
                | ((bytes[pos + 3] & 0xff) << 24);
    }

    // Poly1305 (RFC 8439 §2.5) with 26-bit limbs in longs.
    static byte[] poly1305(byte[] message, byte[] key32) {
        long t0 = le32(key32, 0) & 0xffffffffL;
        long t1 = le32(key32, 4) & 0xffffffffL;
        long t2 = le32(key32, 8) & 0xffffffffL;
        long t3 = le32(key32, 12) & 0xffffffffL;
        // r clamped: r &= 0x0ffffffc0ffffffc0ffffffc0fffffff
        long r0 = t0 & 0x3ffffffL;
        long r1 = ((t0 >>> 26) | (t1 << 6)) & 0x3ffff03L;
        long r2 = ((t1 >>> 20) | (t2 << 12)) & 0x3ffc0ffL;
        long r3 = ((t2 >>> 14) | (t3 << 18)) & 0x3f03fffL;
        long r4 = (t3 >>> 8) & 0x00fffffL;
        long s1 = r1 * 5, s2 = r2 * 5, s3 = r3 * 5, s4 = r4 * 5;

        long h0 = 0, h1 = 0, h2 = 0, h3 = 0, h4 = 0;
        int pos = 0;
        while (pos < message.length) {
            int take = Math.min(16, message.length - pos);
            byte[] block = new byte[17];
            System.arraycopy(message, pos, block, 0, take);
            block[take] = 1; // the appended 1 byte (2^(8*take))
            long b0 = le32(block, 0) & 0xffffffffL;
            long b1 = le32(block, 4) & 0xffffffffL;
            long b2 = le32(block, 8) & 0xffffffffL;
            long b3 = le32(block, 12) & 0xffffffffL;
            h0 += b0 & 0x3ffffffL;
            h1 += ((b0 >>> 26) | (b1 << 6)) & 0x3ffffffL;
            h2 += ((b1 >>> 20) | (b2 << 12)) & 0x3ffffffL;
            h3 += ((b2 >>> 14) | (b3 << 18)) & 0x3ffffffL;
            h4 += (b3 >>> 8) | ((long) (block[16] & 0xff) << 24);

            long d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1;
            long d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2;
            long d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3;
            long d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4;
            long d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0;

            long c = d0 >>> 26; h0 = d0 & 0x3ffffffL;
            d1 += c; c = d1 >>> 26; h1 = d1 & 0x3ffffffL;
            d2 += c; c = d2 >>> 26; h2 = d2 & 0x3ffffffL;
            d3 += c; c = d3 >>> 26; h3 = d3 & 0x3ffffffL;
            d4 += c; c = d4 >>> 26; h4 = d4 & 0x3ffffffL;
            h0 += c * 5; c = h0 >>> 26; h0 &= 0x3ffffffL;
            h1 += c;
            pos += take;
        }

        // Full carry propagation.
        long c = h1 >>> 26; h1 &= 0x3ffffffL; h2 += c;
        c = h2 >>> 26; h2 &= 0x3ffffffL; h3 += c;
        c = h3 >>> 26; h3 &= 0x3ffffffL; h4 += c;
        c = h4 >>> 26; h4 &= 0x3ffffffL; h0 += c * 5;
        c = h0 >>> 26; h0 &= 0x3ffffffL; h1 += c;

        // Compute h + -p, select h if h < p else h - p.
        long g0 = h0 + 5; c = g0 >>> 26; g0 &= 0x3ffffffL;
        long g1 = h1 + c; c = g1 >>> 26; g1 &= 0x3ffffffL;
        long g2 = h2 + c; c = g2 >>> 26; g2 &= 0x3ffffffL;
        long g3 = h3 + c; c = g3 >>> 26; g3 &= 0x3ffffffL;
        long g4 = h4 + c - (1L << 26);
        // g4 is negative exactly when h < p; then keep h,
        // otherwise select g = h - p.
        long mask = g4 < 0 ? 0 : -1L;
        long notMask = ~mask;
        h0 = (h0 & notMask) | (g0 & mask);
        h1 = (h1 & notMask) | (g1 & mask);
        h2 = (h2 & notMask) | (g2 & mask);
        h3 = (h3 & notMask) | (g3 & mask);
        h4 = (h4 & notMask) | (g4 & mask);

        // Serialize h mod 2^128, add pad (key[16..32]) mod 2^128.
        long f0 = (h0 | (h1 << 26)) & 0xffffffffL;
        long f1 = ((h1 >>> 6) | (h2 << 20)) & 0xffffffffL;
        long f2 = ((h2 >>> 12) | (h3 << 14)) & 0xffffffffL;
        long f3 = ((h3 >>> 18) | (h4 << 8)) & 0xffffffffL;
        long pad0 = le32(key32, 16) & 0xffffffffL;
        long pad1 = le32(key32, 20) & 0xffffffffL;
        long pad2 = le32(key32, 24) & 0xffffffffL;
        long pad3 = le32(key32, 28) & 0xffffffffL;
        long sum = f0 + pad0;
        long out0 = sum & 0xffffffffL;
        sum = f1 + pad1 + (sum >>> 32);
        long out1 = sum & 0xffffffffL;
        sum = f2 + pad2 + (sum >>> 32);
        long out2 = sum & 0xffffffffL;
        sum = f3 + pad3 + (sum >>> 32);
        long out3 = sum & 0xffffffffL;
        byte[] tag = new byte[16];
        putU32Le(tag, 0, out0);
        putU32Le(tag, 4, out1);
        putU32Le(tag, 8, out2);
        putU32Le(tag, 12, out3);
        return tag;
    }

    private static void putU32Le(byte[] out, int pos, long value) {
        out[pos] = (byte) value;
        out[pos + 1] = (byte) (value >>> 8);
        out[pos + 2] = (byte) (value >>> 16);
        out[pos + 3] = (byte) (value >>> 24);
    }

    // ------------------------------------------------------------ hex

    public static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xf, 16));
            sb.append(Character.forDigit(b & 0xf, 16));
        }
        return sb.toString();
    }

    /** Parse hex (stored derived key); null when malformed. */
    public static byte[] fromHex(String hex) {
        if (hex == null || (hex.length() % 2) != 0) return null;
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
