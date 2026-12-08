package org.example.zovmonitor;

/** No JUnit dependency: java org.example.zovmonitor.SignalParserSmokeTest */
public class SignalParserSmokeTest {
    private static byte[] testAd(String type, int freq, int raw) {
        String payload = type + " " + freq + " " + raw;
        byte[] ascii = payload.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] ad = new byte[3 + 1 + 1 + 2 + 2 + ascii.length];
        ad[0]=2; ad[1]=1; ad[2]=6;
        ad[3]=(byte)(ascii.length + 5);
        ad[4]=(byte)0xFF; ad[5]=(byte)0xA2; ad[6]=(byte)0x31;
        ad[7]=(byte)("DIG".equals(type) ? 2 : 1); ad[8]=0;
        System.arraycopy(ascii, 0, ad, 9, ascii.length);
        return ad;
    }
    private static void must(boolean condition, String msg) {
        if (!condition) throw new AssertionError(msg);
    }
    public static void main(String[] args) {
        SignalParser.Signal a = SignalParser.parseAdvertisement(testAd("DIG", 5834, 859));
        must(a != null && a.level == 8 && a.frequencyMHz == 5834, "DIG 8");
        SignalParser.Signal b = SignalParser.parseAdvertisement(testAd("DIG", 5770, 1066));
        must(b != null && b.level == 10 && b.frequencyMHz == 5770, "DIG 10");
        SignalParser.Signal c = SignalParser.parseAdvertisement(testAd("DIG", 5733, 1267));
        must(c != null && c.level == 12 && c.frequencyMHz == 5733, "DIG 12");
        SignalParser.Signal d = SignalParser.parseAdvertisement(testAd("FPV", 3295, 690));
        must(d != null && d.level == 6 && d.kind.equals("FPV"), "FPV 6");
        must(d.spoken().contains("3295") && d.spoken().contains("6 из 31"), "speech content");
        must(SignalParser.parseAdvertisement(new byte[]{2,1,6,0}) == null, "idle");
        System.out.println("PASS: DIG levels 8, 10, 12; FPV level 6; idle ignored; voice text correct");
    }
}
