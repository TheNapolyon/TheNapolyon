package app.aynaalarm;

import java.util.List;

/** Sabah bilgilendirmesinin metni. speech=true iken saatler okunuş biçiminde yazılır. */
final class BriefText {
    static final class Weather { int now, min, max, rain, code; }
    static final class Event { int hour, minute; boolean allDay; String title; }

    private static final String[] ONE = {"", "bir", "iki", "üç", "dört", "beş", "altı", "yedi", "sekiz", "dokuz"};
    private static final String[] TEN = {"", "on", "yirmi", "otuz", "kırk", "elli"};
    private static final String[] TD = {"Pazartesi", "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar"};
    private static final String[] TM = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"};
    private static final String[] ED = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
    private static final String[] EM = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};

    static String num(int n) {
        if (n == 0) return "sıfır";
        return (TEN[n / 10] + " " + ONE[n % 10]).trim();
    }

    static String time(boolean tr, boolean speech, int h, int m) {
        if (!tr) return (h % 12 == 0 ? 12 : h % 12) + ":" + (m < 10 ? "0" : "") + m + (h < 12 ? " AM" : " PM");
        if (!speech) return (h < 10 ? "0" : "") + h + ":" + (m < 10 ? "0" : "") + m;
        if (m == 0) return num(h);
        return num(h) + (m < 10 ? " sıfır " : " ") + num(m);
    }

    private static String deg(boolean tr, int t) {
        if (tr) return (t < 0 ? "eksi " : "") + Math.abs(t);
        return (t < 0 ? "minus " : "") + Math.abs(t);
    }

    /** WMO hava kodları */
    static String sky(boolean tr, int c) {
        if (c == 0) return tr ? "açık" : "clear";
        if (c <= 2) return tr ? "parçalı bulutlu" : "partly cloudy";
        if (c == 3) return tr ? "kapalı" : "overcast";
        if (c <= 48) return tr ? "sisli" : "foggy";
        if (c <= 57) return tr ? "çiseli" : "drizzly";
        if (c == 66 || c == 67) return tr ? "dondurucu yağmurlu" : "icy with freezing rain";
        if (c <= 65) return tr ? "yağmurlu" : "rainy";
        if (c <= 77) return tr ? "karlı" : "snowy";
        if (c <= 82) return tr ? "sağanak yağışlı" : "showery";
        if (c <= 86) return tr ? "kar sağanaklı" : "snowy with showers";
        return tr ? "gök gürültülü fırtınalı" : "stormy with thunder";
    }

    static String build(boolean tr, boolean speech, int h, int m, int dow, int day, int month, Weather w, List<Event> ev) {
        StringBuilder s = new StringBuilder();
        if (tr) s.append(h < 12 ? "Günaydın" : h < 18 ? "İyi günler" : "İyi akşamlar").append(". Saat ").append(time(true, speech, h, m))
                .append(". Bugün ").append(day).append(' ').append(TM[month]).append(' ').append(TD[dow]).append(". ");
        else s.append(h < 12 ? "Good morning" : h < 18 ? "Good afternoon" : "Good evening").append(". It's ").append(time(false, speech, h, m))
                .append(" on ").append(ED[dow]).append(", ").append(EM[month]).append(' ').append(day).append(". ");
        if (w != null) {
            if (tr) {
                s.append("Şu an hava ").append(deg(true, w.now)).append(" derece. Gün içinde hava ").append(sky(true, w.code)).append(" olacak, en yüksek ")
                        .append(deg(true, w.max)).append(", en düşük ").append(deg(true, w.min)).append(" derece. ");
                if (w.code >= 71 && w.code <= 77 || w.code == 85 || w.code == 86) s.append("Kar bekleniyor, dikkatli ol. ");
                else if (w.rain >= 50) s.append("Yağış ihtimali yüzde ").append(w.rain).append(", şemsiyeni al. ");
            } else {
                s.append("It's currently ").append(deg(false, w.now)).append(" degrees. Today will be ").append(sky(false, w.code)).append(", with a high of ")
                        .append(deg(false, w.max)).append(" and a low of ").append(deg(false, w.min)).append(". ");
                if (w.code >= 71 && w.code <= 77 || w.code == 85 || w.code == 86) s.append("Snow is expected, so take care. ");
                else if (w.rain >= 50) s.append("There's a ").append(w.rain).append(" percent chance of rain, so take an umbrella. ");
            }
        }
        if (ev != null && ev.isEmpty()) s.append(tr ? "Bugün takviminde etkinlik yok. " : "You have no events today. ");
        else if (ev != null) {
            int n = ev.size();
            s.append(tr ? "Bugün takviminde " + n + " etkinlik var. " : n == 1 ? "You have 1 event today. " : "You have " + n + " events today. ");
            for (Event e : ev.subList(0, Math.min(5, n))) {
                if (e.allDay) s.append(tr ? "Tüm gün: " : "All day: ").append(e.title);
                else if (tr) s.append("Saat ").append(time(true, speech, e.hour, e.minute)).append(": ").append(e.title);
                else s.append("At ").append(time(false, speech, e.hour, e.minute)).append(", ").append(e.title);
                s.append(". ");
            }
        }
        return s.append(tr ? "Güzel bir gün geçir." : "Have a great day.").toString();
    }
    private BriefText() { }
}
