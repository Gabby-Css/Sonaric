package app.sonaric.dsp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

public class DspTest {
    private static final int SR = 48000;

    private static double rms(float[] x, int from, int to) {
        double s = 0;
        for (int i = from; i < to; i++) {
            s += (double) x[i] * x[i];
        }
        return Math.sqrt(s / Math.max(1, to - from));
    }

    private static double db(double r) {
        return 20.0 * Math.log10(Math.max(r, 1e-9));
    }

    private static float[] noise(int n, double sigma, long seed) {
        Random r = new Random(seed);
        float[] x = new float[n];
        for (int i = 0; i < n; i++) {
            x[i] = (float) (r.nextGaussian() * sigma);
        }
        return x;
    }

    /** Harmonic, gliding-pitch, syllable-modulated signal (stand-in for speech) at about -20 dBFS RMS. */
    private static float[] speechBurst(int n, double amp) {
        float[] x = new float[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double f0 = 140 + 25 * Math.sin(2 * Math.PI * 0.9 * t);
            phase += 2 * Math.PI * f0 / SR;
            double v = 0;
            for (int h = 1; h * f0 < 3500; h++) {
                v += Math.sin(h * phase) / h;
            }
            double env = 0.5 * (1 - Math.cos(2 * Math.PI * 4.0 * t));
            x[i] = (float) (v * env);
        }
        double r = rms(x, 0, n);
        for (int i = 0; i < n; i++) {
            x[i] = (float) (x[i] / r * amp);
        }
        return x;
    }

    private static float[] run(DspChain chain, float[] in, int chunk) {
        float[] out = new float[in.length + 4096];
        float[] buf = new float[chunk + DspChain.extraCapacity()];
        float[] tail = new float[DspChain.flushCapacity()];
        float[] piece = new float[chunk];
        int produced = 0;
        for (int pos = 0; pos < in.length; pos += chunk) {
            int n = Math.min(chunk, in.length - pos);
            System.arraycopy(in, pos, piece, 0, n);
            int m = chain.process(piece, n, buf);
            System.arraycopy(buf, 0, out, produced, m);
            produced += m;
        }
        int m = chain.flush(tail);
        System.arraycopy(tail, 0, out, produced, m);
        produced += m;
        float[] exact = new float[produced];
        System.arraycopy(out, 0, exact, 0, produced);
        return exact;
    }

    private static DspChain.Config cfg(float strength) {
        DspChain.Config c = new DspChain.Config();
        c.sampleRate = SR;
        c.noiseStrength = strength;
        c.highPassHz = 0;
        c.limiter = false;
        return c;
    }

    @Test
    public void fftRoundTripRestoresSignal() {
        Fft fft = new Fft(512);
        Random r = new Random(7);
        float[] re = new float[512];
        float[] im = new float[512];
        float[] ref = new float[512];
        for (int i = 0; i < 512; i++) {
            re[i] = (float) r.nextGaussian();
            ref[i] = re[i];
        }
        fft.forward(re, im);
        fft.inverse(re, im);
        for (int i = 0; i < 512; i++) {
            assertEquals(ref[i], re[i], 1e-4);
            assertEquals(0.0, im[i], 1e-4);
        }
    }

    @Test
    public void fftFindsSineBin() {
        Fft fft = new Fft(512);
        float[] re = new float[512];
        float[] im = new float[512];
        for (int i = 0; i < 512; i++) {
            re[i] = (float) Math.sin(2 * Math.PI * 16 * i / 512.0);
        }
        fft.forward(re, im);
        int best = 0;
        double bestMag = 0;
        for (int k = 0; k < 256; k++) {
            double m = Math.hypot(re[k], im[k]);
            if (m > bestMag) {
                bestMag = m;
                best = k;
            }
        }
        assertEquals(16, best);
    }

    @Test
    public void highPassBlocksDcAndKeepsVoiceBand() {
        HighPass hp = new HighPass(SR, 90f);
        float last = 0;
        for (int i = 0; i < SR; i++) {
            last = hp.process(0.5f);
        }
        assertTrue("DC must vanish", Math.abs(last) < 0.005f);

        HighPass hp2 = new HighPass(SR, 90f);
        float[] y = new float[SR];
        for (int i = 0; i < SR; i++) {
            y[i] = hp2.process((float) Math.sin(2 * Math.PI * 1000 * i / SR));
        }
        double gain = rms(y, SR / 2, SR) / (1.0 / Math.sqrt(2));
        assertTrue("1 kHz must pass, gain=" + gain, gain > 0.97 && gain < 1.03);
    }

    @Test
    public void denoiserCutsStationaryNoise() {
        float[] in = noise(SR * 6, 0.02, 1);
        float[] out = run(new DspChain(cfg(0.8f)), in, 1024);
        double before = db(rms(in, SR * 3, SR * 6));
        double after = db(rms(out, SR * 3, SR * 6));
        assertTrue("noise cut " + (before - after) + " dB", before - after >= 12.0);
    }

    @Test
    public void denoiserKeepsSpeechAndCleansPauses() {
        int n = SR * 8;
        float[] clean = new float[n];
        // speech from 2.0-3.5 s and 5.0-6.5 s, pauses elsewhere
        float[] burst = speechBurst(SR * 3 / 2, 0.10);
        System.arraycopy(burst, 0, clean, SR * 2, burst.length);
        System.arraycopy(burst, 0, clean, SR * 5, burst.length);
        float[] nz = noise(n, 0.015, 2);
        float[] mixed = new float[n];
        for (int i = 0; i < n; i++) {
            mixed[i] = clean[i] + nz[i];
        }
        float[] out = run(new DspChain(cfg(0.7f)), mixed, 960);
        assertEquals(n, out.length);

        double pauseBefore = db(rms(mixed, (int) (SR * 7.0), (int) (SR * 7.9)));
        double pauseAfter = db(rms(out, (int) (SR * 7.0), (int) (SR * 7.9)));
        assertTrue("pause cut " + (pauseBefore - pauseAfter), pauseBefore - pauseAfter >= 10.0);

        double speechClean = db(rms(clean, SR * 5, (int) (SR * 6.5)));
        double speechOut = db(rms(out, SR * 5, (int) (SR * 6.5)));
        assertTrue("speech level change " + (speechOut - speechClean), Math.abs(speechOut - speechClean) < 2.5);

        double num = 0, da = 0, dbb = 0;
        for (int i = SR * 5; i < (int) (SR * 6.5); i++) {
            num += (double) clean[i] * out[i];
            da += (double) clean[i] * clean[i];
            dbb += (double) out[i] * out[i];
        }
        double corr = num / Math.sqrt(da * dbb);
        assertTrue("speech correlation " + corr, corr > 0.93);
    }

    @Test
    public void outputLengthEqualsInputLength() {
        Random r = new Random(3);
        for (int trial = 0; trial < 6; trial++) {
            int n = 1000 + r.nextInt(50000);
            float[] in = noise(n, 0.1, trial);
            float[] out = run(new DspChain(cfg(0.5f)), in, 1 + r.nextInt(3000));
            assertEquals(n, out.length);
        }
        assertEquals(0, run(new DspChain(cfg(0.5f)), new float[0], 512).length);
    }

    @Test
    public void bypassChainIsTransparent() {
        float[] in = noise(5000, 0.1, 5);
        DspChain.Config c = cfg(0f);
        c.limiter = false;
        float[] out = run(new DspChain(c), in, 700);
        assertEquals(in.length, out.length);
        for (int i = 0; i < in.length; i++) {
            assertEquals(in[i], out[i], 1e-6);
        }
    }

    @Test
    public void limiterNeverClips() {
        DspChain.Config c = cfg(0f);
        c.limiter = true;
        c.gainDb = 24f;
        float[] in = noise(SR * 2, 0.3, 4);
        float[] out = run(new DspChain(c), in, 1024);
        float peak = 0;
        for (float v : out) {
            peak = Math.max(peak, Math.abs(v));
        }
        assertTrue("peak " + peak, peak <= 0.9991f);
    }

    @Test
    public void levelerLiftsQuietSignal() {
        int n = SR * 8;
        float[] in = new float[n];
        for (int i = 0; i < n; i++) {
            in[i] = (float) (0.02 * Math.sin(2 * Math.PI * 300 * i / SR));
        }
        DspChain.Config c = cfg(0f);
        c.leveler = true;
        float[] out = run(new DspChain(c), in, 1024);
        double lift = db(rms(out, SR * 6, SR * 8)) - db(rms(in, SR * 6, SR * 8));
        assertTrue("lift " + lift, lift > 10.0);
    }

    @Test
    public void silenceStaysSilent() {
        float[] in = new float[SR * 2];
        float[] out = run(new DspChain(cfg(1f)), in, 1000);
        assertTrue(rms(out, 0, out.length) < 1e-6);
    }
}
