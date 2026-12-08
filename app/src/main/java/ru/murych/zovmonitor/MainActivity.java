package ru.murych.zovmonitor;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ZOV Monitor v2 - BLE monitor for manufacturer data 0x31A2 observed in logs.
 * EXPERIMENTAL: no military/safety-critical classification is claimed.
 * It monitors the detector's BLE advertisements; it does not detect RF itself.
 */
public class MainActivity extends Activity {
    private static final int REQUEST_BLE = 311;
    private static final int ZOV_MANUFACTURER = 0x31A2;
    private static final Pattern SIGNAL = Pattern.compile("(DIG|FPV)\\s+(\\d{3,5})\\s+(\\d{1,5})");
    private WebView web;
    private BluetoothLeScanner scanner;
    private BluetoothAdapter adapter;
    private boolean scanning;
    private TextToSpeech tts;
    private boolean voiceReady;
    private ToneGenerator tone;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(0xFF0B121C);
        getWindow().setNavigationBarColor(0xFF0B121C);
        web = new WebView(this);
        web.setBackgroundColor(0xFF0B121C);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !url.startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new NativeBridge(), "ZovNative");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        tts = new TextToSpeech(this, status -> {
            voiceReady = (status == TextToSpeech.SUCCESS);
            if (voiceReady) tts.setLanguage(new Locale("ru", "RU"));
        });
        try { tone = new ToneGenerator(AudioManager.STREAM_ALARM, 90); }
        catch (RuntimeException ignored) { tone = null; }
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        ensurePermissionsAndScan();
    }

    @Override protected void onPause() {
        stopScanning();
        web.onPause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopScanning();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        if (tone != null) tone.release();
        web.removeJavascriptInterface("ZovNative");
        web.destroy();
        super.onDestroy();
    }

    private void ensurePermissionsAndScan() {
        ArrayList<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (!missing.isEmpty()) {
            pushStatus("permission", "Разрешите Bluetooth и геолокацию для BLE-поиска");
            requestPermissions(missing.toArray(new String[0]), REQUEST_BLE);
        } else startScanning();
    }

    @Override public void onRequestPermissionsResult(int req, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(req, permissions, results);
        if (req == REQUEST_BLE) {
            boolean allowed = results.length > 0;
            for (int result : results) allowed &= result == PackageManager.PERMISSION_GRANTED;
            if (allowed) startScanning();
            else pushStatus("permission", "Разрешения не выданы — BLE-поиск остановлен");
        }
    }

    private final ScanCallback callback = new ScanCallback() {
        @Override public void onScanResult(int callbackType, ScanResult result) {
            if (result == null) return;
            ScanRecord record = result.getScanRecord();
            if (record == null) return;
            // Observed AD structure: FF A2 31 02 00 'DIG 5839 872', or 01 00 'FPV ...'
            byte[] manufacturerData = record.getManufacturerSpecificData(ZOV_MANUFACTURER);
            if (manufacturerData == null) return;
            String payload = new String(manufacturerData, StandardCharsets.ISO_8859_1);
            Matcher match = SIGNAL.matcher(payload);
            if (!match.find()) return;
            try {
                JSONObject event = new JSONObject();
                event.put("type", match.group(1));
                event.put("frequency", Integer.parseInt(match.group(2)));
                event.put("raw", Integer.parseInt(match.group(3)));
                event.put("bleRssi", result.getRssi());
                event.put("at", System.currentTimeMillis());
                event.put("verified", false);
                String json = event.toString();
                runOnUiThread(() -> sendJs("window.zovBleReceived && window.zovBleReceived(" + json + ")"));
            } catch (Exception ignored) { /* Drop malformed packet, never crash scan callback. */ }
        }
        @Override public void onScanFailed(int code) {
            scanning = false;
            pushStatus("error", "Ошибка BLE-сканирования: " + code);
        }
    };

    private void startScanning() {
        if (scanning) return;
        try {
            BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) { pushStatus("error", "Bluetooth LE недоступен"); return; }
            if (!adapter.isEnabled()) { pushStatus("off", "Включите Bluetooth"); return; }
            scanner = adapter.getBluetoothLeScanner();
            if (scanner == null) { pushStatus("error", "BLE-сканер недоступен"); return; }
            scanner.startScan(callback);
            scanning = true;
            pushStatus("scan", "Сканирование BLE-пакетов детектора ZOV");
        } catch (SecurityException exception) {
            pushStatus("permission", "Нет доступа к Bluetooth — проверьте разрешения");
        } catch (RuntimeException exception) {
            pushStatus("error", "Не удалось начать сканирование");
        }
    }

    private void stopScanning() {
        if (!scanning) return;
        try { if (scanner != null) scanner.stopScan(callback); }
        catch (Exception ignored) { }
        scanning = false;
        pushStatus("paused", "Сканирование приостановлено");
    }

    private void pushStatus(String status, String label) {
        String js = "window.zovStatus && window.zovStatus(" + JSONObject.quote(status) + "," + JSONObject.quote(label) + ")";
        runOnUiThread(() -> sendJs(js));
    }

    private void sendJs(String command) {
        if (web != null) web.evaluateJavascript(command, null);
    }

    private final class NativeBridge {
        @JavascriptInterface public void reconnect() {
            runOnUiThread(() -> { stopScanning(); ensurePermissionsAndScan(); });
        }
        @JavascriptInterface public void announce(String words) {
            if (words == null || words.length() == 0 || words.length() > 320) return;
            runOnUiThread(() -> {
                if (tts != null && voiceReady)
                    tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "zov-event");
            });
        }
        @JavascriptInterface public void alarm(boolean vibrate) {
            runOnUiThread(() -> {
                if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 200);
                if (vibrate) {
                    Vibrator motor = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                    if (motor != null && motor.hasVibrator())
                        motor.vibrate(VibrationEffect.createOneShot(180, VibrationEffect.DEFAULT_AMPLITUDE));
                }
            });
        }
        @JavascriptInterface public void shareLog(String report) {
            if (report == null) return;
            String safe = report.length() > 900000 ? report.substring(0, 900000) : report;
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_TEXT, safe);
                startActivity(Intent.createChooser(intent, "Экспорт журнала ZOV Monitor"));
            });
        }
    }
}
