package app.sonaric.dsp;

/**
 * Slow automatic gain control for speech: lifts quiet talkers toward a target loudness, pulls down loud
 * ones, and holds its gain during silence so room noise is never pumped up.
 */
public final class VoiceLeveler {
    private static final int UPDATE_EVERY = 64;

    private final float targetDb;
    private final float maxGainDb;
    private final float minGainDb;
    private final float gateDb;
    private final double msCoef;
    private final float attackCoef;
    private final float releaseCoef;

    private double meanSquare = 1e-6;
    private float gain = 1f;
    private float desired = 1f;
    private int counter;

    public VoiceLeveler(int sampleRate) {
        this(sampleRate, -20f, 18f, -12f, -52f);
    }

    public VoiceLeveler(int sampleRate, float targetDb, float maxGainDb, float minGainDb, float gateDb) {
        this.targetDb = targetDb;
        this.maxGainDb = maxGainDb;
        this.minGainDb = minGainDb;
        this.gateDb = gateDb;
        this.msCoef = 1.0 - Math.exp(-1.0 / (0.20 * sampleRate));
        this.attackCoef = (float) (1.0 - Math.exp(-1.0 / (0.06 * sampleRate)));
        this.releaseCoef = (float) (1.0 - Math.exp(-1.0 / (1.20 * sampleRate)));
    }

    public float process(float x) {
        meanSquare += msCoef * ((double) x * x - meanSquare);
        if (++counter >= UPDATE_EVERY) {
            counter = 0;
            double levelDb = 10.0 * Math.log10(meanSquare + 1e-12);
            if (levelDb > gateDb) {
                double g = Math.max(minGainDb, Math.min(maxGainDb, targetDb - levelDb));
                desired = (float) Math.pow(10.0, g / 20.0);
            }
        }
        float c = desired < gain ? attackCoef : releaseCoef;
        gain += c * (desired - gain);
        return x * gain;
    }
}
