import Foundation

private let limiterThreshold: Float = 0.944 // about -0.5 dBFS
private let limiterHard: Float = 0.999

/// Instant-attack peak limiter with smooth release. Guarantees |output| <= 0.999 so recordings never clip.
public final class Limiter {
    private let releaseCoef: Float
    private var gain: Float = 1

    public init(sampleRate: Int) {
        self.releaseCoef = Float(1.0 - exp(-1.0 / (0.12 * Double(sampleRate))))
    }

    public func process(_ x: Float) -> Float {
        var y: Float = x * gain
        let a: Float = abs(y)
        if a > limiterThreshold {
            gain *= limiterThreshold / a
            y = x * gain
        } else {
            gain += (1 - gain) * releaseCoef
        }
        if y > limiterHard {
            y = limiterHard
        } else if y < -limiterHard {
            y = -limiterHard
        }
        return y
    }
}
