import Foundation

private let levelerUpdateEvery = 64

/// Slow automatic gain control for speech: lifts quiet talkers toward a target loudness, pulls down loud
/// ones, and holds its gain during silence so room noise is never pumped up.
public final class VoiceLeveler {
    private let targetDb: Float
    private let maxGainDb: Float
    private let minGainDb: Float
    private let gateDb: Float
    private let msCoef: Double
    private let attackCoef: Float
    private let releaseCoef: Float

    private var meanSquare: Double = 1e-6
    private var gain: Float = 1
    private var desired: Float = 1
    private var counter: Int = 0

    /// Defaults match the Java `VoiceLeveler(int sampleRate)` constructor.
    public init(sampleRate: Int,
                targetDb: Float = -20,
                maxGainDb: Float = 18,
                minGainDb: Float = -12,
                gateDb: Float = -52) {
        self.targetDb = targetDb
        self.maxGainDb = maxGainDb
        self.minGainDb = minGainDb
        self.gateDb = gateDb
        self.msCoef = 1.0 - exp(-1.0 / (0.20 * Double(sampleRate)))
        self.attackCoef = Float(1.0 - exp(-1.0 / (0.06 * Double(sampleRate))))
        self.releaseCoef = Float(1.0 - exp(-1.0 / (1.20 * Double(sampleRate))))
    }

    public func process(_ x: Float) -> Float {
        let xd = Double(x)
        meanSquare += msCoef * (xd * xd - meanSquare)
        counter += 1
        if counter >= levelerUpdateEvery {
            counter = 0
            let levelDb: Double = 10.0 * log10(meanSquare + 1e-12)
            if levelDb > Double(gateDb) {
                let g: Double = max(Double(minGainDb), min(Double(maxGainDb), Double(targetDb) - levelDb))
                desired = Float(pow(10.0, g / 20.0))
            }
        }
        let c: Float = desired < gain ? attackCoef : releaseCoef
        gain += c * (desired - gain)
        return x * gain
    }
}
