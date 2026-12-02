package app.tvagent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Keeps the process alive; notification shows bridge state and a toggle button. */
public class BridgeService extends Service {
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("bridge", "Agent Bridge", NotificationManager.IMPORTANCE_LOW));
        }
        startForeground(1, build(this));
    }

    static Notification build(Context ctx) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, "bridge")
                : new Notification.Builder(ctx);
        boolean on = App.bridgeEnabled;
        Intent open = new Intent(ctx, MainActivity.class);
        PendingIntent content = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent toggle = new Intent(ctx, BridgeToggleReceiver.class).setAction("app.tvagent.TOGGLE_BRIDGE");
        PendingIntent togglePi = PendingIntent.getBroadcast(ctx, 1, toggle, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String sub = on
                ? ("127.0.0.1:" + App.port + (App.bridgePaired ? " · Paired ✓" : " · Pair Ready"))
                : "Bridge OFF";
        return b.setContentTitle(L10n.tr("notif_title"))
                .setContentText(sub)
                .setSmallIcon(R.drawable.ic_launcher)
                .setOngoing(true)
                .setContentIntent(content)
                .addAction(0, on ? L10n.tr("bridge_disable") : L10n.tr("bridge_enable"), togglePi)
                .build();
    }

    /** Rebuild the notification after a bridge toggle / language change.
     *  Deliberately a no-op when the background bridge is off: posting here would put a
     *  notification in the shade even though no foreground service is running. */
    public static void refresh(Context ctx) {
        try {
            if (!App.bgBridge) {
                NotificationManager nm = (NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
                nm.cancel(1);
                return;
            }
            NotificationManager nm = (NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
            nm.notify(1, build(ctx));
        } catch (Exception ignored) { }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }
    @Override public IBinder onBind(Intent intent) { return null; }
}