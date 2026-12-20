import Foundation
import XCTest
import SonaricDSP

// Port of app/src/test/java/app/sonaric/dsp/DspTest.java.
//
// NOTE ON RANDOMNESS: the Java tests use java.util.Random (seeded). Swift has no equivalent, so this file
// uses TestRandom (splitmix64-seeded xorshift64*, polar-method Gaussian), which is deterministic but yields
// DIFFERENT sample values than java.util.Random. The thresholds are unchanged from the Java tests; they are
// statistical (white Gaussian noise, long windows), not tied to specific Random values. The same generator
// was ported to Java and run against the original Java DSP to confirm the thresholds hold with it.

private let SR = 48000

/// Deterministic pseudo-random generator for tests (identical sequence on every platform).
struct TestRandom {
    private var state: UInt64
    private var haveNextGaussian = false
    private var nextGaussianValue = 0.0

    init(seed: UInt64) {
        // splitmix64 scramble so that small seeds (0, 1, 2, ...) give well-mixed, non-zero states.
        var z: UInt64 = seed &+ 0x9E37_79B9_7F4A_7C15
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        z = z ^ (z >> 31)
        state = (z == 0) ? 0x2545_F491_4F6C_DD1D : z
    }

    /// xorshift64*
    mutating func nextUInt64() -> UInt64 {
        state ^= state >> 12
        state ^= state << 25
        state ^= state >> 27
        return state &* 2_685_821_657_736_338_717
    }

    /// Uniform in [0, 1).
    mutating func nextDouble() -> Double {
        let bits: UInt64 = nextUInt64() >> 11
        return Double(bits) * (1.0 / 9_007_199_254_740_992.0)
    }

    /// Uniform in [0, bound). `bound` must be positive.
    mutating func nextInt(_ bound: Int) -> Int {
        return Int(nextUInt64() % UInt64(bound))
    }

    /// Standard normal (Marsaglia polar method, same scheme as java.util.Random.nextGaussian).
    mutating func nextGaussian() -> Double {
        if haveNextGaussian {
            haveNextGaussian = false
            return nextGaussianValue
        }
        var v1 = 0.0
        var v2 = 0.0
        var s = 0.0
        repeat {
            v1 = 2.0 * nextDouble() - 1.0
            v2 = 2.0 * nextDouble() - 1.0
            s = v1 * v1 + v2 * v2
        } while s >= 1.0 || s == 0.0
        let mul = (-2.0 * log(s) / s).squareRoot()
        nextGaussianValue = v2 * mul
        haveNextGaussian = true
        return v1 * mul
    }
}

private func rmsOf(_ x: [Float], _ from: Int, _ to: Int) -> Double {
    var s = 0.0
    for i in stride(from: from, to: to, by: 1) {
        let v = Double(x[i])
        s += v * v
    }
    return (s / Double(max(1, to - from))).squareRoot()
}

private func toDb(_ r: Double) -> Double {
    return 20.0 * log10(max(r, 1e-9))
}

private func makeNoise(_ n: Int, _ sigma: Double, _ seed: UInt64) -> [Float] {
    var r = TestRandom(seed: seed)
    var x = [Float](repeating: 0, count: n)
    for i in 0..<n {
        x[i] = Float(r.nextGaussian() * sigma)
    }
    return x
}

/// Harmonic, gliding-pitch, syllable-modulated signal (stand-in for speech) at about -20 dBFS RMS.
private func speechBurst(_ n: Int, _ amp: Double) -> [Float] {
    var x = [Float](repeating: 0, count: n)
    var phase = 0.0
    for i in 0..<n {
        let t = Double(i) / Double(SR)
        let f0: Double = 140.0 + 25.0 * sin(2.0 * Double.pi * 0.9 * t)
        phase += 2.0 * Double.pi * f0 / Double(SR)
        var v = 0.0
        var h = 1
        while Double(h) * f0 < 3500.0 {
            v += sin(Double(h) * phase) / Double(h)
            h += 1
        }
        let env: Double = 0.5 * (1.0 - cos(2.0 * Double.pi * 4.0 * t))
        x[i] = Float(v * env)
    }
    let r = rmsOf(x, 0, n)
    for i in 0..<n {
        x[i] = Float(Double(x[i]) / r * amp)
    }
    return x
}

/// Pushes `input` through `chain` in pieces of `chunk` samples through the pointer API, then flushes.
private func runChain(_ chain: DspChain, _ input: [Float], _ chunk: Int) -> [Float] {
    var out = [Float](repeating: 0, count: input.count + 4096)
    var buf = [Float](repeating: 0, count: chunk + DspChain.extraCapacity())
    var tail = [Float](repeating: 0, count: DspChain.flushCapacity())
    var piece = [Float](repeating: 0, count: chunk)
    var produced = 0
    var pos = 0
    while pos < input.count {
        let n = min(chunk, input.count - pos)
        for i in 0..<n {
            piece[i] = input[pos + i]
        }
        let m = chain.process(piece, count: n, output: &buf)
        for i in 0..<m {
            out[produced + i] = buf[i]
        }
        produced += m
        pos += chunk
    }
    let m = chain.flush(&tail)
    for i in 0..<m {
        out[produced + i] = tail[i]
    }
    produced += m
    return Array(out[0..<produced])
}

private func makeConfig(_ strength: Float) -> DspChain.Config {
    var c = DspChain.Config()
    c.sampleRate = SR
    c.noiseStrength = strength
    c.highPassHz = 0
    c.limiter = false
    return c
}

final class DspTests: XCTestCase {

    func testFftRoundTripRestoresSignal() {
        let fft = Fft(512)
        var r = TestRandom(seed: 7)
        var re = [Float](repeating: 0, count: 512)
        var im = [Float](repeating: 0, count: 512)
        var ref = [Float](repeating: 0, count: 512)
        for i in 0..<512 {
            re[i] = Float(r.nextGaussian())
            ref[i] = re[i]
        }
        fft.forward(&re, &im)
        fft.inverse(&re, &im)
        for i in 0..<512 {
            XCTAssertEqual(ref[i], re[i], accuracy: 1e-4)
            XCTAssertEqual(im[i], 0, accuracy: 1e-4)
        }
    }

    func testFftFindsSineBin() {
        let fft = Fft(512)
        var re = [Float](repeating: 0, count: 512)
        var im = [Float](repeating: 0, count: 512)
        for i in 0..<512 {
            let arg: Double = 2.0 * Double.pi * 16.0 * Double(i) / 512.0
            re[i] = Float(sin(arg))
        }
        fft.forward(&re, &im)
        var best = 0
        var bestMag = 0.0
        for k in 0..<256 {
            let m = hypot(Double(re[k]), Double(im[k]))
            if m > bestMag {
                bestMag = m
                best = k
            }
        }
        XCTAssertEqual(best, 16)
    }

    func testHighPassBlocksDcAndKeepsVoiceBand() {
        let hp = HighPass(sampleRate: SR, cutoffHz: 90)
        var last: Float = 0
        for _ in 0..<SR {
            last = hp.process(0.5)
        }
        XCTAssertTrue(abs(last) < 0.005, "DC must vanish")

        let hp2 = HighPass(sampleRate: SR, cutoffHz: 90)
        var y = [Float](repeating: 0, count: SR)
        for i in 0..<SR {
            let arg: Double = 2.0 * Double.pi * 1000.0 * Double(i) / Double(SR)
            y[i] = hp2.process(Float(sin(arg)))
        }
        let gain = rmsOf(y, SR / 2, SR) / (1.0 / 2.0.squareRoot())
        XCTAssertTrue(gain > 0.97 && gain < 1.03, "1 kHz must pass, gain=\(gain)")
    }

    func testDenoiserCutsStationaryNoise() {
        let input = makeNoise(SR * 6, 0.02, 1)
        let out = runChain(DspChain(makeConfig(0.8)), input, 1024)
        let before = toDb(rmsOf(input, SR * 3, SR * 6))
        let after = toDb(rmsOf(out, SR * 3, SR * 6))
        XCTAssertTrue(before - after >= 12.0, "noise cut \(before - after) dB")
    }

    func testDenoiserKeepsSpeechAndCleansPauses() {
        let n = SR * 8
        var clean = [Float](repeating: 0, count: n)
        // speech from 2.0-3.5 s and 5.0-6.5 s, pauses elsewhere
        let burst = speechBurst(SR * 3 / 2, 0.10)
        for i in 0..<burst.count {
            clean[SR * 2 + i] = burst[i]
            clean[SR * 5 + i] = burst[i]
        }
        let nz = makeNoise(n, 0.015, 2)
        var mixed = [Float](repeating: 0, count: n)
        for i in 0..<n {
            mixed[i] = clean[i] + nz[i]
        }
        let out = runChain(DspChain(makeConfig(0.7)), mixed, 960)
        XCTAssertEqual(out.count, n)
        if out.count != n {
            return // the index math below would trap; the failure above already reports it
        }

        let pauseFrom = Int(Double(SR) * 7.0)
        let pauseTo = Int(Double(SR) * 7.9)
        let pauseBefore = toDb(rmsOf(mixed, pauseFrom, pauseTo))
        let pauseAfter = toDb(rmsOf(out, pauseFrom, pauseTo))
        XCTAssertTrue(pauseBefore - pauseAfter >= 10.0, "pause cut \(pauseBefore - pauseAfter)")

        let speechFrom = SR * 5
        let speechTo = Int(Double(SR) * 6.5)
        let speechClean = toDb(rmsOf(clean, speechFrom, speechTo))
        let speechOut = toDb(rmsOf(out, speechFrom, speechTo))
        XCTAssertTrue(abs(speechOut - speechClean) < 2.5, "speech level change \(speechOut - speechClean)")

        var num = 0.0
        var da = 0.0
        var dbb = 0.0
        for i in speechFrom..<speechTo {
            let c = Double(clean[i])
            let o = Double(out[i])
            num += c * o
            da += c * c
            dbb += o * o
        }
        let corr = num / (da * dbb).squareRoot()
        XCTAssertTrue(corr > 0.93, "speech correlation \(corr)")
    }

    func testOutputLengthEqualsInputLength() {
        var r = TestRandom(seed: 3)
        for trial in 0..<6 {
            let n = 1000 + r.nextInt(50000)
            let input = makeNoise(n, 0.1, UInt64(trial))
            let out = runChain(DspChain(makeConfig(0.5)), input, 1 + r.nextInt(3000))
            XCTAssertEqual(out.count, n)
        }
        XCTAssertEqual(runChain(DspChain(makeConfig(0.5)), [Float](), 512).count, 0)
    }

    func testBypassChainIsTransparent() {
        let input = makeNoise(5000, 0.1, 5)
        var c = makeConfig(0)
        c.limiter = false
        let out = runChain(DspChain(c), input, 700)
        XCTAssertEqual(input.count, out.count)
        if input.count != out.count {
            return
        }
        for i in 0..<input.count {
            XCTAssertEqual(input[i], out[i], accuracy: 1e-6)
        }
    }

    func testLimiterNeverClips() {
        var c = makeConfig(0)
        c.limiter = true
        c.gainDb = 24
        let input = makeNoise(SR * 2, 0.3, 4)
        let out = runChain(DspChain(c), input, 1024)
        var peak: Float = 0
        for v in out {
            peak = max(peak, abs(v))
        }
        XCTAssertTrue(peak <= 0.9991, "peak \(peak)")
    }

    func testLevelerLiftsQuietSignal() {
        let n = SR * 8
        var input = [Float](repeating: 0, count: n)
        for i in 0..<n {
            let arg: Double = 2.0 * Double.pi * 300.0 * Double(i) / Double(SR)
            input[i] = Float(0.02 * sin(arg))
        }
        var c = makeConfig(0)
        c.leveler = true
        let out = runChain(DspChain(c), input, 1024)
        XCTAssertEqual(out.count, n)
        if out.count != n {
            return
        }
        let lift = toDb(rmsOf(out, SR * 6, SR * 8)) - toDb(rmsOf(input, SR * 6, SR * 8))
        XCTAssertTrue(lift > 10.0, "lift \(lift)")
    }

    func testSilenceStaysSilent() {
        let input = [Float](repeating: 0, count: SR * 2)
        let out = runChain(DspChain(makeConfig(1)), input, 1000)
        XCTAssertTrue(rmsOf(out, 0, out.count) < 1e-6)
    }

    // MARK: - Additions for the Swift API (no Java counterpart)

    /// The offline `process([Float]) -> [Float]` convenience must give exactly what chunked
    /// process + flush gives (every stage is sample- or frame-count driven, so chunking is irrelevant).
    func testConvenienceProcessMatchesChunkedRun() {
        let input = makeNoise(SR + 123, 0.05, 11)
        var c = makeConfig(0.6)
        c.highPassHz = 80
        c.leveler = true
        c.limiter = true
        c.gainDb = 6
        let viaPointers = runChain(DspChain(c), input, 777)
        let viaArray = DspChain(c).process(input)
        XCTAssertEqual(viaArray.count, input.count)
        XCTAssertEqual(viaPointers.count, input.count)
        XCTAssertTrue(viaArray == viaPointers, "convenience output differs from chunked output")
        XCTAssertEqual(DspChain(c).process([Float]()).count, 0)
    }
}
