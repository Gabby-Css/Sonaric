package app.sonaric.dsp;

/** Instant-attack peak limiter with smooth release. Guarantees |output| &lt;= 0.999 so recordings never clip. */
public final class Limiter {
    private static final float THRESHOLD = 0.944f; // about -0.5 dBFS
    private static final float HARD = 0.999f;

    private final float releaseCoef;
    private float gain = 1f;

    public Limiter(int sampleRate) {
        releaseCoef = (float) (1.0 - Math.exp(-1.0 / (0.12 * sampleRate)));
    }

    public float process(float x) {
        float y = x * gain;
        float a = Math.abs(y);
        if (a > THRESHOLD) {
            gain *= THRESHOLD / a;
            y = x * gain;
        } else {
            gain += (1f - gain) * releaseCoef;
        }
        if (y > HARD) {
            y = HARD;
        } else if (y < -HARD) {
            y = -HARD;
        }
        return y;
    }
}
