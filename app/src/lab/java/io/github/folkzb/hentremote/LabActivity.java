// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.folkzb.hentremote;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.hardware.ConsumerIrManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.util.Base64;
import android.util.Base64InputStream;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class LabActivity extends Activity {
    private record Trial(String id, String family, String action, IrSignal signal) {}
    private final List<Trial> trials = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    interface Transport {
        boolean available();
        boolean supports(int hz);
        void transmit(int hz, int[] pattern);
    }
    protected Transport createTransport() {
        ConsumerIrManager manager;
        ConsumerIrManager.CarrierFrequencyRange[] ranges;
        boolean available;
        try {
            manager = getSystemService(ConsumerIrManager.class);
            available = manager != null && manager.hasIrEmitter();
            ranges = available ? manager.getCarrierFrequencies() : null;
        } catch (RuntimeException ignored) {
            manager = null; ranges = null; available = false;
        }
        final ConsumerIrManager device = manager;
        final ConsumerIrManager.CarrierFrequencyRange[] supported = ranges;
        final boolean found = available;
        return new Transport() {
            public boolean available() { return found; }
            public boolean supports(int hz) {
                if (!found || supported == null) return false;
                for (var range : supported)
                    if (hz >= range.getMinFrequency() && hz <= range.getMaxFrequency()) return true;
                return false;
            }
            public void transmit(int hz, int[] pattern) { device.transmit(hz, pattern); }
        };
    }
    private Transport transport;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable advance = this::sendNext;
    private List<SweepPlan.Step> plan = new ArrayList<>();
    private List<Integer> frequencyOptions = new ArrayList<>();
    private Spinner frequencies, interval;
    private Button start, pause, reacted, repeat, reset;
    private TextView sweepStatus;
    private boolean scanning;
    private int cursor, lastIndex = -1, lastHz, activeHz;
    private final List<String> recent = new ArrayList<>();
    private TextView status, position, title, detail, outcome;
    private Button prev, next, nextPower, send, no, beep, changed, copy;
    private Spinner batches;
    private static final String[] BATCHES = {"A", "B", "C", "D"};
    private String batch;
    private int index;
    private boolean busy, sent;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("lab", MODE_PRIVATE);
        for (String event : prefs.getString("recent", "").split("\n"))
            if (!event.isEmpty()) recent.add(event);
        while (recent.size() > 5) recent.remove(0);

        transport = createTransport();

        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(16), dp(20), dp(20));
        scroll.addView(panel);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return insets;
            });
            scroll.requestApplyInsets();
        }
        line(panel, getString(R.string.lab_name), 28);
        status = line(panel, getString(transport.available() ? R.string.ir_ok : R.string.ir_not_ok), 15);
        line(panel, getString(R.string.lab_hint), 16);
        batches = new Spinner(this);
        String[] batchLabels = new String[BATCHES.length];
        for (int i = 0; i < BATCHES.length; i++)
            batchLabels[i] = getString(R.string.lab_batch, BATCHES[i]);
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, batchLabels);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        batches.setAdapter(options);
        batches.setContentDescription(getString(R.string.lab_choose_batch));
        panel.addView(batches);
        position = line(panel, "", 14);
        title = line(panel, "", 24);
        detail = line(panel, "", 17);
        frequencies = new Spinner(this);
        frequencies.setContentDescription(getString(R.string.lab_frequency_choice));
        panel.addView(frequencies);
        frequencies.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int item, long id) {
                if (item >= 0 && item < frequencyOptions.size()) {
                    activeHz = frequencyOptions.get(item);
                    refreshDetails();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        sweepStatus = line(panel, "", 15);
        interval = new Spinner(this);
        ArrayAdapter<String> delays = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
            new String[]{getString(R.string.lab_interval, 3), getString(R.string.lab_interval, 5),
                         getString(R.string.lab_interval, 8)});
        delays.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        interval.setAdapter(delays);
        interval.setSelection(1);
        interval.setContentDescription(getString(R.string.lab_interval_choice));
        panel.addView(interval);
        start = button(panel, R.string.lab_scan_start, this::startScan);
        pause = button(panel, R.string.lab_scan_pause, this::stopScan);
        reacted = button(panel, R.string.lab_scan_reacted, this::markReaction);
        repeat = button(panel, R.string.lab_scan_repeat, this::repeatLast);
        reset = button(panel, R.string.lab_scan_reset, () -> {
            cursor = 0; saveCursor(); refresh();
        });
        send = button(panel, R.string.lab_send, () -> transmit(index, activeHz, false));
        outcome = line(panel, "", 15);
        no = button(panel, R.string.lab_none, () -> result("none"));
        beep = button(panel, R.string.lab_beep, () -> result("beep"));
        changed = button(panel, R.string.lab_changed, () -> result("changed"));
        LinearLayout nav = new LinearLayout(this);
        panel.addView(nav);
        prev = button(nav, R.string.lab_prev, () -> move(-1));
        next = button(nav, R.string.lab_next, () -> move(1));
        nextPower = button(panel, R.string.lab_next_power, () -> {
            int target = nextPowerIndex();
            if (target < trials.size()) move(target - index);
        });
        copy = button(panel, R.string.lab_copy, this::copyResults);
        int selected = Math.max(0, Math.min(BATCHES.length - 1, prefs.getInt("batch", 0)));
        selectBatch(selected);
        batches.setSelection(selected);
        batches.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int item, long id) {
                if (!busy && !scanning && !BATCHES[item].equals(batch)) selectBatch(item);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void selectBatch(int item) {
        stopScan();
        batch = BATCHES[item];
        prefs.edit().putInt("batch", item).apply();
        trials.clear();
        sent = false;
        try { loadBatch(); } catch (IOException | JSONException | IllegalArgumentException e) { trials.clear(); }
        String key = batch.equals("A") ? "index" : "index_" + batch;
        index = Math.max(0, Math.min(trials.size() - 1, prefs.getInt(key, 0)));
        List<SweepPlan.Source> sources = new ArrayList<>();
        for (int i = 0; i < trials.size(); i++) {
            Trial t = trials.get(i);
            sources.add(new SweepPlan.Source(i, t.id(), t.action(), t.signal().frequencyHz));
        }
        plan = SweepPlan.build(sources, transport::supports);
        cursor = Math.max(0, Math.min(plan.size(), prefs.getInt("sweep_next_" + batch, 0)));
        lastIndex = -1;
        String lastId = prefs.getString("last_id_" + batch, "");
        for (int i = 0; i < trials.size(); i++)
            if (trials.get(i).id().equals(lastId)) lastIndex = i;
        lastHz = prefs.getInt("last_hz_" + batch, 0);
        chooseFrequency(lastIndex == index ? lastHz : 0);
        showSavedResult();
        refresh();
    }

    private InputStream openBatch() throws IOException {
        if (batch.equals("A")) return getAssets().open("ir/batch-a.json");
        InputStream encoded = getAssets().open("ir/batch-" + batch.toLowerCase(java.util.Locale.ROOT) + ".json.gz.b64");
        Base64InputStream decoded = new Base64InputStream(encoded, Base64.DEFAULT);
        try { return new GZIPInputStream(decoded); }
        catch (IOException e) { decoded.close(); throw e; }
    }

    private void loadBatch() throws IOException, JSONException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = openBatch()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) != -1; ) bytes.write(buffer, 0, n);
        }
        JSONArray array = new JSONArray(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.getJSONObject(i);
            String id = obj.getString("id"), action = obj.getString("action");
            if (!ids.add(id) || !(action.equals("ON") || action.equals("OFF") || action.equals("TOGGLE")))
                throw new IllegalArgumentException("Invalid trial: " + id);
            JSONArray durations = obj.getJSONArray("us");
            int[] pattern = new int[durations.length()];
            for (int j = 0; j < pattern.length; j++) pattern[j] = durations.getInt(j);
            trials.add(new Trial(id, obj.getString("family"), action, new IrSignal(obj.getInt("hz"), pattern)));
        }
    }

    private void chooseFrequency(int preferred) {
        if (trials.isEmpty()) return;
        frequencyOptions = SweepPlan.frequencies(trials.get(index).signal().frequencyHz, transport::supports);
        List<String> labels = new ArrayList<>();
        for (int hz : frequencyOptions) labels.add(hz + " Hz");
        ArrayAdapter<String> options = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        frequencies.setAdapter(options);
        int item = Math.max(0, frequencyOptions.indexOf(preferred));
        activeHz = frequencyOptions.isEmpty() ? 0 : frequencyOptions.get(item);
        if (!frequencyOptions.isEmpty()) frequencies.setSelection(item);
    }

    private void refresh() {
        boolean available = !trials.isEmpty();
        boolean idle = !busy && !scanning;
        batches.setEnabled(idle); frequencies.setEnabled(idle); interval.setEnabled(idle);
        start.setEnabled(idle && cursor < plan.size());
        pause.setEnabled(scanning);
        reacted.setEnabled(scanning || lastIndex >= 0);
        repeat.setEnabled(idle && lastIndex >= 0);
        reset.setEnabled(idle && !plan.isEmpty() && cursor > 0);
        nextPower.setEnabled(idle && nextPowerIndex() < trials.size());
        send.setEnabled(available && transport.available() && activeHz > 0 && idle);
        prev.setEnabled(idle && index > 0);
        next.setEnabled(idle && index + 1 < trials.size());
        no.setEnabled(sent && idle); beep.setEnabled(sent && idle); changed.setEnabled(sent && idle);
        copy.setEnabled(available && idle);
        if (!available) { title.setText(R.string.lab_bad_batch); position.setText(""); detail.setText(""); return; }
        position.setText(getString(R.string.lab_position, batch, index + 1, trials.size()));
        title.setText(trials.get(index).id() + " · " + trials.get(index).family());
        refreshDetails();
        sweepStatus.setText(plan.isEmpty() ? getString(R.string.lab_no_frequencies)
            : getString(scanning ? R.string.lab_scan_progress : R.string.lab_scan_ready,
                        cursor, plan.size()));
        if (scanning) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void refreshDetails() {
        if (trials.isEmpty()) return;
        int action = switch (trials.get(index).action()) {
            case "ON" -> R.string.lab_on;
            case "OFF" -> R.string.lab_off;
            default -> R.string.lab_toggle;
        };
        detail.setText(getString(R.string.lab_details, getString(action), activeHz));
    }

    private void saveCursor() {
        if (batch != null) prefs.edit().putInt("sweep_next_" + batch, cursor).apply();
    }

    private void startScan() {
        if (busy || scanning || cursor >= plan.size()) return;
        scanning = true;
        sent = false;
        sendNext();
    }

    private void sendNext() {
        if (!scanning || busy || isFinishing() || isDestroyed()) return;
        if (cursor >= plan.size()) {
            stopScan();
            outcome.setText(R.string.lab_scan_finished);
            return;
        }
        SweepPlan.Step step = plan.get(cursor);
        transmit(step.index(), step.hz(), true);
    }

    private void stopScan() {
        scanning = false;
        handler.removeCallbacks(advance);
        if (pause != null) refresh();
    }

    private void markReaction() {
        stopScan();
        // The in-flight transmission becomes the candidate before it starts.
        // Pausing cannot truncate a ConsumerIrManager.transmit already in progress.
        if (lastIndex < 0) return;
        String key = trials.get(lastIndex).id() + "@" + lastHz;
        prefs.edit().putString("reaction_" + key, trials.get(lastIndex).family()).apply();
        outcome.setText(getString(R.string.lab_candidate, key));
        refresh();
    }

    private void repeatLast() {
        if (busy || scanning || lastIndex < 0) return;
        transmit(lastIndex, lastHz, false);
    }

    private int nextPowerIndex() {
        int target = index + 1;
        while (target < trials.size() && trials.get(target).action().equals("OFF")) target++;
        return target;
    }

    private void move(int delta) {
        if (busy || scanning || index + delta < 0 || index + delta >= trials.size()) return;
        index += delta;
        sent = false;
        prefs.edit().putInt(batch.equals("A") ? "index" : "index_" + batch, index).apply();
        chooseFrequency(0);
        showSavedResult();
        refresh();
    }

    private void showSavedResult() {
        if (!trials.isEmpty()) outcome.setText(resultLabel(prefs.getString(trials.get(index).id(), "")));
    }

    private CharSequence resultLabel(String result) {
        return switch (result) {
            case "none" -> getString(R.string.lab_none);
            case "beep" -> getString(R.string.lab_beep);
            case "changed" -> getString(R.string.lab_changed);
            default -> "";
        };
    }

    private void transmit(int target, int hz, boolean automatic) {
        if (busy || !transport.available() || target < 0 || target >= trials.size()) return;
        if (!transport.supports(hz)) {
            stopScan(); outcome.setText(R.string.lab_frequency); return;
        }
        index = target;
        Trial t = trials.get(index);
        activeHz = hz;
        chooseFrequency(hz);
        lastIndex = index; lastHz = hz;
        sent = false; busy = true;
        prefs.edit().putInt(batch.equals("A") ? "index" : "index_" + batch, index)
            .putString("last_id_" + batch, t.id()).putInt("last_hz_" + batch, hz).apply();
        status.setText(R.string.lab_sending);
        outcome.setText("");
        refresh();
        worker.execute(() -> {
            boolean success;
            try { transport.transmit(hz, t.signal().patternUs()); success = true; }
            catch (RuntimeException e) { success = false; }
            final boolean ok = success;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy = false;
                sent = ok;
                status.setText(ok ? R.string.ir_ok : R.string.ir_not_ok);
                if (ok) {
                    String event = t.id() + " @ " + hz + " Hz";
                    recent.add(event);
                    while (recent.size() > 5) recent.remove(0);
                    StringBuilder history = new StringBuilder();
                    for (String item : recent) history.append(item).append('\n');
                    prefs.edit().putString("recent", history.toString()).apply();
                    if (automatic) { cursor++; saveCursor(); }
                    if (prefs.contains("reaction_" + t.id() + "@" + hz))
                        outcome.setText(getString(R.string.lab_candidate, event));
                    else outcome.setText(R.string.lab_sent);
                } else {
                    stopScan(); outcome.setText(R.string.lab_error);
                    lastIndex = -1;
                    prefs.edit().remove("last_id_" + batch).apply();
                }
                refresh();
                if (automatic && scanning) {
                    // Observation time starts after transmit returns.
                    int seconds = new int[]{3, 5, 8}[interval.getSelectedItemPosition()];
                    handler.postDelayed(advance, seconds * 1000L);
                }
            });
        });
    }

    private void result(String value) {
        if (!sent || busy || scanning || lastIndex < 0) return;
        prefs.edit().putString(trials.get(lastIndex).id(), value)
            .putString("result_" + trials.get(lastIndex).id() + "@" + lastHz, value).apply();
        outcome.setText(resultLabel(value));
        sent = false;
        refresh();
    }

    private void copyResults() {
        StringBuilder report = new StringBuilder("Hent IR Lab · ").append(batch).append(" · ").append(Build.MODEL).append('\n');
        int count = 0;
        for (Trial t : trials) {
            String value = prefs.getString(t.id(), "");
            if (!value.isEmpty()) {
                report.append(t.id()).append(" · ").append(t.family()).append(" · ").append(resultLabel(value)).append('\n');
                count++;
            }
        }
        report.append("Sweep ").append(cursor).append('/').append(plan.size()).append('\n');
        for (var entry : prefs.getAll().entrySet()) {
            if (entry.getKey().startsWith("reaction_") || entry.getKey().startsWith("result_")) {
                report.append(entry.getKey()).append(" · ").append(entry.getValue()).append('\n');
                count++;
            }
        }
        String history = prefs.getString("recent", "");
        if (!history.isEmpty()) {
            report.append("Recent transmissions (not confirmed):\n").append(history).append('\n');
            count++;
        }
        if (count == 0) { Toast.makeText(this, R.string.lab_empty, Toast.LENGTH_SHORT).show(); return; }
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.lab_name), report.toString()));
            Toast.makeText(this, R.string.lab_copied, Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onPause() { stopScan(); super.onPause(); }
    @Override protected void onDestroy() { stopScan(); worker.shutdown(); super.onDestroy(); }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private TextView line(LinearLayout parent, String text, int size) {
        TextView label = new TextView(this);
        label.setText(text); label.setTextSize(size); label.setPadding(0, dp(6), 0, dp(6));
        parent.addView(label);
        return label;
    }

    private Button button(LinearLayout parent, int label, Runnable action) {
        Button button = new Button(this);
        button.setText(label); button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        parent.addView(button, parent.getOrientation() == LinearLayout.VERTICAL
            ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }
}
