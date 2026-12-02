package app.tvagent;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** Handles notification actions: toggle agent bridge or human-in-the-loop Approve / Deny alerts. */
public class BridgeToggleReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        String act = intent == null ? "" : intent.getAction();
        if ("app.tvagent.NOTIFY_APPROVE".equals(act) || "app.tvagent.NOTIFY_DENY".equals(act)) {
            String nid = intent.getStringExtra("nid");
            if (nid != null && !nid.isEmpty()) {
                String decision = "app.tvagent.NOTIFY_APPROVE".equals(act) ? "approved" : "denied";
                ProTools.notifyDecisions.put(nid, decision);
                App.event("notify_" + decision + " " + nid);
                try {
                    NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(Math.abs(nid.hashCode() % 50000) + 20);
                } catch (Exception ignored) { }
                Toast.makeText(ctx, L10n.tr("approved".equals(decision) ? "approve" : "deny") + ": " + nid, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        App.bridgeEnabled = !App.bridgeEnabled;
        if (App.prefs != null) App.prefs.edit().putBoolean("bridgeOn", App.bridgeEnabled).apply();
        BridgeService.refresh(ctx);
        if (App.activity != null) App.activity.updateBar();
        App.event("bridge " + (App.bridgeEnabled ? "enabled" : "disabled"));
        Toast.makeText(ctx, App.bridgeEnabled ? L10n.tr("bridge_on") : L10n.tr("bridge_off"), Toast.LENGTH_SHORT).show();
    }
}