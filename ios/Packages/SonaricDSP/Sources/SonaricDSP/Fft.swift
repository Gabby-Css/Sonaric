import Foundation

/// In-place radix-2 complex FFT. Not thread-safe (use one instance per thread).
public final class Fft {
    private let n: Int
    private let cosTable: [Float]
    private let sinTable: [Float]
    private let rev: [Int]

    /// `n` must be a power of two and at least 2 (a violation traps, like Java's IllegalArgumentException).
    public init(_ n: Int) {
        precondition(n >= 2 && (n & (n - 1)) == 0, "FFT size must be a power of two: \(n)")
        self.n = n
        let half = n / 2
        var c = [Float](repeating: 0, count: half)
        var s = [Float](repeating: 0, count: half)
        for i in 0..<half {
            let a: Double = 2.0 * Double.pi * Double(i) / Double(n)
            c[i] = Float(cos(a))
            s[i] = Float(sin(a))
        }
        self.cosTable = c
        self.sinTable = s

        let bits = n.trailingZeroBitCount
        var r = [Int](repeating: 0, count: n)
        for i in 0..<n {
            var x = i
            var y = 0
            for _ in 0..<bits {
                y = (y << 1) | (x & 1)
                x >>= 1
            }
            r[i] = y
        }
        self.rev = r
    }

    public var size: Int {
        return n
    }

    /// Forward transform (e^-j). `re` and `im` must each hold at least `size` elements.
    public func forward(_ re: inout [Float], _ im: inout [Float]) {
        transform(&re, &im, isInverse: false)
    }

    /// Inverse transform (e^+j), scaled by 1/n. `re` and `im` must each hold at least `size` elements.
    public func inverse(_ re: inout [Float], _ im: inout [Float]) {
        transform(&re, &im, isInverse: true)
    }

    private func transform(_ re: inout [Float], _ im: inout [Float], isInverse: Bool) {
        precondition(re.count >= n && im.count >= n, "re/im must hold at least \(n) elements")
        for i in 0..<n {
            let j = rev[i]
            if j > i {
                let tr = re[i]
                re[i] = re[j]
                re[j] = tr
                let ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var span = 2
        while span <= n {
            let half = span >> 1
            let step = n / span
            var start = 0
            while start < n {
                var t = 0
                for k in 0..<half {
                    // t == k * step <= (half - 1) * step < n / 2, so it is always inside the tables.
                    let wr = cosTable[t]
                    let wi: Float = isInverse ? sinTable[t] : -sinTable[t]
                    let a = start + k
                    let b = a + half
                    let xr: Float = re[b] * wr - im[b] * wi
                    let xi: Float = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    t += step
                }
                start += span
            }
            span <<= 1
        }
        if isInverse {
            let s: Float = 1 / Float(n)
            for i in 0..<n {
                re[i] *= s
                im[i] *= s
            }
        }
    }
}
