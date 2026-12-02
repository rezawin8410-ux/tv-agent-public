package app.tvagent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Restarts the always-on local agent bridge automatically after device boot or APK upgrade. */
public class BridgeBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        try {
            SharedPreferences p = ctx.getSharedPreferences("tv", Context.MODE_PRIVATE);
            boolean bg = p.getBoolean("bgBridge", true);
            boolean enabled = p.getBoolean("bridgeOn", true);
            if (!bg || !enabled) return;
            Intent svc = new Intent(ctx, BridgeService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(svc);
            else ctx.startService(svc);
            App.event("bridge boot auto-start");
        } catch (Exception ignored) { }
    }
}
