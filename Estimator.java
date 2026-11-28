package dev.pw3.spo2;

/** Pure signal math: no Android dependencies. */
public final class Estimator {
    public static final class Channel {
        public double dc, ac, perfusion, bpm, quality;
    }

    /** x: samples of one PPG slot, fs: sample rate in Hz. */
    public static Channel analyze(double[] x, double fs) {
        Channel c = new Channel();
        int n = x.length;
        if (n < fs * 6) return c;
        double sum = 0;
        for (double v : x) sum += v;
        c.dc = sum / n;
        if (Math.abs(c.dc) < 1e-9) return c;
        // Band-pass: remove slow drift (~1 s mean), then light smoothing.
        double[] high = new double[n];
        int w = (int) Math.round(fs / 2);
        for (int i = 0; i < n; i++) high[i] = x[i] - mean(x, i - w, i + w);
        double[] band = new double[n];
        int s = Math.max(1, (int) Math.round(fs / 25));
        for (int i = 0; i < n; i++) band[i] = mean(high, i - s, i + s);
        double energy = 0;
        for (int i = w; i < n - w; i++) energy += band[i] * band[i];
        int m = n - 2 * w;
        c.ac = Math.sqrt(energy / m);
        c.perfusion = c.ac / Math.abs(c.dc);
        // Heart period by autocorrelation, 40..180 bpm.
        double best = 0;
        int bestLag = 0;
        for (int lag = (int) (fs / 3); lag <= (int) (fs * 1.5); lag++) {
            double a = 0, p = 0, q = 0;
            for (int i = w; i + lag < n - w; i++) {
                a += band[i] * band[i + lag];
                p += band[i] * band[i];
                q += band[i + lag] * band[i + lag];
            }
            double r = p > 0 && q > 0 ? a / Math.sqrt(p * q) : 0;
            // Require a clear gain before preferring a longer (multiple) period.
            if (r > best + 0.05) { best = r; bestLag = lag; }
            else if (r > best && lag - bestLag < fs / 10) { best = r; bestLag = lag; }
        }
        c.quality = best;
        if (bestLag > 0) c.bpm = 60 * fs / bestLag;
        return c;
    }

    /** Textbook linear approximation; NOT calibrated for this watch. */
    public static double spo2(Channel red, Channel ir, double offset) {
        if (red.perfusion <= 0 || ir.perfusion <= 0) return Double.NaN;
        return 110 - 25 * (red.perfusion / ir.perfusion) + offset;
    }

    private static double mean(double[] x, int from, int to) {
        from = Math.max(0, from);
        to = Math.min(x.length - 1, to);
        double s = 0;
        for (int i = from; i <= to; i++) s += x[i];
        return s / (to - from + 1);
    }
}
