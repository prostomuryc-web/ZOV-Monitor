package org.example.zovmonitor;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class SettingsActivity extends Activity {
    private EditText macField;
    private TextView thresholdLabel;
    private Switch voiceSwitch, toneSwitch;
    private int threshold;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        threshold = AppPrefs.getThreshold(this);
        setContentView(buildUi());
    }

    private ScrollView buildUi() {
        int bg = Color.parseColor("#0B1220");
        int card = Color.parseColor("#141E30");
        int text = Color.parseColor("#F3F7FC");
        int sub = Color.parseColor("#A8B6CC");
        int accent = Color.parseColor("#42F57B");

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(30));
        scroll.addView(root);

        TextView title = text("Настройки ZOV Monitor", 24, text, true);
        root.addView(title);
        root.addView(text("Отдельно вынесенные параметры сканирования и оповещений.", 14, sub, false));

        LinearLayout cardBox = card(card);
        root.addView(cardBox);

        cardBox.addView(text("Bluetooth-адрес ZOV", 16, text, true));
        macField = new EditText(this);
        macField.setText(AppPrefs.getMac(this));
        macField.setSingleLine(true);
        macField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        macField.setTextColor(text);
        macField.setHintTextColor(sub);
        macField.setPadding(dp(14), dp(12), dp(14), dp(12));
        macField.setBackground(fieldBg());
        cardBox.addView(macField, matchWrap());

        cardBox.addView(space(10));
        thresholdLabel = text("Порог оповещения: " + threshold + " / 31", 16, text, true);
        cardBox.addView(thresholdLabel);
        SeekBar bar = new SeekBar(this);
        bar.setMax(30);
        bar.setProgress(threshold - 1);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                threshold = progress + 1;
                thresholdLabel.setText("Порог оповещения: " + threshold + " / 31");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        cardBox.addView(bar, matchWrap());

        cardBox.addView(space(6));
        voiceSwitch = new Switch(this);
        voiceSwitch.setText("Голосовые оповещения");
        voiceSwitch.setTextColor(text);
        voiceSwitch.setChecked(AppPrefs.isVoiceEnabled(this));
        cardBox.addView(voiceSwitch, matchWrap());

        toneSwitch = new Switch(this);
        toneSwitch.setText("Звуковой сигнал перед голосом");
        toneSwitch.setTextColor(text);
        toneSwitch.setChecked(AppPrefs.isToneEnabled(this));
        cardBox.addView(toneSwitch, matchWrap());

        cardBox.addView(space(10));
        Button save = button("Сохранить", accent, Color.BLACK);
        save.setOnClickListener(v -> saveAndFinish());
        cardBox.addView(save, matchWrap());

        Button reset = button("Сбросить по умолчанию", Color.parseColor("#243149"), text);
        reset.setOnClickListener(v -> {
            AppPrefs.reset(this);
            macField.setText(AppPrefs.DEFAULT_MAC);
            threshold = AppPrefs.DEFAULT_THRESHOLD;
            thresholdLabel.setText("Порог оповещения: " + threshold + " / 31");
            voiceSwitch.setChecked(true);
            toneSwitch.setChecked(true);
            Toast.makeText(this, "Сброшено по умолчанию", Toast.LENGTH_SHORT).show();
        });
        cardBox.addView(space(8));
        cardBox.addView(reset, matchWrap());

        root.addView(space(12));
        root.addView(text("Splash-экран и новая иконка уже включены в проект.", 13, sub, false));
        return scroll;
    }

    private void saveAndFinish() {
        String mac = macField.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!mac.matches("[0-9A-F]{2}(:[0-9A-F]{2}){5}")) {
            Toast.makeText(this, "Проверь Bluetooth-адрес", Toast.LENGTH_LONG).show();
            return;
        }
        AppPrefs.setMac(this, mac);
        AppPrefs.setThreshold(this, threshold);
        AppPrefs.setVoiceEnabled(this, voiceSwitch.isChecked());
        AppPrefs.setToneEnabled(this, toneSwitch.isChecked());
        Toast.makeText(this, "Настройки сохранены", Toast.LENGTH_SHORT).show();
        finish();
    }

    private LinearLayout card(int color) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(18));
        box.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        box.setLayoutParams(lp);
        return box;
    }

    private GradientDrawable fieldBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor("#101826"));
        d.setStroke(dp(1), Color.parseColor("#243149"));
        d.setCornerRadius(dp(14));
        return d;
    }

    private Button button(String title, int bg, int fg) {
        Button b = new Button(this);
        b.setText(title);
        b.setTextColor(fg);
        GradientDrawable d = new GradientDrawable();
        d.setColor(bg);
        d.setCornerRadius(dp(14));
        b.setBackground(d);
        b.setAllCaps(false);
        return b;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private TextView space(int dp) {
        TextView t = new TextView(this);
        t.setHeight(this.dp(dp));
        return t;
    }

    private int dp(int d) {
        return Math.round(d * getResources().getDisplayMetrics().density);
    }
}
