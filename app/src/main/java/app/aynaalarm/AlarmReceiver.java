package app.aynaalarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (Alarms.PREP.equals(i.getAction())) {
            PendingResult p = goAsync();
            Briefing.prepare(c, p::finish);
            return;
        }
        if (Alarms.FIRE.equals(i.getAction())) {
            if (i.hasExtra("t") && Alarms.enabled(c)) RingService.start(c, true);
        } else {
            // Çalarken telefon yeniden başlatıldıysa kaldığı yerden devam eder
            long since = Alarms.ringingSince(c);
            boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(i.getAction()) || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(i.getAction());
            if (since > 0 && Math.abs(System.currentTimeMillis() - since) > RingService.MAX_MS) Alarms.setRinging(c, 0);
            else if (since > 0 && boot) RingService.start(c);
        }
        Alarms.sync(c);
    }
}
