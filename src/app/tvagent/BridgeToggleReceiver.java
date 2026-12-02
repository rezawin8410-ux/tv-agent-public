package app.tvagent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Notification button: flip the agent bridge on/off. */
public class BridgeToggleReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        App.bridgeEnabled = !App.bridgeEnabled;
        App.prefs.edit().putBoolean("bridgeOn", App.bridgeEnabled).apply();
        BridgeService.refresh(ctx);
        if (App.activity != null) App.activity.updateBar();
        App.event("bridge " + (App.bridgeEnabled ? "enabled" : "disabled"));
        Toast.makeText(ctx, App.bridgeEnabled ? L10n.tr("bridge_on") : L10n.tr("bridge_off"), Toast.LENGTH_SHORT).show();
    }
}