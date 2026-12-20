import Foundation

/// Mono recording chain: input gain -> rumble filter -> background-noise removal -> voice leveler -> limiter.
/// Works on float samples in [-1, 1]. One instance per recording / per file.
public final class DspChain {
    public struct Config {
        public var sampleRate: Int = 48000
        public var gainDb: Float = 0
        /// 0 disables the filter.
        public var highPassHz: Float = 0
        /// 0 disables noise removal.
        public var noiseStrength: Float = 0
        public var leveler: Bool = false
        public var limiter: Bool = true

        public init() {}
    }

    private let gain: Float
    private let highPass: HighPass?
    private let denoiser: SpectralDenoiser?
    private let leveler: VoiceLeveler?
    private let limiter: Limiter?
    private var tmp = [Float](repeating: 0, count: 4096)

    public init(_ config: Config) {
        let c = config
        self.gain = Float(pow(10.0, Double(c.gainDb) / 20.0))
        self.highPass = c.highPassHz > 1 ? HighPass(sampleRate: c.sampleRate, cutoffHz: c.highPassHz) : nil
        self.denoiser = c.noiseStrength > 0.001 ? SpectralDenoiser(sampleRate: c.sampleRate, strength: c.noiseStrength) : nil
        self.leveler = c.leveler ? VoiceLeveler(sampleRate: c.sampleRate) : nil
        self.limiter = c.limiter ? Limiter(sampleRate: c.sampleRate) : nil
    }

    /// Output capacity needed for `process`: count + this.
    public static func extraCapacity() -> Int {
        return SpectralDenoiser.HOP
    }

    /// Output capacity needed for `flush`.
    public static func flushCapacity() -> Int {
        return 2 * SpectralDenoiser.HOP
    }

    /// Returns samples written to `output`. `output` needs room for `count + extraCapacity()` samples.
    public func process(_ input: UnsafePointer<Float>, count: Int, output: UnsafeMutablePointer<Float>) -> Int {
        if count <= 0 {
            return 0
        }
        if tmp.count < count {
            tmp = [Float](repeating: 0, count: count)
        }
        for i in 0..<count {
            var x: Float = input[i] * gain
            if let hp = highPass {
                x = hp.process(x)
            }
            tmp[i] = x
        }
        var m = count
        if let dn = denoiser {
            let n = count
            m = tmp.withUnsafeBufferPointer { (buf: UnsafeBufferPointer<Float>) -> Int in
                return dn.process(buf.baseAddress!, count: n, output: output)
            }
        } else {
            for i in 0..<count {
                output[i] = tmp[i]
            }
        }
        post(output, m)
        return m
    }

    /// Emits remaining samples. `output` needs room for `flushCapacity()` samples.
    public func flush(_ output: UnsafeMutablePointer<Float>) -> Int {
        var m = 0
        if let dn = denoiser {
            m = dn.flush(output)
        }
        post(output, m)
        return m
    }

    /// Offline convenience: runs the whole array through the chain in chunks, then flushes, and returns
    /// all output (same length as `input`). Use a fresh `DspChain` per file.
    public func process(_ input: [Float]) -> [Float] {
        let chunk = 4096
        var result = [Float]()
        result.reserveCapacity(input.count + DspChain.flushCapacity())
        var buf = [Float](repeating: 0, count: chunk + DspChain.extraCapacity())
        var tail = [Float](repeating: 0, count: DspChain.flushCapacity())
        var pos = 0
        while pos < input.count {
            let n = min(chunk, input.count - pos)
            let offset = pos
            let m: Int = input.withUnsafeBufferPointer { (inBuf: UnsafeBufferPointer<Float>) -> Int in
                return buf.withUnsafeMutableBufferPointer { (outBuf: inout UnsafeMutableBufferPointer<Float>) -> Int in
                    return self.process(inBuf.baseAddress! + offset, count: n, output: outBuf.baseAddress!)
                }
            }
            if m > 0 {
                result.append(contentsOf: buf[0..<m])
            }
            pos += n
        }
        let t: Int = tail.withUnsafeMutableBufferPointer { (outBuf: inout UnsafeMutableBufferPointer<Float>) -> Int in
            return self.flush(outBuf.baseAddress!)
        }
        if t > 0 {
            result.append(contentsOf: tail[0..<t])
        }
        return result
    }

    private func post(_ out: UnsafeMutablePointer<Float>, _ m: Int) {
        if m <= 0 {
            return
        }
        for i in 0..<m {
            var x: Float = out[i]
            if let lv = leveler {
                x = lv.process(x)
            }
            if let lim = limiter {
                x = lim.process(x)
            } else if x > 1 {
                x = 1
            } else if x < -1 {
                x = -1
            }
            out[i] = x
        }
    }
}
