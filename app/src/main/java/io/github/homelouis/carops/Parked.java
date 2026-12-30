package io.github.homelouis.carops;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;

/**
 * Invisible. When the engine goes off, the Q11 notes the last app in Android's list, and opens it in full at the next start if it is the
 * navigation app. A map in the card is in that list and Home never is, so without this every drive begins with a full-screen map.
 * This lies on top while the unit falls asleep, so the unit notes CarOps instead. The unit then closes it with all other apps.
 */
public class Parked extends Activity {
    private static final String POWER = "SPD_STANDARD_BROADCAST_SEND"; // Sent by the unit about four seconds before it sleeps, and when it wakes.
    static final long HOLD_MS = 10_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver power;

    interface Listener { void onPower(boolean on); }

    static boolean supported(Context c) {
        Intent service = new Intent("com.spd.carinfo.service").setPackage("com.spd.carinfo");
        return c.getPackageManager().resolveService(service, 0) != null;
    }

    static BroadcastReceiver listen(Context c, Listener l) {
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int state = i.getIntExtra("EXTRA_POWER_STATE", -1);
                if (state == 0 || state == 1) l.onPower(state == 1);
            }
        };
        IntentFilter f = new IntentFilter(POWER);
        if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, f, RECEIVER_EXPORTED); else c.registerReceiver(r, f);
        return r;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        power = listen(this, on -> { if (on) finish(); });
        handler.postDelayed(this::finish, HOLD_MS); // The engine is on again before the unit slept.
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) { finish(); return true; }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(power);
        super.onDestroy();
    }
}
