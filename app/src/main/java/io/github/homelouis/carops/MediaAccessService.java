package io.github.homelouis.carops;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.service.notification.NotificationListenerService;

/**
 * Having this enabled grants access to media sessions. Notifications are never read. Android also starts it again after the unit has
 * closed all apps for its sleep, so it can bring Home back when the car starts.
 */
public class MediaAccessService extends NotificationListenerService {
    private BroadcastReceiver power;
    private final BroadcastReceiver light = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { back(); }
    };

    @Override public void onCreate() {
        super.onCreate();
        if (!Parked.supported(this)) return;
        power = Parked.listen(this, on -> { if (on) back(); });
        // The signal comes too late: Android 11 lets us open Home only while the unit still shows its black page, right after the screen went on.
        registerReceiver(light, new IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    /** After an update Updated may have asked before Android had started this service, and only this service gives the right to open Home. */
    @Override public void onListenerConnected() {
        String from = getSharedPreferences("home", MODE_PRIVATE).getString("updating", null);
        if (from != null && !from.equals(Update.current(this))) Updated.goHome(this); // The same version: the driver has not answered yet.
    }

    /** Without this the unit can wake up with an empty list of recent apps. */
    private void back() {
        if (getSharedPreferences("home", MODE_PRIVATE).getBoolean("parkedHome", false)) Updated.goHome(this);
    }

    @Override public void onDestroy() {
        if (power != null) {
            unregisterReceiver(power);
            unregisterReceiver(light);
        }
        super.onDestroy();
    }
}
