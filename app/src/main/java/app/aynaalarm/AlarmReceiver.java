package app.aynaalarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.util.List;

public class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if ("app.aynaalarm.FIRE".equals(i.getAction())) {
            RingService.start(c);
            int id = i.getIntExtra("id", -1);
            List<Alarms.Alarm> l = Alarms.load(c);
            for (Alarms.Alarm a : l) if (a.id == id && a.days == 0) a.on = false;
            Alarms.save(c, l);
        } else {
            // Çalarken telefon yeniden başlatıldıysa kaldığı yerden devam eder
            long since = Alarms.ringingSince(c);
            if (since > 0 && Math.abs(System.currentTimeMillis() - since) < 30 * 60_000L) RingService.start(c);
            else if (since > 0) Alarms.setRinging(c, 0);
        }
        Alarms.scheduleAll(c);
    }
}
