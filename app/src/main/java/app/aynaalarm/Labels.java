package app.aynaalarm;

import java.util.Locale;

/** Alarm ekranındaki "Kapat" düğmesini tanır; "Ertele" asla seçilmez. */
final class Labels {
    private static final String[] CLOSE = {"kapat", "durdur", "dismiss", "stop", "turn off"};
    private static final String[] SNOOZE = {"ertele", "snooze"};

    static boolean isClose(CharSequence t) {
        if (t == null || t.length() > 30) return false;
        String s = t.toString().replace('İ', 'i').replace('I', 'ı').toLowerCase(Locale.ROOT).replace('ı', 'i');
        return has(s, CLOSE) && !has(s, SNOOZE);
    }

    static boolean isCloseId(String id) {
        if (id == null) return false;
        String s = id.substring(id.indexOf('/') + 1).toLowerCase(Locale.ROOT);
        return has(s, new String[]{"dismiss", "alarm_stop", "alarm_off"}) && !has(s, SNOOZE);
    }

    private static boolean has(String s, String[] w) { for (String x : w) if (s.contains(x)) return true; return false; }
    private Labels() { }
}
