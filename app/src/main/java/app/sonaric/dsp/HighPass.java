package app.sonaric.dsp;

/** 2nd-order Butterworth high-pass (RBJ biquad), double precision state. Removes rumble, handling noise, DC. */
public final class HighPass {
    private final double b0, b1, b2, a1, a2;
    private double z1, z2;

    public HighPass(int sampleRate, float cutoffHz) {
        double w0 = 2.0 * Math.PI * cutoffHz / sampleRate;
        double cosw = Math.cos(w0);
        double alpha = Math.sin(w0) / (2.0 * 0.70710678118);
        double a0 = 1.0 + alpha;
        b0 = ((1.0 + cosw) / 2.0) / a0;
        b1 = -(1.0 + cosw) / a0;
        b2 = b0;
        a1 = (-2.0 * cosw) / a0;
        a2 = (1.0 - alpha) / a0;
    }

    public float process(float x) {
        double y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return (float) y;
    }
}
