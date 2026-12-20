package app.sonaric.dsp;

/**
 * Streaming background-noise remover.
 *
 * <p>STFT (512 window, 256 hop, sqrt-Hann, 50% overlap-add). Noise floor per frequency bin is tracked
 * continuously with minimum statistics, so it adapts to fans, hiss, traffic, hum and room tone without a
 * calibration step. Gains come from a decision-directed Wiener filter (low "musical noise"), shaped by a
 * strength control, smoothed over time and frequency.
 *
 * <p>Output sample count always equals input sample count once {@link #flush} has been called; the first
 * {@link #HOP} samples of latency are absorbed internally.
 */
public final class SpectralDenoiser {
    public static final int FRAME = 512;
    public static final int HOP = 256;
    private static final int BINS = FRAME / 2 + 1;

    private static final int SUB_WINDOWS = 8;
    private static final float PSD_SMOOTH = 0.80f;
    private static final float DD_BETA = 0.95f;
    private static final float XI_MIN = 0.003f;
    private static final float GAIN_ATTACK = 0.80f;
    private static final float GAIN_RELEASE = 0.35f;
    static final float NOISE_BIAS = 2.6f;
    /** DC and Nyquist bins are real-valued (1 degree of freedom), so their minimum tracks lower: correct harder. */
    private static final float EDGE_BIAS = 2.4f;

    private final Fft fft = new Fft(FRAME);
    private final float[] window = new float[FRAME];
    private final float[] inBuf = new float[FRAME];
    private final float[] outAcc = new float[FRAME];
    private final float[] pending = new float[HOP];
    private final float[] re = new float[FRAME];
    private final float[] im = new float[FRAME];

    private final float[] power = new float[BINS];
    private final float[] smoothP = new float[BINS];
    private final float[] noise = new float[BINS];
    private final float[] prevClean = new float[BINS];
    private final float[] gainPrev = new float[BINS];
    private final float[] gain = new float[BINS];
    private final float[] gainSmooth = new float[BINS];
    private final float[] curMin = new float[BINS];
    private final float[][] subMins = new float[SUB_WINDOWS][BINS];

    private final int subLen;
    private int subIdx;
    private int subCount;
    private int frameInSub;
    private boolean first = true;

    private int pendingCount;
    private int skip = HOP;
    private long totalIn;
    private long emitted;

    private volatile float strength;
    private float floorGain;
    private float exponent;
    private float overSub;

    public SpectralDenoiser(int sampleRate, float strength) {
        for (int i = 0; i < FRAME; i++) {
            window[i] = (float) Math.sin(Math.PI * (i + 0.5) / FRAME);
        }
        subLen = Math.max(8, Math.round(0.25f * sampleRate / HOP));
        java.util.Arrays.fill(gainPrev, 1f);
        setStrength(strength);
    }

    /** 0 = barely touches the signal, 1 = maximum removal. */
    public void setStrength(float s) {
        float v = Math.max(0f, Math.min(1f, s));
        strength = v;
        floorGain = (float) Math.pow(10.0, -(6.0 + 24.0 * v) / 20.0);
        exponent = 1f + 1.5f * v;
        overSub = 1f + 0.6f * v;
    }

    /** Push samples; returns number of output samples written to {@code out} (capacity: n + HOP). */
    public int process(float[] in, int inOff, int n, float[] out, int outOff) {
        int produced = 0;
        for (int i = 0; i < n; i++) {
            pending[pendingCount++] = in[inOff + i];
            totalIn++;
            if (pendingCount == HOP) {
                pendingCount = 0;
                produced += runFrame(out, outOff + produced);
            }
        }
        return produced;
    }

    /** Emits the tail. {@code out} must hold at least 2 * HOP samples. */
    public int flush(float[] out, int outOff) {
        int produced = 0;
        int guard = 0;
        while (emitted < totalIn && guard++ < 4) {
            for (int i = pendingCount; i < HOP; i++) {
                pending[i] = 0f;
            }
            pendingCount = 0;
            produced += runFrame(out, outOff + produced);
        }
        return produced;
    }

    private int runFrame(float[] out, int outOff) {
        System.arraycopy(inBuf, HOP, inBuf, 0, FRAME - HOP);
        System.arraycopy(pending, 0, inBuf, FRAME - HOP, HOP);

        for (int i = 0; i < FRAME; i++) {
            re[i] = inBuf[i] * window[i];
            im[i] = 0f;
        }
        fft.forward(re, im);

        for (int k = 0; k < BINS; k++) {
            power[k] = re[k] * re[k] + im[k] * im[k] + 1e-12f;
        }
        trackNoise();
        computeGains();

        re[0] *= gainSmooth[0];
        im[0] *= gainSmooth[0];
        re[FRAME / 2] *= gainSmooth[FRAME / 2];
        im[FRAME / 2] *= gainSmooth[FRAME / 2];
        for (int k = 1; k < FRAME / 2; k++) {
            float g = gainSmooth[k];
            re[k] *= g;
            im[k] *= g;
            re[FRAME - k] *= g;
            im[FRAME - k] *= g;
        }
        fft.inverse(re, im);

        for (int i = 0; i < FRAME; i++) {
            outAcc[i] += re[i] * window[i];
        }

        int start = 0;
        if (skip > 0) {
            start = Math.min(skip, HOP);
            skip -= start;
        }
        long room = totalIn - emitted;
        int count = (int) Math.min((long) (HOP - start), room);
        if (count < 0) {
            count = 0;
        }
        System.arraycopy(outAcc, start, out, outOff, count);
        emitted += count;

        System.arraycopy(outAcc, HOP, outAcc, 0, FRAME - HOP);
        java.util.Arrays.fill(outAcc, FRAME - HOP, FRAME, 0f);
        return count;
    }

    private void trackNoise() {
        if (first) {
            for (int k = 0; k < BINS; k++) {
                smoothP[k] = power[k];
                curMin[k] = power[k];
            }
            first = false;
        } else {
            for (int k = 0; k < BINS; k++) {
                smoothP[k] = PSD_SMOOTH * smoothP[k] + (1f - PSD_SMOOTH) * power[k];
                if (smoothP[k] < curMin[k]) {
                    curMin[k] = smoothP[k];
                }
            }
        }
        frameInSub++;
        if (frameInSub >= subLen) {
            System.arraycopy(curMin, 0, subMins[subIdx], 0, BINS);
            subIdx = (subIdx + 1) % SUB_WINDOWS;
            if (subCount < SUB_WINDOWS) {
                subCount++;
            }
            System.arraycopy(smoothP, 0, curMin, 0, BINS);
            frameInSub = 0;
        }
        for (int k = 0; k < BINS; k++) {
            float m = curMin[k];
            for (int j = 0; j < subCount; j++) {
                float v = subMins[j][k];
                if (v < m) {
                    m = v;
                }
            }
            noise[k] = m * NOISE_BIAS;
        }
        noise[0] *= EDGE_BIAS;
        noise[BINS - 1] *= EDGE_BIAS;
    }

    private void computeGains() {
        for (int k = 0; k < BINS; k++) {
            float nz = noise[k] * overSub;
            float p = power[k];
            float gamma = p / nz;
            float xi = DD_BETA * (prevClean[k] / nz) + (1f - DD_BETA) * Math.max(gamma - 1f, 0f);
            if (xi < XI_MIN) {
                xi = XI_MIN;
            }
            float g = xi / (1f + xi);
            g = (float) Math.exp(exponent * Math.log(g));
            if (g < floorGain) {
                g = floorGain;
            }
            float prev = gainPrev[k];
            g = g > prev ? prev + GAIN_ATTACK * (g - prev) : prev + GAIN_RELEASE * (g - prev);
            gainPrev[k] = g;
            gain[k] = g;
        }
        gainSmooth[0] = gain[0];
        gainSmooth[BINS - 1] = gain[BINS - 1];
        for (int k = 1; k < BINS - 1; k++) {
            gainSmooth[k] = 0.2f * gain[k - 1] + 0.6f * gain[k] + 0.2f * gain[k + 1];
        }
        for (int k = 0; k < BINS; k++) {
            prevClean[k] = gainSmooth[k] * gainSmooth[k] * power[k];
        }
    }
}
