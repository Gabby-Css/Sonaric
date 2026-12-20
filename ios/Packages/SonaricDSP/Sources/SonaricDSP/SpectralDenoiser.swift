import Foundation

private let kFrame = 512
private let kHop = 256
private let kBins = kFrame / 2 + 1

private let kSubWindows = 8
private let kPsdSmooth: Float = 0.80
private let kDdBeta: Float = 0.95
private let kXiMin: Float = 0.003
private let kGainAttack: Float = 0.80
private let kGainRelease: Float = 0.35
/// DC and Nyquist bins are real-valued (1 degree of freedom), so their minimum tracks lower: correct harder.
private let kEdgeBias: Float = 2.4

/// Streaming background-noise remover.
///
/// STFT (512 window, 256 hop, sqrt-Hann, 50% overlap-add). Noise floor per frequency bin is tracked
/// continuously with minimum statistics, so it adapts to fans, hiss, traffic, hum and room tone without a
/// calibration step. Gains come from a decision-directed Wiener filter (low "musical noise"), shaped by a
/// strength control, smoothed over time and frequency.
///
/// Output sample count always equals input sample count once `flush` has been called; the first
/// `HOP` samples of latency are absorbed internally.
public final class SpectralDenoiser {
    public static let FRAME = kFrame
    public static let HOP = kHop
    static let NOISE_BIAS: Float = 2.6

    private let fft = Fft(kFrame)
    private let window: [Float]
    private var inBuf = [Float](repeating: 0, count: kFrame)
    private var outAcc = [Float](repeating: 0, count: kFrame)
    private var pending = [Float](repeating: 0, count: kHop)
    private var re = [Float](repeating: 0, count: kFrame)
    private var im = [Float](repeating: 0, count: kFrame)

    private var power = [Float](repeating: 0, count: kBins)
    private var smoothP = [Float](repeating: 0, count: kBins)
    private var noise = [Float](repeating: 0, count: kBins)
    private var prevClean = [Float](repeating: 0, count: kBins)
    private var gainPrev = [Float](repeating: 1, count: kBins)
    private var gain = [Float](repeating: 0, count: kBins)
    private var gainSmooth = [Float](repeating: 0, count: kBins)
    private var curMin = [Float](repeating: 0, count: kBins)
    private var subMins = [[Float]](repeating: [Float](repeating: 0, count: kBins), count: kSubWindows)

    private let subLen: Int
    private var subIdx = 0
    private var subCount = 0
    private var frameInSub = 0
    private var first = true

    private var pendingCount = 0
    private var skip = kHop
    private var totalIn: Int64 = 0
    private var emitted: Int64 = 0

    /// Java declares this `volatile`; Swift has no equivalent, so `setStrength` is not safe to call
    /// concurrently with `process` (the Java version was not either: the derived fields were never volatile).
    public private(set) var strength: Float = 0
    private var floorGain: Float = 0
    private var exponent: Float = 1
    private var overSub: Float = 1

    public init(sampleRate: Int, strength: Float) {
        var w = [Float](repeating: 0, count: kFrame)
        for i in 0..<kFrame {
            let arg: Double = Double.pi * (Double(i) + 0.5) / Double(kFrame)
            w[i] = Float(sin(arg))
        }
        self.window = w
        // Java: Math.max(8, Math.round(0.25f * sampleRate / HOP)) with float arithmetic.
        let lenF: Float = 0.25 * Float(sampleRate) / Float(kHop)
        self.subLen = max(8, Int(lenF.rounded(.toNearestOrAwayFromZero)))
        setStrength(strength)
    }

    /// 0 = barely touches the signal, 1 = maximum removal.
    public func setStrength(_ s: Float) {
        let v: Float = max(0, min(1, s))
        strength = v
        let db: Double = -(6.0 + 24.0 * Double(v)) / 20.0
        floorGain = Float(pow(10.0, db))
        exponent = 1 + 1.5 * v
        overSub = 1 + 0.6 * v
    }

    /// Push `count` samples; returns the number of output samples written to `output`
    /// (capacity needed: count + HOP).
    public func process(_ input: UnsafePointer<Float>, count n: Int, output: UnsafeMutablePointer<Float>) -> Int {
        if n <= 0 {
            return 0
        }
        var produced = 0
        for i in 0..<n {
            pending[pendingCount] = input[i]
            pendingCount += 1
            totalIn += 1
            if pendingCount == kHop {
                pendingCount = 0
                produced += runFrame(output + produced)
            }
        }
        return produced
    }

    /// Emits the tail. `output` must hold at least 2 * HOP samples.
    public func flush(_ output: UnsafeMutablePointer<Float>) -> Int {
        var produced = 0
        var guardCount = 0
        while emitted < totalIn && guardCount < 4 {
            guardCount += 1
            for i in pendingCount..<kHop {
                pending[i] = 0
            }
            pendingCount = 0
            produced += runFrame(output + produced)
        }
        return produced
    }

    private func runFrame(_ out: UnsafeMutablePointer<Float>) -> Int {
        let frame = kFrame
        let hop = kHop
        let bins = kBins

        // inBuf: slide by HOP, append the pending hop.
        for i in 0..<(frame - hop) {
            inBuf[i] = inBuf[i + hop]
        }
        for i in 0..<hop {
            inBuf[frame - hop + i] = pending[i]
        }

        for i in 0..<frame {
            re[i] = inBuf[i] * window[i]
            im[i] = 0
        }
        fft.forward(&re, &im)

        for k in 0..<bins {
            power[k] = re[k] * re[k] + im[k] * im[k] + 1e-12
        }
        trackNoise()
        computeGains()

        re[0] *= gainSmooth[0]
        im[0] *= gainSmooth[0]
        re[frame / 2] *= gainSmooth[frame / 2]
        im[frame / 2] *= gainSmooth[frame / 2]
        for k in 1..<(frame / 2) {
            let g = gainSmooth[k]
            re[k] *= g
            im[k] *= g
            re[frame - k] *= g
            im[frame - k] *= g
        }
        fft.inverse(&re, &im)

        for i in 0..<frame {
            outAcc[i] += re[i] * window[i]
        }

        var start = 0
        if skip > 0 {
            start = min(skip, hop)
            skip -= start
        }
        let room: Int64 = totalIn - emitted
        var count = Int(min(Int64(hop - start), room))
        if count < 0 {
            count = 0
        }
        // start <= hop and count <= hop - start, so start + count <= hop <= frame.
        for i in 0..<count {
            out[i] = outAcc[start + i]
        }
        emitted += Int64(count)

        for i in 0..<(frame - hop) {
            outAcc[i] = outAcc[i + hop]
        }
        for i in (frame - hop)..<frame {
            outAcc[i] = 0
        }
        return count
    }

    private func trackNoise() {
        let bins = kBins
        if first {
            for k in 0..<bins {
                smoothP[k] = power[k]
                curMin[k] = power[k]
            }
            first = false
        } else {
            for k in 0..<bins {
                smoothP[k] = kPsdSmooth * smoothP[k] + (1 - kPsdSmooth) * power[k]
                if smoothP[k] < curMin[k] {
                    curMin[k] = smoothP[k]
                }
            }
        }
        frameInSub += 1
        if frameInSub >= subLen {
            for k in 0..<bins {
                subMins[subIdx][k] = curMin[k]
            }
            subIdx = (subIdx + 1) % kSubWindows
            if subCount < kSubWindows {
                subCount += 1
            }
            for k in 0..<bins {
                curMin[k] = smoothP[k]
            }
            frameInSub = 0
        }
        for k in 0..<bins {
            var m = curMin[k]
            for j in 0..<subCount {
                let v = subMins[j][k]
                if v < m {
                    m = v
                }
            }
            noise[k] = m * SpectralDenoiser.NOISE_BIAS
        }
        noise[0] *= kEdgeBias
        noise[bins - 1] *= kEdgeBias
    }

    private func computeGains() {
        let bins = kBins
        for k in 0..<bins {
            let nz: Float = noise[k] * overSub
            let p: Float = power[k]
            let gamma: Float = p / nz
            var xi: Float = kDdBeta * (prevClean[k] / nz) + (1 - kDdBeta) * max(gamma - 1, 0)
            if xi < kXiMin {
                xi = kXiMin
            }
            var g: Float = xi / (1 + xi)
            g = Float(exp(Double(exponent) * log(Double(g))))
            if g < floorGain {
                g = floorGain
            }
            let prev: Float = gainPrev[k]
            g = g > prev ? prev + kGainAttack * (g - prev) : prev + kGainRelease * (g - prev)
            gainPrev[k] = g
            gain[k] = g
        }
        gainSmooth[0] = gain[0]
        gainSmooth[bins - 1] = gain[bins - 1]
        for k in 1..<(bins - 1) {
            gainSmooth[k] = 0.2 * gain[k - 1] + 0.6 * gain[k] + 0.2 * gain[k + 1]
        }
        for k in 0..<bins {
            prevClean[k] = gainSmooth[k] * gainSmooth[k] * power[k]
        }
    }
}
