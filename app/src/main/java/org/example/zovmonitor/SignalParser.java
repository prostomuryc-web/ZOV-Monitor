package org.example.zovmonitor;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * EXPERIMENTAL reader for observed ZOV BLE advertising frames.
 * Does not establish that a real UAV is present, nor does it retrieve historic device logs.
 * Source of the tentative 1..31 level is the third ASCII field / 100, NOT BLE RSSI.
 */
public final class SignalParser {
    private static final Pattern PAYLOAD = Pattern.compile("^(DIG|FPV)\\s+(\\d{3,5})\\s+(\\d{1,6})$");
    private static final int ZOV_MANUFACTURER = 0x31A2; // AD manufacturer ID bytes A2 31 in observed packets

    public static final class Signal {
        public final String kind;
        public final int frequencyMHz;
        public final int rawValue;
        public final int level; // 1..31, or -1 if invalid/undecodable
        public Signal(String kind, int frequencyMHz, int rawValue, int level) {
            this.kind = kind;
            this.frequencyMHz = frequencyMHz;
            this.rawValue = rawValue;
            this.level = level;
        }
        public String spoken() {
            String prefix = kind.equals("DIG") ? "Цифровой сигнал" : "Эф-пэ-вэ сигнал";
            return prefix + ". Частота " + frequencyMHz + " мегагерц. Уровень сигнала " + level + " из 31.";
        }
        public String label() {
            return kind + "   " + frequencyMHz + " МГц   " + (level >= 1 ? level + "/31" : "уровень неизвестен")
                    + "   (код " + rawValue + ")";
        }
    }

    private SignalParser() {}

    public static Signal parseAdvertisement(byte[] raw) {
        if (raw == null) return null;
        int pos = 0;
        while (pos < raw.length) {
            int itemLength = raw[pos] & 0xFF;
            if (itemLength == 0) break;
            int next = pos + itemLength + 1;
            if (next > raw.length || itemLength < 1) return null;
            if ((raw[pos + 1] & 0xFF) == 0xFF && itemLength >= 5) {
                int vendor = (raw[pos + 2] & 0xFF) | ((raw[pos + 3] & 0xFF) << 8);
                if (vendor == ZOV_MANUFACTURER) {
                    int start = pos + 4;
                    int payloadLength = next - start;
                    byte[] data = new byte[payloadLength];
                    System.arraycopy(raw, start, data, 0, payloadLength);
                    return parseManufacturerPayload(data);
                }
            }
            pos = next;
        }
        return null;
    }

    public static Signal parseManufacturerPayload(byte[] data) {
        if (data == null || data.length < 5) return null;
        int mode = data[0] & 0xFF;
        if ((mode != 1 && mode != 2) || data[1] != 0) return null;
        int end = 2;
        while (end < data.length && data[end] != 0) end++;
        String content = new String(data, 2, end - 2, StandardCharsets.US_ASCII).trim();
        Matcher m = PAYLOAD.matcher(content);
        if (!m.matches()) return null;
        String kind = m.group(1);
        if ((mode == 2 && !"DIG".equals(kind)) || (mode == 1 && !"FPV".equals(kind))) return null;
        try {
            int freq = Integer.parseInt(m.group(2));
            int rawValue = Integer.parseInt(m.group(3));
            if (freq < 100 || freq > 99999) return null;
            int proposedLevel = rawValue / 100; // inferred from examples 859→8, 1066→10, 1267→12
            int level = (proposedLevel >= 1 && proposedLevel <= 31) ? proposedLevel : -1;
            return new Signal(kind, freq, rawValue, level);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
