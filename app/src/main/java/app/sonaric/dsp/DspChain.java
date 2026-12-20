package app.sonaric.dsp;

/**
 * Mono recording chain: input gain -> rumble filter -> background-noise removal -> voice leveler -> limiter.
 * Works on float samples in [-1, 1]. One instance per recording / per file.
 */
public final class DspChain {
    public static final class Config {
        public int sampleRate = 48000;
        public float gainDb = 0f;
        /** 0 disables the filter. */
        public float highPassHz = 0f;
        /** 0 disables noise removal. */
        public float noiseStrength = 0f;
        public boolean leveler = false;
        public boolean limiter = true;
    }

    private final float gain;
    private final HighPass highPass;
    private final SpectralDenoiser denoiser;
    private final VoiceLeveler leveler;
    private final Limiter limiter;
    private float[] tmp = new float[4096];

    public DspChain(Config c) {
        gain = (float) Math.pow(10.0, c.gainDb / 20.0);
        highPass = c.highPassHz > 1f ? new HighPass(c.sampleRate, c.highPassHz) : null;
        denoiser = c.noiseStrength > 0.001f ? new SpectralDenoiser(c.sampleRate, c.noiseStrength) : null;
        leveler = c.leveler ? new VoiceLeveler(c.sampleRate) : null;
        limiter = c.limiter ? new Limiter(c.sampleRate) : null;
    }

    /** Output capacity needed for {@link #process}: n + this. */
    public static int extraCapacity() {
        return SpectralDenoiser.HOP;
    }

    /** Output capacity needed for {@link #flush}. */
    public static int flushCapacity() {
        return 2 * SpectralDenoiser.HOP;
    }

    /** Returns samples written to {@code out}. {@code out} needs room for n + extraCapacity(). */
    public int process(float[] in, int n, float[] out) {
        if (tmp.length < n) {
            tmp = new float[n];
        }
        for (int i = 0; i < n; i++) {
            float x = in[i] * gain;
            if (highPass != null) {
                x = highPass.process(x);
            }
            tmp[i] = x;
        }
        int m;
        if (denoiser != null) {
            m = denoiser.process(tmp, 0, n, out, 0);
        } else {
            System.arraycopy(tmp, 0, out, 0, n);
            m = n;
        }
        post(out, m);
        return m;
    }

    /** Emits remaining samples. {@code out} needs room for flushCapacity(). */
    public int flush(float[] out) {
        int m = denoiser != null ? denoiser.flush(out, 0) : 0;
        post(out, m);
        return m;
    }

    private void post(float[] out, int m) {
        for (int i = 0; i < m; i++) {
            float x = out[i];
            if (leveler != null) {
                x = leveler.process(x);
            }
            if (limiter != null) {
                x = limiter.process(x);
            } else if (x > 1f) {
                x = 1f;
            } else if (x < -1f) {
                x = -1f;
            }
            out[i] = x;
        }
    }
}
