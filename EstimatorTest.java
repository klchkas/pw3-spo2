import dev.pw3.spo2.Estimator;
import java.util.Random;

public class EstimatorTest {
    static double[] wave(double dc, double amp, double bpm, double noise) {
        Random r = new Random(1);
        double[] x = new double[2100];
        for (int i = 0; i < x.length; i++) {
            double t = i / 100.0, p = 2 * Math.PI * bpm / 60 * t;
            x[i] = dc + amp * (Math.sin(p) + 0.3 * Math.sin(2 * p)) + dc * 0.01 * Math.sin(2 * Math.PI * 0.1 * t)
                    + noise * r.nextGaussian();
        }
        return x;
    }
    public static void main(String[] a) {
        for (double bpm : new double[]{48, 72, 120}) {
            for (double ratio : new double[]{0.5, 0.8}) {
                Estimator.Channel ir = Estimator.analyze(wave(100000, 1000, bpm, 50), 100);
                Estimator.Channel red = Estimator.analyze(wave(80000, 800 * ratio, bpm, 40), 100);
                System.out.printf("bpm %.0f->%.1f  q=%.2f  spo2 %.2f (expected %.2f)%n",
                        bpm, ir.bpm, ir.quality, Estimator.spo2(red, ir, 0), 110 - 25 * ratio);
            }
        }
        System.out.printf("noise only q=%.2f%n", Estimator.analyze(wave(100000, 0, 70, 50), 100).quality);
    }
}
