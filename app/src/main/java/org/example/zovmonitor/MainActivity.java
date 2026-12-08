package org.example.zovmonitor;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Experimental ZOV BLE companion. Never use as a sole or certified safety warning device.
 * It uses BLE advertisements from the selected device, not the phone's RF receiver.
 * Foreground-only scan (the activity must remain open).
 */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 10;
    private static final int REQ_EXPORT = 11;
    private static final int MAX_PACKETS = 5000;
    private static final long SIGNAL_EXPIRES_MS = 5000;
    private static final long SAME_KIND_GAP_MS = 10000;
    private static final long SAME_SIGNAL_GAP_MS = 20000;

    private BluetoothLeScanner scanner;
    private boolean scanning;
    private final StringBuilder log = new StringBuilder();
    private final Map<String, Long> lastSpoken = new HashMap<>();
    private final Map<String, Long> lastSpokenKind = new HashMap<>();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private TextView appSummary;
    private TextView statusView;
    private TextView voiceStatus;
    private TextView countersView;
    private TextView recentView;
    private SignalCard digCard;
    private SignalCard fpvCard;
    private Button startBtn;
    private TextToSpeech tts;
    private boolean voiceReady = false;

    private int threshold = 1;
    private boolean voiceEnabled = true;
    private boolean toneEnabled = true;

    private int count = 0, changes = 0, events = 0;
    private byte[] lastPacket;
    private long lastRender = 0;
    private String latestLine = "Пакетов пока нет.";
    private SignalParser.Signal dig, fpv;
    private long lastDigTime = 0, lastFpvTime = 0;

    private final Runnable freshnessTick = new Runnable() {
        @Override public void run() {
            render();
            uiHandler.postDelayed(this, 1000);
        }
    };

    private final ScanCallback cb = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            runOnUiThread(() -> handleResult(result));
        }
        @Override public void onBatchScanResults(List<ScanResult> results) {
            runOnUiThread(() -> { for (ScanResult r : results) handleResult(r); });
        }
        @Override public void onScanFailed(int code) {
            runOnUiThread(() -> {
                scanning = false;
                statusView.setText("Ошибка BLE-сканирования: " + code);
                startBtn.setText("Начать поиск");
            });
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(buildUi());
        setupTts();
        loadPrefs();
        uiHandler.post(freshnessTick);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        loadPrefs();
        render();
    }

    private ScrollView buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B1220"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(28));
        scroll.addView(root);

        TextView title = label("ZOV Monitor", 26, Color.WHITE, true);
        root.addView(title);
        root.addView(label("Поиск и частоты на главной. Настройки вынесены отдельно.", 14,
                Color.parseColor("#A8B6CC"), false));

        LinearLayout topActions = new LinearLayout(this);
        topActions.setOrientation(LinearLayout.HORIZONTAL);
        topActions.setGravity(Gravity.CENTER_VERTICAL);
        topActions.addView(space(0), new LinearLayout.LayoutParams(0, 1, 1f));
        Button settingsBtn = actionButton("Настройки", Color.parseColor("#243149"), Color.WHITE);
        settingsBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        topActions.addView(settingsBtn);
        root.addView(topActions);

        appSummary = label("", 14, Color.parseColor("#D7E2F0"), false);
        root.addView(appSummary);

        LinearLayout searchCard = card(Color.parseColor("#141E30"));
        root.addView(searchCard);
        searchCard.addView(sectionTitle("Поиск"));
        statusView = label("Готов к запуску", 15, Color.WHITE, true);
        searchCard.addView(statusView);
        searchCard.addView(label("Сканирование работает при открытом экране приложения. Источник данных — BLE-пакеты ZOV.",
                13, Color.parseColor("#A8B6CC"), false));

        LinearLayout buttonRow = new LinearLayout(this);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        buttonRow.setPadding(0, dp(12), 0, 0);
        startBtn = actionButton("Начать поиск", Color.parseColor("#42F57B"), Color.BLACK);
        startBtn.setOnClickListener(v -> { if (scanning) stopScan(); else startScan(); });
        LinearLayout.LayoutParams primaryLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        buttonRow.addView(startBtn, primaryLp);
        Button testBtn = actionButton("Тест голоса", Color.parseColor("#243149"), Color.WHITE);
        testBtn.setOnClickListener(v -> speak("Цифровой сигнал. Частота 5834 мегагерца. Уровень сигнала 8 из 31."));
        LinearLayout.LayoutParams secondaryLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        secondaryLp.leftMargin = dp(8);
        buttonRow.addView(testBtn, secondaryLp);
        searchCard.addView(buttonRow);

        voiceStatus = label("Голос: инициализация...", 13, Color.parseColor("#A8B6CC"), false);
        voiceStatus.setPadding(0, dp(10), 0, 0);
        searchCard.addView(voiceStatus);

        digCard = createSignalCard("DIG / Цифровой", Color.parseColor("#46A7FF"));
        fpvCard = createSignalCard("FPV", Color.parseColor("#FFAA4D"));
        root.addView(digCard.root);
        root.addView(fpvCard.root);

        LinearLayout infoCard = card(Color.parseColor("#141E30"));
        root.addView(infoCard);
        infoCard.addView(sectionTitle("Статистика и журнал"));
        countersView = label("", 13, Color.parseColor("#D7E2F0"), false);
        infoCard.addView(countersView);
        recentView = label("", 12, Color.parseColor("#A8B6CC"), false);
        recentView.setTextIsSelectable(true);
        recentView.setPadding(0, dp(10), 0, dp(10));
        infoCard.addView(recentView);

        LinearLayout toolsRow = new LinearLayout(this);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = actionButton("Сохранить журнал", Color.parseColor("#243149"), Color.WHITE);
        saveBtn.setOnClickListener(v -> exportLog());
        Button clearBtn = actionButton("Очистить", Color.parseColor("#3A1820"), Color.WHITE);
        clearBtn.setOnClickListener(v -> clearLog());
        toolsRow.addView(saveBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clearLp.leftMargin = dp(8);
        toolsRow.addView(clearBtn, clearLp);
        infoCard.addView(toolsRow);

        root.addView(label("Важно: шкала 1–31 пока экспериментальная, вычисляется как целая часть от (код / 100). Приложение не заменяет штатные средства предупреждения.", 12, Color.parseColor("#8DA2BE"), false));
        return scroll;
    }

    private void loadPrefs() {
        threshold = AppPrefs.getThreshold(this);
        voiceEnabled = AppPrefs.isVoiceEnabled(this);
        toneEnabled = AppPrefs.isToneEnabled(this);
        String mac = AppPrefs.getMac(this);
        appSummary.setText("Устройство: " + mac + "   •   Порог: " + threshold + "/31   •   Голос: " + (voiceEnabled ? "вкл" : "выкл"));
    }

    private void setupTts() {
        tts = new TextToSpeech(getApplicationContext(), result -> runOnUiThread(() -> {
            if (result != TextToSpeech.SUCCESS || tts == null) {
                voiceReady = false;
                voiceStatus.setText("Голос: TTS не запустился. Установи синтез речи на телефоне.");
                return;
            }
            int language = tts.setLanguage(new Locale("ru", "RU"));
            voiceReady = language != TextToSpeech.LANG_MISSING_DATA && language != TextToSpeech.LANG_NOT_SUPPORTED;
            tts.setSpeechRate(0.93f);
            voiceStatus.setText(voiceReady ? "Голос: русский TTS готов" : "Голос: установи русский голос в настройках синтеза речи");
        }));
    }

    private void speak(String message) {
        if (!voiceEnabled) return;
        if (tts == null || !voiceReady) {
            voiceStatus.setText("Голос не готов: проверь настройки синтеза речи Android");
            return;
        }
        tts.speak(message, TextToSpeech.QUEUE_ADD, null, "zov-" + SystemClock.elapsedRealtime());
    }

    private boolean havePermissions() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void startScan() {
        if (!havePermissions()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERMS);
            return;
        }
        String mac = AppPrefs.getMac(this).trim().toUpperCase(Locale.ROOT);
        if (!mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}")) {
            Toast.makeText(this, "Проверь Bluetooth-адрес в настройках", Toast.LENGTH_LONG).show();
            return;
        }
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            statusView.setText("Включи Bluetooth в настройках телефона");
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            statusView.setText("BLE-сканер недоступен");
            return;
        }
        List<ScanFilter> filters = new ArrayList<>();
        filters.add(new ScanFilter.Builder().setDeviceAddress(mac).build());
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .build();
        try {
            scanner.startScan(filters, settings, cb);
            scanning = true;
            startBtn.setText("Остановить поиск");
            statusView.setText("Идёт поиск сигналов... оставь экран приложения открытым");
        } catch (SecurityException | IllegalArgumentException e) {
            statusView.setText("Не удалось запустить: " + e.getMessage());
        }
    }

    private void stopScan() {
        if (scanner != null && havePermissions()) {
            try { scanner.stopScan(cb); } catch (SecurityException ignored) {}
        }
        scanning = false;
        startBtn.setText("Начать поиск");
        statusView.setText("Поиск остановлен");
        dig = null; fpv = null;
        render();
    }

    private void handleResult(ScanResult r) {
        if (!scanning || r == null || r.getScanRecord() == null) return;
        byte[] raw = r.getScanRecord().getBytes();
        if (raw == null) return;
        count++;
        boolean changed = lastPacket != null && !Arrays.equals(lastPacket, raw);
        if (changed) changes++;
        lastPacket = Arrays.copyOf(raw, raw.length);
        SignalParser.Signal signal = SignalParser.parseAdvertisement(raw);
        long now = SystemClock.elapsedRealtime();
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(new Date());
        String decoded = signal == null ? "не распознан" : signal.label();
        latestLine = stamp + " | BLE RSSI " + r.getRssi() + " dBm | " + decoded + (changed ? " | CHANGE" : "");
        log.append(latestLine).append(" | ").append(toHex(raw)).append('\n');
        if (count > MAX_PACKETS) {
            int end = log.indexOf("\n");
            if (end >= 0) log.delete(0, end + 1);
        }
        if (signal != null) {
            if ("DIG".equals(signal.kind)) { dig = signal; lastDigTime = now; }
            else { fpv = signal; lastFpvTime = now; }
            if (signal.level >= threshold && signal.level <= 31) {
                String key = signal.kind + ":" + signal.frequencyMHz;
                long last = lastSpoken.getOrDefault(key, -SAME_SIGNAL_GAP_MS);
                long kindLast = lastSpokenKind.getOrDefault(signal.kind, -SAME_KIND_GAP_MS);
                if (now - kindLast >= SAME_KIND_GAP_MS && now - last >= SAME_SIGNAL_GAP_MS) {
                    events++;
                    lastSpokenKind.put(signal.kind, now);
                    lastSpoken.put(key, now);
                    if (toneEnabled) {
                        try {
                            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90);
                            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 200);
                            uiHandler.postDelayed(tone::release, 360);
                        } catch (RuntimeException ignored) {}
                    }
                    speak(signal.spoken());
                    log.append("VOICE_EVENT | ").append(stamp).append(" | ").append(signal.spoken()).append('\n');
                }
            }
        }
        if (now - lastRender > 250) { lastRender = now; render(); }
    }

    private void render() {
        long now = SystemClock.elapsedRealtime();
        renderSignalCard(digCard, "DIG / Цифровой", dig, now - lastDigTime <= SIGNAL_EXPIRES_MS);
        renderSignalCard(fpvCard, "FPV", fpv, now - lastFpvTime <= SIGNAL_EXPIRES_MS);
        countersView.setText("Пакетов: " + count + "   •   Изменений: " + changes + "   •   Голосовых событий: " + events +
                "\nBLE RSSI — это сила связи телефона с ZOV, а не уровень сигнала дрона.");
        recentView.setText("Последний пакет:\n" + latestLine);
    }

    private void renderSignalCard(SignalCard card, String title, SignalParser.Signal signal, boolean fresh) {
        card.title.setText(title + (fresh ? " • активен" : " • ожидание"));
        if (signal != null && fresh) {
            card.freq.setText(signal.frequencyMHz + " МГц");
            card.level.setText(signal.level >= 1 ? (signal.level + " / 31") : "? / 31");
            card.code.setText("Код ZOV: " + signal.rawValue);
            card.state.setText(signal.kind.equals("DIG") ? "Цифровой сигнал обнаружен" : "FPV-сигнал обнаружен");
        } else {
            card.freq.setText("—");
            card.level.setText("—");
            card.code.setText("Код ZOV: —");
            card.state.setText("Нет свежих данных");
        }
    }

    private void clearLog() {
        log.setLength(0);
        count = 0; changes = 0; events = 0; lastPacket = null;
        lastSpoken.clear(); lastSpokenKind.clear();
        dig = null; fpv = null; lastDigTime = 0; lastFpvTime = 0;
        latestLine = "Пакетов пока нет.";
        render();
    }

    private void exportLog() {
        if (log.length() == 0) {
            Toast.makeText(this, "Журнал пуст", Toast.LENGTH_SHORT).show(); return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.setType("text/plain");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_TITLE, "zov-ble-v15-redesign-" + System.currentTimeMillis() + ".txt");
        startActivityForResult(i, REQ_EXPORT);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            try (OutputStream s = getContentResolver().openOutputStream(uri)) {
                if (s == null) throw new Exception("Не удалось открыть файл");
                String header = "ZOV Monitor v1.5 REDESIGN experimental BLE log. Not a reliable drone detection system.\n"
                        + "Level inference = integer(rawValue/100); not validated by manufacturer.\n"
                        + "Address: " + AppPrefs.getMac(this) + "\nPackets: " + count + "\n\n";
                s.write(header.getBytes(StandardCharsets.UTF_8));
                s.write(log.toString().getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Журнал сохранён", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Ошибка экспорта: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == REQ_PERMS) {
            if (havePermissions()) startScan();
            else statusView.setText("Разреши доступ к устройствам поблизости");
        }
    }

    @Override protected void onStop() {
        super.onStop();
        if (scanning) stopScan();
    }

    @Override protected void onDestroy() {
        uiHandler.removeCallbacks(freshnessTick);
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        super.onDestroy();
    }

    private SignalCard createSignalCard(String title, int accent) {
        LinearLayout card = card(Color.parseColor("#141E30"));
        TextView t = label(title, 18, Color.WHITE, true);
        TextView state = label("Ожидание данных", 13, Color.parseColor("#A8B6CC"), false);
        state.setPadding(0, dp(4), 0, dp(10));
        card.addView(t);
        card.addView(state);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView freq = bigValue("—", accent);
        TextView level = bigValue("—", Color.WHITE);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(freq, lp1);
        row.addView(level, lp2);
        card.addView(row);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.HORIZONTAL);
        TextView l1 = label("Частота", 12, Color.parseColor("#8DA2BE"), false);
        TextView l2 = label("Уровень", 12, Color.parseColor("#8DA2BE"), false);
        labels.addView(l1, lp1);
        labels.addView(l2, lp2);
        card.addView(labels);

        TextView code = label("Код ZOV: —", 12, Color.parseColor("#D7E2F0"), false);
        code.setPadding(0, dp(10), 0, 0);
        card.addView(code);
        SignalCard item = new SignalCard();
        item.root = card; item.title = t; item.state = state; item.freq = freq; item.level = level; item.code = code;
        return item;
    }

    private LinearLayout card(int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(18));
        box.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        box.setLayoutParams(lp);
        return box;
    }

    private Button actionButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(fg);
        b.setAllCaps(false);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(14));
        b.setBackground(d);
        return b;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private TextView sectionTitle(String text) {
        TextView v = label(text, 17, Color.WHITE, true);
        v.setPadding(0, 0, 0, dp(6));
        return v;
    }

    private TextView bigValue(String text, int color) {
        return label(text, 28, color, true);
    }

    private TextView space(int heightDp) {
        TextView t = new TextView(this);
        t.setHeight(dp(heightDp));
        return t;
    }

    private int dp(int d) {
        return Math.round(d * getResources().getDisplayMetrics().density);
    }

    private static String toHex(byte[] bytes) {
        char[] chars = "0123456789ABCDEF".toCharArray();
        StringBuilder b = new StringBuilder(bytes.length * 2);
        for (byte x : bytes) b.append(chars[(x >>> 4) & 15]).append(chars[x & 15]);
        return b.toString();
    }

    private static final class SignalCard {
        LinearLayout root;
        TextView title;
        TextView state;
        TextView freq;
        TextView level;
        TextView code;
    }
}
