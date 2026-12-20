import Foundation

/// 2nd-order Butterworth high-pass (RBJ biquad), double precision state. Removes rumble, handling noise, DC.
public final class HighPass {
    private let b0: Double
    private let b1: Double
    private let b2: Double
    private let a1: Double
    private let a2: Double
    private var z1: Double = 0
    private var z2: Double = 0

    public init(sampleRate: Int, cutoffHz: Float) {
        let w0: Double = 2.0 * Double.pi * Double(cutoffHz) / Double(sampleRate)
        let cosw: Double = cos(w0)
        let alpha: Double = sin(w0) / (2.0 * 0.70710678118)
        let a0: Double = 1.0 + alpha
        let nb0: Double = ((1.0 + cosw) / 2.0) / a0
        self.b0 = nb0
        self.b1 = -(1.0 + cosw) / a0
        self.b2 = nb0
        self.a1 = (-2.0 * cosw) / a0
        self.a2 = (1.0 - alpha) / a0
    }

    public func process(_ x: Float) -> Float {
        let xd = Double(x)
        let y: Double = b0 * xd + z1
        z1 = b1 * xd - a1 * y + z2
        z2 = b2 * xd - a2 * y
        return Float(y)
    }
}
