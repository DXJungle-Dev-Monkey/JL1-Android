// SPDX-License-Identifier: GPL-3.0-or-later
package nl.dxjungle.jl1;

/**
 * JungleLink JL1 audio modem: bit-compatible Java port of
 * {@code site/js/junglelink-modem.mjs} (DX Jungle web modem).
 *
 * <p>Pure Java 8, no Android imports. OFDM-like multi-carrier modem in a
 * ~2 kHz SSB audio passband: sample rate 12 kHz, FFT 256 (46.875 Hz
 * spacing), cyclic prefix 64, 43 carriers (bins 11..53, ~516..2484 Hz),
 * 8 pilot carriers (carrier index % 6 == 0), 35 data carriers per
 * 26.7 ms symbol. Speeds: 0 Robust BPSK, 1 Normal QPSK, 2 Fast 16-QAM,
 * all with a rate-1/2 K=7 convolutional code (polynomials 0o133/0o171),
 * soft-decision Viterbi decoding, block interleaving (35 columns) and
 * scrambling. A repeated-carrier preamble gives Schmidl-Cox
 * timing/frequency-offset estimation; a known second preamble symbol
 * plus per-symbol pilots give channel estimation.
 *
 * <p>This layer transports opaque bytes (one JL1 frame, 1..512 bytes).
 * It does not know callsigns, chat text or BBS commands; see
 * {@link Jl1Protocol} for framing/session.
 *
 * <p>Wire compatibility notes: all integer/hash arithmetic replicates
 * the JS 32-bit overflow semantics exactly (Java {@code int} overflow
 * and {@code >>>} match JS {@code Math.imul}/{@code >>>}). Floating
 * point follows the JS formulas in {@code double}; modulated output was
 * verified sample-identical to the JS modulator (all 3 speeds, test
 * message), though other libm implementations could in principle
 * differ by float ulps, which would not affect decoding either way.
 */
public final class Jl1Modem {

    public static final int SAMPLE_RATE = 12000;
    public static final int FFT_SIZE = 256;
    public static final int CP = 64;
    public static final int SYMBOL_SAMPLES = FFT_SIZE + CP; // 320
    public static final int FIRST_BIN = 11; // 515.625 Hz
    public static final int LAST_BIN = 53;  // 2484.375 Hz
    public static final int MAX_PACKET_BYTES = 512;

    public static final int SPEED_ROBUST = 0; // BPSK
    public static final int SPEED_NORMAL = 1; // QPSK
    public static final int SPEED_FAST = 2;   // 16-QAM

    private static final int[] CARRIERS = new int[LAST_BIN - FIRST_BIN + 1]; // 43
    private static final boolean[] IS_PILOT = new boolean[CARRIERS.length];
    private static final int[] PILOT_INDEXES;
    private static final int[] DATA_INDEXES; // 35
    private static final int[] BITS_PER_CARRIER = {1, 2, 4};
    private static final int[] FEC_POLY = {0133, 0171}; // octal, as in JS 0o133/0o171

    static {
        int pilots = 0;
        for (int i = 0; i < CARRIERS.length; i++) {
            CARRIERS[i] = FIRST_BIN + i;
            IS_PILOT[i] = (i % 6 == 0);
            if (IS_PILOT[i]) pilots++;
        }
        PILOT_INDEXES = new int[pilots];
        DATA_INDEXES = new int[CARRIERS.length - pilots];
        int p = 0, d = 0;
        for (int i = 0; i < CARRIERS.length; i++) {
            if (IS_PILOT[i]) PILOT_INDEXES[p++] = i;
            else DATA_INDEXES[d++] = i;
        }
    }

    private Jl1Modem() {
    }

    /** Coded bits carried by one OFDM symbol at the given speed. */
    public static int bitsPerSymbol(int speed) {
        return DATA_INDEXES.length * BITS_PER_CARRIER[speed];
    }

    /** Result of {@link #demodulate(float[])}; mirrors the JS result object. */
    public static class Result {
        /** Decoded packet bytes; null when {@link #incomplete}. */
        public byte[] bytes;
        /** 0 Robust, 1 Normal, 2 Fast. */
        public int speed;
        /** Estimated SNR in dB (payload constellation error), NaN if unknown. */
        public double snrDb = Double.NaN;
        /** Frequency offset that was corrected, in Hz. */
        public double freqOffsetHz;
        /** Sample index where the packet (first preamble symbol) starts. */
        public int startSample;
        /** Sample index just past the last payload symbol. */
        public int endSample;
        /** Normalized correlation with the second preamble symbol, ~0..1. */
        public double syncQuality;
        /**
         * True when a valid header was found but the buffer does not yet
         * hold the whole packet; feed more samples and retry. In that
         * case only {@link #startSample} and {@link #neededSamples} are set.
         */
        public boolean incomplete;
        /** Total buffer length needed to decode this packet. */
        public int neededSamples;
    }

    // ------------------------------------------------------------------ FFT
    private static void fft(double[] re, double[] im, boolean inverse) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = (inverse ? 2 : -2) * Math.PI / len;
            double wr = Math.cos(angle);
            double wi = Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                double cwr = 1;
                double cwi = 0;
                for (int j = 0; j < len / 2; j++) {
                    int a = i + j;
                    int b = i + j + len / 2;
                    double vr = re[b] * cwr - im[b] * cwi;
                    double vi = re[b] * cwi + im[b] * cwr;
                    re[b] = re[a] - vr;
                    im[b] = im[a] - vi;
                    re[a] += vr;
                    im[a] += vi;
                    double nextWr = cwr * wr - cwi * wi;
                    cwi = cwr * wi + cwi * wr;
                    cwr = nextWr;
                }
            }
        }
        if (inverse) {
            for (int i = 0; i < n; i++) {
                re[i] /= n;
                im[i] /= n;
            }
        }
    }

    // ------------------------------------------------------- FEC (K=7, 1/2)
    private static int parity(int value) {
        int p = 0;
        while (value != 0) {
            p ^= value & 1;
            value >>= 1;
        }
        return p;
    }

    private static byte[] fecEncode(byte[] infoBits) {
        byte[] out = new byte[infoBits.length * 2];
        int state = 0;
        for (int i = 0; i < infoBits.length; i++) {
            int reg = ((infoBits[i] & 1) << 6) | state;
            out[i * 2] = (byte) parity(reg & FEC_POLY[0]);
            out[i * 2 + 1] = (byte) parity(reg & FEC_POLY[1]);
            state = reg >> 1;
        }
        return out;
    }

    /** Soft-decision Viterbi. LLR convention: positive means bit 1 is likely. */
    private static byte[] fecDecode(double[] llrs, int infoLength) {
        final int states = 64;
        double[] metrics = new double[states];
        for (int i = 0; i < states; i++) metrics[i] = Double.NEGATIVE_INFINITY;
        metrics[0] = 0;
        byte[][] decisions = new byte[infoLength][states];
        for (int step = 0; step < infoLength; step++) {
            double l0 = clamp(step * 2 < llrs.length ? llrs[step * 2] : 0, -30, 30);
            double l1 = clamp(step * 2 + 1 < llrs.length ? llrs[step * 2 + 1] : 0, -30, 30);
            double[] next = new double[states];
            for (int i = 0; i < states; i++) next[i] = Double.NEGATIVE_INFINITY;
            byte[] choice = decisions[step];
            for (int state = 0; state < states; state++) {
                if (metrics[state] == Double.NEGATIVE_INFINITY) continue;
                for (int bit = 0; bit <= 1; bit++) {
                    int reg = (bit << 6) | state;
                    int c0 = parity(reg & FEC_POLY[0]);
                    int c1 = parity(reg & FEC_POLY[1]);
                    double branch = (c0 != 0 ? l0 : -l0) + (c1 != 0 ? l1 : -l1);
                    int target = reg >> 1;
                    double value = metrics[state] + branch;
                    if (value > next[target]) {
                        next[target] = value;
                        choice[target] = (byte) state;
                    }
                }
            }
            metrics = next;
        }
        // Encoder is terminated with six zero bits, so the final state is 0.
        byte[] out = new byte[infoLength];
        int state = 0;
        for (int step = infoLength - 1; step >= 0; step--) {
            int previous = decisions[step][state];
            // The input bit is bit 6 of the register; the target state holds
            // register bits 6..1, so its top bit is the input bit.
            out[step] = (byte) ((state >> 5) & 1);
            state = previous;
        }
        return out;
    }

    private static double clamp(double value, double lo, double hi) {
        return Math.max(lo, Math.min(hi, value));
    }

    // ------------------------------------------------- interleaver/scrambler
    private static int[] interleavePermutation(int length) {
        int cols = DATA_INDEXES.length; // 35
        int rows = (length + cols - 1) / cols;
        int[] perm = new int[rows * cols];
        int pos = 0;
        for (int col = 0; col < cols; col++) {
            for (int row = 0; row < rows; row++) {
                perm[pos++] = row * cols + col;
            }
        }
        return perm;
    }

    private static int scrambleBit(int index) {
        // Deterministic PN sequence. JS: (index + 1) * 2654435761 >>> 0,
        // then Math.imul mixing; Java int overflow is bit-identical.
        // 2654435761 == 0x9E3779B1.
        int x = (index + 1) * 0x9E3779B1;
        x ^= x >>> 13;
        x *= 0x5bd1e995;
        x ^= x >>> 15;
        return x & 1;
    }

    // ------------------------------------------------------------ bit helpers
    private static byte[] bytesToBits(byte[] bytes) {
        byte[] bits = new byte[bytes.length * 8];
        for (int i = 0; i < bytes.length; i++) {
            for (int b = 0; b < 8; b++) {
                bits[i * 8 + b] = (byte) (((bytes[i] & 0xff) >> (7 - b)) & 1);
            }
        }
        return bits;
    }

    private static byte[] bitsToBytes(byte[] bits, int byteLength) {
        byte[] out = new byte[byteLength];
        for (int i = 0; i < byteLength; i++) {
            int value = 0;
            for (int b = 0; b < 8; b++) value = (value << 1) | (bits[i * 8 + b] & 1);
            out[i] = (byte) value;
        }
        return out;
    }

    private static int crc16(byte[] bytes, int offset, int length) {
        int crc = 0xffff;
        for (int i = offset; i < offset + length; i++) {
            crc ^= (bytes[i] & 0xff) << 8;
            for (int k = 0; k < 8; k++) {
                crc = (crc & 0x8000) != 0
                        ? ((crc << 1) ^ 0x1021) & 0xffff
                        : (crc << 1) & 0xffff;
            }
        }
        return crc;
    }

    // ------------------------------------------------------------- modulation
    private static int pilotSymbol(int symbolIndex, int carrierIndex) {
        return ((symbolIndex * 7 + carrierIndex * 3) % 2 != 0) ? -1 : 1;
    }

    private static int preambleBit(int carrierIndex, boolean second) {
        // JS: (carrierIndex + 1) * (second ? 40503 : 2654435761) >>> 0,
        // then x ^= x >> 11 (signed shift on the int32 bit pattern).
        int x = (carrierIndex + 1) * (second ? 40503 : 0x9E3779B1);
        x ^= x >> 11;
        return (x & 1) != 0 ? -1 : 1;
    }

    /** Returns {re, im} with unit average power. */
    private static double[] mapBits(byte[] bits, int offset, int speed) {
        if (speed == 0) return new double[]{bits[offset] != 0 ? 1 : -1, 0};
        if (speed == 1) {
            double s = Math.sqrt(0.5); // Math.SQRT1_2
            return new double[]{(bits[offset] != 0 ? 1 : -1) * s,
                    (bits[offset + 1] != 0 ? 1 : -1) * s};
        }
        return new double[]{qamLevel(bits[offset], bits[offset + 1]),
                qamLevel(bits[offset + 2], bits[offset + 3])};
    }

    private static double qamLevel(byte b0, byte b1) {
        return (b0 != 0 ? (b1 != 0 ? 1 : 3) : (b1 != 0 ? -1 : -3)) / Math.sqrt(10);
    }

    /**
     * One OFDM symbol with cyclic prefix. {@code vre}/{@code vim} hold the
     * carrier values by carrier index; {@code present} marks active carriers.
     */
    private static float[] ofdmSymbol(double[] vre, double[] vim, boolean[] present) {
        double[] re = new double[FFT_SIZE];
        double[] im = new double[FFT_SIZE];
        for (int index = 0; index < CARRIERS.length; index++) {
            if (!present[index]) continue;
            int bin = CARRIERS[index];
            re[bin] = vre[index];
            im[bin] = vim[index];
            // Hermitian mirror keeps the time signal real.
            re[FFT_SIZE - bin] = vre[index];
            im[FFT_SIZE - bin] = -vim[index];
        }
        fft(re, im, true);
        float[] out = new float[SYMBOL_SAMPLES];
        // Scale so a full carrier set has roughly unit peak headroom.
        double scale = FFT_SIZE / Math.sqrt(CARRIERS.length) * 0.55;
        for (int i = 0; i < CP; i++) out[i] = (float) (re[FFT_SIZE - CP + i] * scale);
        for (int i = 0; i < FFT_SIZE; i++) out[CP + i] = (float) (re[i] * scale);
        return out;
    }

    private static float[][] preambleSymbols() {
        double[] vre = new double[CARRIERS.length];
        double[] vim = new double[CARRIERS.length];
        boolean[] present = new boolean[CARRIERS.length];
        for (int index = 0; index < CARRIERS.length; index++) {
            if (CARRIERS[index] % 4 == 0) {
                vre[index] = preambleBit(index, false) * 1.9;
                vim[index] = 0;
                present[index] = true;
            }
        }
        float[] first = ofdmSymbol(vre, vim, present);
        for (int index = 0; index < CARRIERS.length; index++) {
            vre[index] = preambleBit(index, true);
            vim[index] = 0;
            present[index] = true;
        }
        float[] second = ofdmSymbol(vre, vim, present);
        return new float[][]{first, second};
    }

    // Preamble symbols are constant; the JS recomputes them per call with
    // identical values.
    private static final float[][] PREAMBLE = preambleSymbols();

    private static float[][] encodeBlockSymbols(byte[] infoBits, int speed,
                                                int firstSymbolIndex) {
        // Append six zero tail bits, FEC-encode, interleave, scramble, map.
        byte[] withTail = new byte[infoBits.length + 6];
        System.arraycopy(infoBits, 0, withTail, 0, infoBits.length);
        byte[] coded = fecEncode(withTail);
        int bitsPerSymbol = bitsPerSymbol(speed);
        int symbolCount = (coded.length + bitsPerSymbol - 1) / bitsPerSymbol;
        int paddedLength = symbolCount * bitsPerSymbol;
        byte[] padded = new byte[paddedLength];
        System.arraycopy(coded, 0, padded, 0, coded.length);
        int[] perm = interleavePermutation(paddedLength);
        byte[] interleaved = new byte[perm.length];
        for (int i = 0; i < perm.length; i++) {
            int source = perm[i] < paddedLength ? padded[perm[i]] : 0;
            interleaved[i] = (byte) (source ^ scrambleBit(i));
        }
        float[][] symbols = new float[symbolCount][];
        int bitsPerCarrier = BITS_PER_CARRIER[speed];
        for (int s = 0; s < symbolCount; s++) {
            double[] vre = new double[CARRIERS.length];
            double[] vim = new double[CARRIERS.length];
            boolean[] present = new boolean[CARRIERS.length];
            for (int index = 0; index < CARRIERS.length; index++) {
                if (IS_PILOT[index]) {
                    vre[index] = pilotSymbol(firstSymbolIndex + s, index);
                    vim[index] = 0;
                    present[index] = true;
                }
            }
            for (int dataPos = 0; dataPos < DATA_INDEXES.length; dataPos++) {
                int carrierIndex = DATA_INDEXES[dataPos];
                int offset = s * bitsPerSymbol + dataPos * bitsPerCarrier;
                // Interleaved stream may be longer than paddedLength
                // (matrix pad); those positions carry scrambled zeros and
                // are ignored on receive.
                byte[] chunk = new byte[bitsPerCarrier];
                for (int b = 0; b < bitsPerCarrier; b++) {
                    chunk[b] = offset + b < interleaved.length
                            ? interleaved[offset + b] : 0;
                }
                double[] v = mapBits(chunk, 0, speed);
                vre[carrierIndex] = v[0];
                vim[carrierIndex] = v[1];
                present[carrierIndex] = true;
            }
            symbols[s] = ofdmSymbol(vre, vim, present);
        }
        return symbols;
    }

    private static byte[] headerInfoBits(int speed, int payloadLength) {
        byte[] head = new byte[3];
        head[0] = 0x4a;
        head[1] = (byte) (((speed & 3) << 6) | ((payloadLength >> 6) & 0x3f));
        head[2] = (byte) ((payloadLength & 0x3f) << 2);
        int crc = crc16(head, 0, 3);
        byte[] bytes = new byte[5];
        System.arraycopy(head, 0, bytes, 0, 3);
        bytes[3] = (byte) (crc >> 8);
        bytes[4] = (byte) (crc & 0xff);
        return bytesToBits(bytes); // 40 bits
    }

    /**
     * Modulate one packet. Returns samples at 12 kHz including short
     * silence guards. Peak amplitude is normalized to 0.85; the caller
     * applies its own TX level.
     *
     * @param bytes 1..512 packet bytes
     * @param speed 0 Robust BPSK, 1 Normal QPSK, 2 Fast 16-QAM
     */
    public static float[] modulate(byte[] bytes, int speed) {
        if (speed < 0 || speed > 2) {
            throw new IllegalArgumentException("Unknown JungleLink speed.");
        }
        if (bytes == null || bytes.length < 1 || bytes.length > MAX_PACKET_BYTES) {
            throw new IllegalArgumentException(
                    "Packet must be 1.." + MAX_PACKET_BYTES + " bytes.");
        }
        float[][] header = encodeBlockSymbols(headerInfoBits(speed, bytes.length), 0, 0);
        float[][] payload = encodeBlockSymbols(bytesToBits(bytes), speed, header.length);
        int guard = (int) Math.round(SAMPLE_RATE * 0.03);
        int partCount = 2 + header.length + payload.length;
        int total = guard * 2 + partCount * SYMBOL_SAMPLES;
        float[] out = new float[total];
        int pos = guard;
        System.arraycopy(PREAMBLE[0], 0, out, pos, SYMBOL_SAMPLES);
        pos += SYMBOL_SAMPLES;
        System.arraycopy(PREAMBLE[1], 0, out, pos, SYMBOL_SAMPLES);
        pos += SYMBOL_SAMPLES;
        for (float[] part : header) {
            System.arraycopy(part, 0, out, pos, SYMBOL_SAMPLES);
            pos += SYMBOL_SAMPLES;
        }
        for (float[] part : payload) {
            System.arraycopy(part, 0, out, pos, SYMBOL_SAMPLES);
            pos += SYMBOL_SAMPLES;
        }
        // Short raised-cosine edges avoid keying clicks.
        int taper = 36;
        for (int i = 0; i < taper; i++) {
            double gain = 0.5 - 0.5 * Math.cos(Math.PI * i / taper);
            out[guard + i] = (float) (out[guard + i] * gain);
            out[total - guard - 1 - i] = (float) (out[total - guard - 1 - i] * gain);
        }
        // Normalize peak to 0.85 for predictable audio levels.
        double peak = 0;
        for (float sample : out) peak = Math.max(peak, Math.abs(sample));
        if (peak > 0) {
            double gain = 0.85 / peak;
            for (int i = 0; i < out.length; i++) out[i] = (float) (out[i] * gain);
        }
        return out;
    }

    // ----------------------------------------------------------- demodulation
    private static class Sync {
        int start;
        double metric;
    }

    private static Sync schmidlCox(float[] samples) {
        int lag = 64;
        int window = 192;
        int maxStart = samples.length - window - lag - 2;
        if (maxStart < 0) return null;
        // Complex correlation approximated with a 2-sample quadrature shift
        // (quarter period at the 1500 Hz band centre), so the metric
        // survives frequency offset. Running sums keep the scan O(n).
        double[] metrics = new double[maxStart + 1];
        double[] energies = new double[maxStart + 1];
        double pRe = 0;
        double pIm = 0;
        double r = 0;
        for (int m = 0; m < window; m++) {
            pRe += (double) samples[m] * samples[m + lag];
            pIm += (double) samples[m] * samples[m + lag + 2];
            r += (double) samples[m + lag] * samples[m + lag];
        }
        double maxEnergy = 0;
        for (int d = 0; d <= maxStart; d++) {
            if (d > 0) {
                pRe -= (double) samples[d - 1] * samples[d - 1 + lag];
                pRe += (double) samples[d + window - 1] * samples[d + window - 1 + lag];
                pIm -= (double) samples[d - 1] * samples[d - 1 + lag + 2];
                pIm += (double) samples[d + window - 1] * samples[d + window - 1 + lag + 2];
                r -= (double) samples[d - 1 + lag] * samples[d - 1 + lag];
                r += (double) samples[d + window - 1 + lag] * samples[d + window - 1 + lag];
            }
            energies[d] = r;
            if (r > maxEnergy) maxEnergy = r;
            metrics[d] = r > 1e-12
                    ? Math.min(1.2, (pRe * pRe + pIm * pIm) / (r * r)) : 0;
        }
        if (maxEnergy <= 0) return null;
        // First strong, energetic plateau; then refine to its local peak.
        for (int d = 0; d <= maxStart; d++) {
            if (metrics[d] > 0.3 && energies[d] > 0.08 * maxEnergy) {
                int peak = d;
                int limit = Math.min(maxStart, d + 160);
                for (int i = d; i <= limit; i++) {
                    if (metrics[i] > metrics[peak]) peak = i;
                }
                Sync sync = new Sync();
                sync.start = peak;
                sync.metric = metrics[peak];
                return sync;
            }
        }
        return null;
    }

    private static double estimateCfo(float[] samples, int start) {
        // The first preamble symbol repeats every 64 samples. Comparing the
        // 64-point spectra of two consecutive blocks gives the phase advance
        // over 64 samples at the active carriers, hence the frequency
        // offset (unambiguous within +/-93.75 Hz).
        int base = Math.max(0, Math.min(start, samples.length - 192));
        double[][] a = blockSpectrum(samples, base);
        double[][] b = blockSpectrum(samples, base + 64);
        double sumRe = 0;
        double sumIm = 0;
        for (int bin = 3; bin <= 13; bin++) { // carriers 12..52 in 256-FFT bins
            sumRe += a[0][bin] * b[0][bin] + a[1][bin] * b[1][bin];
            sumIm += a[0][bin] * b[1][bin] - a[1][bin] * b[0][bin];
        }
        if (sumRe == 0 && sumIm == 0) return 0;
        double phase = Math.atan2(sumIm, sumRe);
        return phase * SAMPLE_RATE / (2 * Math.PI * 64);
    }

    private static double[][] blockSpectrum(float[] samples, int offset) {
        double[] re = new double[64];
        double[] im = new double[64];
        for (int i = 0; i < 64; i++) {
            re[i] = offset + i < samples.length ? samples[offset + i] : 0;
        }
        fft(re, im, false);
        return new double[][]{re, im};
    }

    private static float[] derotate(float[] samples, double freqHz, int origin) {
        if (freqHz == 0) return samples;
        // Analytic signal via FFT Hilbert transform, then frequency shift.
        int size = 1;
        while (size < samples.length) size <<= 1;
        double[] re = new double[size];
        double[] im = new double[size];
        for (int i = 0; i < samples.length; i++) re[i] = samples[i];
        fft(re, im, false);
        for (int i = 1; i < size / 2; i++) {
            re[i] *= 2;
            im[i] *= 2;
        }
        for (int i = size / 2 + 1; i < size; i++) {
            re[i] = 0;
            im[i] = 0;
        }
        fft(re, im, true);
        float[] out = new float[samples.length];
        double step = 2 * Math.PI * freqHz / SAMPLE_RATE;
        for (int i = 0; i < samples.length; i++) {
            double phase = step * (i - origin);
            out[i] = (float) (re[i] * Math.cos(phase) + im[i] * Math.sin(phase));
        }
        return out;
    }

    private static class Match {
        int pos = -1;
        double value = Double.NEGATIVE_INFINITY;
    }

    private static Match correlateTemplate(float[] samples, float[] template,
                                           int from, int to) {
        Match best = new Match();
        double templateEnergy = 0;
        for (float value : template) templateEnergy += (double) value * value;
        int lo = Math.max(0, from);
        int hi = Math.min(to, samples.length - template.length);
        for (int pos = lo; pos <= hi; pos++) {
            double dot = 0;
            double energy = 0;
            for (int i = 0; i < template.length; i++) {
                dot += (double) samples[pos + i] * template[i];
                energy += (double) samples[pos + i] * samples[pos + i];
            }
            double value = energy > 0
                    ? dot / Math.sqrt(energy * templateEnergy)
                    : Double.NEGATIVE_INFINITY;
            if (value > best.value) {
                best.value = value;
                best.pos = pos;
            }
        }
        return best;
    }

    private static double[][] symbolSpectrum(float[] samples, int start) {
        double[] re = new double[FFT_SIZE];
        double[] im = new double[FFT_SIZE];
        int offset = start + CP;
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = offset + i < samples.length ? samples[offset + i] : 0;
        }
        fft(re, im, false);
        return new double[][]{re, im};
    }

    /** Pilot channel samples, linearly interpolated over carrier index. */
    private static double[][] channelFromPilots(double[][] spectrum, int symbolIndex) {
        double[][] pilotH = new double[CARRIERS.length][2];
        for (int index : PILOT_INDEXES) {
            int bin = CARRIERS[index];
            int pilot = pilotSymbol(symbolIndex, index);
            pilotH[index][0] = spectrum[0][bin] * pilot;
            pilotH[index][1] = spectrum[1][bin] * pilot;
        }
        double[][] channel = new double[CARRIERS.length][2];
        for (int index = 0; index < CARRIERS.length; index++) {
            int lo = PILOT_INDEXES[0];
            int hi = PILOT_INDEXES[PILOT_INDEXES.length - 1];
            for (int p : PILOT_INDEXES) {
                if (p <= index) lo = p;
                if (p >= index) {
                    hi = p;
                    break;
                }
            }
            double lr = pilotH[lo][0], li = pilotH[lo][1];
            double hr = pilotH[hi][0], hiIm = pilotH[hi][1];
            double t = hi == lo ? 0 : (double) (index - lo) / (hi - lo);
            channel[index][0] = lr + (hr - lr) * t;
            channel[index][1] = li + (hiIm - li) * t;
        }
        return channel;
    }

    private static double[] demapLlrs(double re, double im, int speed,
                                      double noiseVar) {
        double scale = 2 / Math.max(noiseVar, 1e-6);
        if (speed == 0) return new double[]{clamp(2 * re * scale, -30, 30)};
        if (speed == 1) {
            double s = Math.sqrt(0.5); // Math.SQRT1_2
            return new double[]{clamp(2 * re * s * scale, -30, 30),
                    clamp(2 * im * s * scale, -30, 30)};
        }
        double[] reLlrs = qamDimensionLlrs(re, scale);
        double[] imLlrs = qamDimensionLlrs(im, scale);
        return new double[]{reLlrs[0], reLlrs[1], imLlrs[0], imLlrs[1]};
    }

    private static final double[] QAM_LEVELS = {
            -3 / Math.sqrt(10), -1 / Math.sqrt(10),
            1 / Math.sqrt(10), 3 / Math.sqrt(10)};
    private static final int[][] QAM_BITS = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};

    private static double[] qamDimensionLlrs(double value, double scale) {
        double[] distances = new double[4];
        for (int i = 0; i < 4; i++) {
            double d = value - QAM_LEVELS[i];
            distances[i] = d * d;
        }
        double[] out = new double[2];
        for (int bitPos = 0; bitPos < 2; bitPos++) {
            double minOne = Double.POSITIVE_INFINITY;
            double minZero = Double.POSITIVE_INFINITY;
            for (int i = 0; i < 4; i++) {
                if (QAM_BITS[i][bitPos] != 0) {
                    minOne = Math.min(minOne, distances[i]);
                } else {
                    minZero = Math.min(minZero, distances[i]);
                }
            }
            out[bitPos] = clamp((minZero - minOne) * scale / 2, -30, 30);
        }
        return out;
    }

    private static double[] nearestSymbol(double re, double im, int speed) {
        if (speed == 0) return new double[]{re >= 0 ? 1 : -1, 0};
        if (speed == 1) {
            double s = Math.sqrt(0.5);
            return new double[]{(re >= 0 ? 1 : -1) * s, (im >= 0 ? 1 : -1) * s};
        }
        return new double[]{nearestLevel(re), nearestLevel(im)};
    }

    private static double nearestLevel(double value) {
        double best = QAM_LEVELS[0];
        for (double level : QAM_LEVELS) {
            if (Math.abs(level - value) < Math.abs(best - value)) best = level;
        }
        return best;
    }

    private static class BlockResult {
        byte[] infoBits;
        double snrDb = Double.NaN;
    }

    private static BlockResult decodeBlock(float[] samples, int startSymbolPos,
                                           int symbolCount, int speed,
                                           int infoBitLength, int firstSymbolIndex,
                                           double noiseVarHint) {
        int bitsPerSymbol = bitsPerSymbol(speed);
        int paddedLength = symbolCount * bitsPerSymbol;
        int[] perm = interleavePermutation(paddedLength);
        double[] interleavedLlrs = new double[perm.length];
        double noiseAccum = 0;
        int noiseCount = 0;
        double signalAccum = 0;
        for (int s = 0; s < symbolCount; s++) {
            int pos = startSymbolPos + s * SYMBOL_SAMPLES;
            double[][] spectrum = symbolSpectrum(samples, pos);
            double[][] channel = channelFromPilots(spectrum, firstSymbolIndex + s);
            // Noise variance hint from the previous symbol's constellation
            // error; the first symbol uses a neutral value. LLR scaling only
            // needs to be approximately right for the Viterbi decoder.
            double noiseVar = noiseVarHint != 0 ? noiseVarHint : 0.1;
            for (int dataPos = 0; dataPos < DATA_INDEXES.length; dataPos++) {
                int carrierIndex = DATA_INDEXES[dataPos];
                int bin = CARRIERS[carrierIndex];
                double hr = channel[carrierIndex][0];
                double hi = channel[carrierIndex][1];
                double denom = hr * hr + hi * hi;
                if (denom == 0) denom = 1e-12;
                double eqRe = (spectrum[0][bin] * hr + spectrum[1][bin] * hi) / denom;
                double eqIm = (spectrum[1][bin] * hr - spectrum[0][bin] * hi) / denom;
                // Per-carrier noise after equalization.
                double eqNoise = noiseVar;
                double[] near = nearestSymbol(eqRe, eqIm, speed);
                double dRe = eqRe - near[0];
                double dIm = eqIm - near[1];
                noiseAccum += dRe * dRe + dIm * dIm;
                signalAccum += 1;
                noiseCount++;
                double[] llrs = demapLlrs(eqRe, eqIm, speed, eqNoise);
                int offset = s * bitsPerSymbol + dataPos * llrs.length;
                for (int b = 0; b < llrs.length; b++) {
                    interleavedLlrs[offset + b] = llrs[b];
                }
            }
        }
        // Descramble (sign flip) and deinterleave.
        double[] codedLlrs = new double[paddedLength];
        for (int i = 0; i < perm.length; i++) {
            if (perm[i] < paddedLength) {
                codedLlrs[perm[i]] = interleavedLlrs[i] * (scrambleBit(i) != 0 ? -1 : 1);
            }
        }
        BlockResult result = new BlockResult();
        byte[] decoded = fecDecode(codedLlrs, infoBitLength + 6);
        result.infoBits = new byte[infoBitLength];
        System.arraycopy(decoded, 0, result.infoBits, 0, infoBitLength);
        result.snrDb = noiseCount != 0
                ? Math.min(40, 10 * Math.log10((signalAccum / noiseCount) /
                        Math.max(noiseAccum / noiseCount, 1e-12)))
                : Double.NaN;
        return result;
    }

    /**
     * Demodulate the first complete packet in a sample buffer.
     * Returns null when no packet is found or the header check fails.
     * When a valid header is found but the packet is not fully buffered
     * yet, returns a result with {@code incomplete=true} and
     * {@code neededSamples} set (same contract as the JS).
     */
    public static Result demodulate(float[] samples) {
        if (samples == null || samples.length < SYMBOL_SAMPLES * 6) return null;
        Sync coarse = schmidlCox(samples);
        if (coarse != null) {
            Result primary = demodulateCoarse(samples, coarse);
            if (primary != null) return primary;
        }
        // Fallback sync on the known second preamble symbol. The
        // Schmidl-Cox path needs the repeated-carrier first preamble
        // symbol intact; an automatic ACK (Monkey Talkie / Studio
        // answering at once) can lose its first ~50 ms to radio
        // turnaround and squelch opening while the operator is still
        // releasing PTT, which killed exactly those short packets
        // while manually started chat arrived fine (field report
        // 2026-12-24). The second preamble symbol is a known 320
        // samples, so a normalized template scan finds the packet
        // even with the first symbol clipped away.
        return demodulateTemplateScan(samples);
    }

    private static Result demodulateCoarse(float[] samples, Sync coarse) {
        float[] p2Template = PREAMBLE[1];
        // Normalize template scale to the received packet scale is
        // unnecessary: correlation below is normalized.
        Result best = null;
        double estimated = estimateCfo(samples, coarse.start);
        double[] candidates = Math.abs(estimated) > 3
                ? new double[]{estimated, 0} : new double[]{0, estimated};
        for (double cfo : candidates) {
            float[] corrected = derotate(samples, cfo, coarse.start);
            int searchFrom = coarse.start + SYMBOL_SAMPLES - 192;
            int searchTo = coarse.start + SYMBOL_SAMPLES + 192;
            Match match = correlateTemplate(corrected, p2Template, searchFrom, searchTo);
            if (match.pos < 0) continue;
            Result result = decodeAtPreamble2(corrected, match.pos, cfo, match.value);
            if (result == null) continue;
            if (result.incomplete) return result;
            if (best == null || result.syncQuality > best.syncQuality) best = result;
            if (best != null) break;
        }
        return best;
    }

    /**
     * Decode with the second preamble symbol at {@code preamble2Pos}
     * in {@code corrected}. Returns null when the header check fails,
     * an incomplete result when the payload is not fully buffered.
     */
    private static Result decodeAtPreamble2(float[] corrected, int preamble2Pos,
                                            double cfo, double syncQuality) {
        int packetStart = preamble2Pos - SYMBOL_SAMPLES;
        int headerStart = preamble2Pos + SYMBOL_SAMPLES;
        if (headerStart + 3 * SYMBOL_SAMPLES > corrected.length) return null;
        BlockResult header = decodeBlock(corrected, headerStart, 3, 0, 40, 0, 0);
        byte[] headerBytes = bitsToBytes(header.infoBits, 5);
        if ((headerBytes[0] & 0xff) != 0x4a) return null;
        int speed = (headerBytes[1] & 0xff) >> 6;
        int length = (((headerBytes[1] & 0xff) & 0x3f) << 6)
                | ((headerBytes[2] & 0xff) >> 2);
        int crc = ((headerBytes[3] & 0xff) << 8) | (headerBytes[4] & 0xff);
        if (speed > 2 || length < 1 || length > MAX_PACKET_BYTES) return null;
        if (crc16(headerBytes, 0, 3) != crc) return null;
        int payloadSymbols = ((length * 8 + 6) * 2 + bitsPerSymbol(speed) - 1)
                / bitsPerSymbol(speed);
        int payloadStart = headerStart + 3 * SYMBOL_SAMPLES;
        int endSample = payloadStart + payloadSymbols * SYMBOL_SAMPLES;
        if (endSample > corrected.length) {
            Result incomplete = new Result();
            incomplete.incomplete = true;
            incomplete.neededSamples = endSample;
            // The first preamble symbol may be clipped away, so the
            // packet can start before the buffer; never negative.
            incomplete.startSample = Math.max(0, packetStart);
            return incomplete;
        }
        BlockResult payload = decodeBlock(
                corrected, payloadStart, payloadSymbols, speed, length * 8, 3, 0);
        Result result = new Result();
        result.bytes = bitsToBytes(payload.infoBits, length);
        result.speed = speed;
        result.snrDb = payload.snrDb;
        result.freqOffsetHz = cfo;
        result.startSample = Math.max(0, packetStart);
        result.endSample = endSample;
        result.syncQuality = syncQuality;
        return result;
    }

    /**
     * Template-scan fallback: normalized correlation with the known
     * second preamble symbol over the whole buffer (coarse step,
     * then refine), trying the strongest well-separated peaks.
     * Only runs when the Schmidl-Cox path found no valid header,
     * so the common case costs nothing extra. A peak still has to
     * pass the header CRC16 (and the frame CRC32 downstream), so
     * noise alone does not produce packets.
     */
    private static Result demodulateTemplateScan(float[] samples) {
        float[] template = PREAMBLE[1];
        double templateEnergy = 0;
        for (float value : template) templateEnergy += (double) value * value;
        int lastPos = samples.length - SYMBOL_SAMPLES;
        if (lastPos < 0) return null;
        // Prefix energies make the normalization O(1) per position.
        double[] energyPrefix = new double[samples.length + 1];
        for (int i = 0; i < samples.length; i++) {
            energyPrefix[i + 1] = energyPrefix[i]
                    + (double) samples[i] * samples[i];
        }
        if (energyPrefix[samples.length] <= 1e-12) return null;
        // Strongest peaks at a coarse step; the cyclic prefix gives
        // ~64 samples of timing tolerance and the refine pass below
        // finds the exact peak, so a step of 4 cannot skip it.
        final int step = 4;
        final int maxPeaks = 6;
        int[] peakPos = new int[maxPeaks];
        double[] peakVal = new double[maxPeaks];
        for (int pos = 0; pos <= lastPos; pos += step) {
            double energy = energyPrefix[pos + SYMBOL_SAMPLES]
                    - energyPrefix[pos];
            if (energy <= 1e-12) continue;
            double dot = 0;
            for (int i = 0; i < SYMBOL_SAMPLES; i++) {
                dot += (double) samples[pos + i] * template[i];
            }
            double value = dot / Math.sqrt(energy * templateEnergy);
            if (value < 0.45) continue;
            // Keep the best peaks, at least one symbol apart: a
            // neighbour of a kept peak only replaces that peak, a
            // new peak only replaces the weakest kept one.
            int weakest = 0;
            boolean neighbour = false;
            for (int k = 0; k < maxPeaks; k++) {
                if (peakVal[k] < peakVal[weakest]) weakest = k;
                if (peakVal[k] > 0
                        && Math.abs(peakPos[k] - pos) < SYMBOL_SAMPLES) {
                    if (value > peakVal[k]) {
                        peakPos[k] = pos;
                        peakVal[k] = value;
                    }
                    neighbour = true;
                    break;
                }
            }
            if (!neighbour && value > peakVal[weakest]) {
                peakPos[weakest] = pos;
                peakVal[weakest] = value;
            }
        }
        // Try peaks strongest first.
        for (int tried = 0; tried < maxPeaks; tried++) {
            int best = -1;
            for (int k = 0; k < maxPeaks; k++) {
                if (peakVal[k] > 0
                        && (best < 0 || peakVal[k] > peakVal[best])) best = k;
            }
            if (best < 0) return null;
            int pos = peakPos[best];
            peakVal[best] = 0;
            Match match = correlateTemplate(samples, template,
                    pos - step, pos + step);
            if (match.pos < 0) continue;
            Result result = decodeAtPreamble2(samples, match.pos, 0, match.value);
            if (result != null) return result;
            // Frequency offset can defeat the raw template decode;
            // estimate it from the first preamble symbol position
            // (clipped or not, the estimate degrades to ~0) and retry.
            double estimated = estimateCfo(samples,
                    Math.max(0, match.pos - SYMBOL_SAMPLES));
            if (Math.abs(estimated) > 3) {
                float[] corrected = derotate(samples, estimated,
                        Math.max(0, match.pos - SYMBOL_SAMPLES));
                Match retry = correlateTemplate(corrected, template,
                        match.pos - 64, match.pos + 64);
                if (retry.pos >= 0) {
                    result = decodeAtPreamble2(corrected, retry.pos,
                            estimated, retry.value);
                    if (result != null) return result;
                }
            }
        }
        return null;
    }

    /**
     * Streaming decoder: push 12 kHz mono samples, receive decoded packets
     * through the listener. Buffer is bounded; old audio without a packet
     * is discarded. Same scan/trim policy as the JS
     * {@code JungleLinkStreamDecoder} (24 s maximum buffer).
     */
    public static class StreamDecoder {
        public interface Listener {
            void onPacket(Result result);
        }

        private final Listener listener;
        private final int maxSamples;
        private float[] buffer = new float[0];
        /** Packets delivered so far. */
        public int packets;
        /** Samples discarded without producing a packet. */
        public long droppedSamples;

        public StreamDecoder(Listener listener) {
            this(listener, 24);
        }

        public StreamDecoder(Listener listener, int maxSeconds) {
            this.listener = listener;
            this.maxSamples = SAMPLE_RATE * maxSeconds;
        }

        public void reset() {
            buffer = new float[0];
        }

        public void push(float[] samples) {
            if (samples == null || samples.length == 0) return;
            float[] merged = new float[buffer.length + samples.length];
            System.arraycopy(buffer, 0, merged, 0, buffer.length);
            System.arraycopy(samples, 0, merged, buffer.length, samples.length);
            buffer = merged;
            if (buffer.length > maxSamples) {
                int drop = buffer.length - maxSamples;
                buffer = slice(buffer, drop, buffer.length);
                droppedSamples += drop;
            }
            // Only scan when at least ~0.4 s is available.
            while (buffer.length >= SAMPLE_RATE * 0.4) {
                Result result = demodulate(buffer);
                if (result == null) {
                    // Keep the last 0.3 s in case a preamble straddles
                    // the boundary.
                    int keep = (int) Math.round(SAMPLE_RATE * 0.3);
                    if (buffer.length <= keep) break;
                    droppedSamples += buffer.length - keep;
                    buffer = slice(buffer, buffer.length - keep, buffer.length);
                    break;
                }
                if (result.incomplete) {
                    if (result.startSample > 0) {
                        buffer = slice(buffer, result.startSample, buffer.length);
                    }
                    break;
                }
                packets++;
                if (listener != null) listener.onPacket(result);
                buffer = slice(buffer, result.endSample, buffer.length);
            }
        }

        private static float[] slice(float[] src, int from, int to) {
            float[] out = new float[Math.max(0, to - from)];
            if (out.length > 0) System.arraycopy(src, from, out, 0, out.length);
            return out;
        }
    }
}
