package dev.pw3.spo2;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements SensorEventListener {
    private static final int SECONDS = 25;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<float[]> values = new ArrayList<>();
    private final List<Long> times = new ArrayList<>();
    private final Runnable done = this::finishMeasure;
    private SensorManager sensors;
    private String report = "";
    private TextView result, details;
    private Button start, redButton, irButton;
    private Estimator.Channel[] channels;
    private int red, ir;
    private boolean running;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        red = getPreferences(MODE_PRIVATE).getInt("red", -1);
        ir = getPreferences(MODE_PRIVATE).getInt("ir", -1);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 60, 40, 90);
        result = text(box, 22);
        result.setText("SpO2");
        start = button(box, "Виміряти");
        redButton = button(box, "");
        irButton = button(box, "");
        details = text(box, 11);
        start.setOnClickListener(v -> startMeasure());
        redButton.setOnClickListener(v -> { red = next(red); show(); });
        irButton.setOnClickListener(v -> { ir = next(ir); show(); });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        setContentView(scroll);
        labels();
    }

    private TextView text(LinearLayout box, int size) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        return t;
    }

    private Button button(LinearLayout box, String label) {
        Button b = new Button(this);
        b.setText(label);
        box.addView(b);
        return b;
    }

    private int next(int i) {
        int n = channels == null ? 16 : channels.length;
        return (i + 1) % n;
    }

    private void labels() {
        redButton.setText("Red: " + (red < 0 ? "?" : red));
        irButton.setText("IR: " + (ir < 0 ? "?" : ir));
    }

    /** Tries every PPG-like sensor at several rates and records what happened. */
    private boolean startPpg() {
        StringBuilder log = new StringBuilder("Діагностика v2, Android " + android.os.Build.VERSION.SDK_INT + "\n");
        int[] delays = {10000, 20000, 40000, SensorManager.SENSOR_DELAY_NORMAL};
        for (Sensor s : sensors.getSensorList(Sensor.TYPE_ALL)) {
            String id = (s.getName() + " " + s.getStringType()).toLowerCase(Locale.US);
            if (!id.contains("ppg")) continue;
            log.append('\n').append(s.getName()).append('\n').append(s.getStringType())
                    .append("\nmode ").append(s.getReportingMode())
                    .append(", wake ").append(s.isWakeUpSensor())
                    .append(", min ").append(s.getMinDelay()).append('\n');
            for (int delay : delays) {
                try {
                    boolean ok = sensors.registerListener(this, s, delay);
                    log.append(delay).append(ok ? ": OK\n" : ": false\n");
                    if (ok) {
                        report = log.toString();
                        return true;
                    }
                    sensors.unregisterListener(this);
                } catch (Exception e) {
                    log.append(delay).append(": ").append(e.getMessage()).append('\n');
                }
            }
        }
        report = log.toString();
        return false;
    }

    private void startMeasure() {
        if (running) return;
        if (checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BODY_SENSORS}, 1);
            return;
        }
        values.clear();
        times.clear();
        channels = null;
        if (!startPpg()) {
            result.setText("Датчик не запустився");
            details.setText(report);
            return;
        }
        details.setText(report);
        running = true;
        start.setEnabled(false);
        result.setText("Не рухайтесь\n" + SECONDS + " с");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        handler.postDelayed(done, SECONDS * 1000L);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        values.add(e.values.clone());
        times.add(e.timestamp);
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) { }

    private void stop() {
        sensors.unregisterListener(this);
        handler.removeCallbacks(done);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        running = false;
        start.setEnabled(true);
    }

    @Override
    protected void onPause() {
        if (running) { stop(); result.setText("Перервано"); }
        super.onPause();
    }

    private void finishMeasure() {
        stop();
        int total = values.size();
        if (total < 100) { result.setText("Мало даних: " + total); return; }
        double fs = (total - 1) / ((times.get(total - 1) - times.get(0)) / 1e9);
        int skip = (int) (fs * 4); // LEDs and gain settle first
        if (total - skip < fs * 10) { result.setText("Мало даних: " + total); return; }
        int count = values.get(0).length;
        for (float[] v : values) count = Math.min(count, v.length);
        channels = new Estimator.Channel[count];
        for (int c = 0; c < count; c++) {
            double[] x = new double[total - skip];
            for (int i = skip; i < total; i++) x[i - skip] = values.get(i)[c];
            channels[c] = Estimator.analyze(x, fs);
        }
        save();
        show();
    }

    private void save() {
        File f = new File(getExternalFilesDir(null), "ppg-last.csv");
        try (PrintWriter out = new PrintWriter(f)) {
            for (int i = 0; i < values.size(); i++) {
                out.print(times.get(i));
                for (float v : values.get(i)) out.print("," + v);
                out.println();
            }
        } catch (Exception e) {
            details.setText("CSV: " + e.getMessage());
        }
    }

    private void show() {
        labels();
        if (red >= 0) getPreferences(MODE_PRIVATE).edit().putInt("red", red).apply();
        if (ir >= 0) getPreferences(MODE_PRIVATE).edit().putInt("ir", ir).apply();
        if (channels == null) return;
        StringBuilder table = new StringBuilder("№: DC / PI% / пульс / якість\n");
        for (int i = 0; i < channels.length; i++) {
            Estimator.Channel c = channels[i];
            table.append(String.format(Locale.US, "%d: %.0f / %.3f / %.0f / %.2f%n",
                    i, c.dc, c.perfusion * 100, c.bpm, c.quality));
        }
        details.setText(table.append('\n').append(report));
        if (red < 0 || ir < 0 || red == ir || red >= channels.length || ir >= channels.length) {
            result.setText("Оберіть канали\nRed та IR");
            return;
        }
        Estimator.Channel r = channels[red], i = channels[ir];
        double value = Estimator.spo2(r, i, 0);
        if (r.quality < 0.5 || i.quality < 0.5 || Math.abs(r.bpm - i.bpm) > 8
                || !(value >= 70 && value <= 102)) {
            result.setText("Поганий сигнал");
        } else {
            result.setText(String.format(Locale.US, "≈%.0f%%\nне калібровано", Math.min(100, value)));
        }
    }
}
