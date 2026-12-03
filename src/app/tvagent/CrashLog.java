package app.tvagent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Captures uncaught exceptions so a crash can be diagnosed without adb.
 *
 * Why the clipboard: /data/… is unreadable for the on-device agent, and
 * WRITE_EXTERNAL_STORAGE is a runtime permission the app may not hold yet when it
 * crashes on first launch. Writing to the clipboard needs NO permission on any
 * supported API level, and the agent can read it with `android-clipboard get`.
 *
 * The trace is also written to the app's own files dir (last-crash.txt) and, best
 * effort, to /sdcard/Documents/.tvagent/crash.txt.
 *
 * Registered as the very first statement of App.onCreate so startup failures are
 * covered too.
 */
public final class CrashLog {

    private static final String TAG_HEAD = "TVAGENT CRASH";
    private static volatile boolean installed = false;

    public static void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                String text = describe(t, e);
                try { ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                      if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("tvagent-crash", text)); }
                catch (Throwable ignored) { }
                writeFile(new File(ctx.getFilesDir(), "last-crash.txt"), text);
                try {
                    File dir = new File("/sdcard/Documents/.tvagent");
                    if (dir.exists() || dir.mkdirs()) writeFile(new File(dir, "crash.txt"), text);
                } catch (Throwable ignored) { }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    private static void writeFile(File f, String text) {
        try {
            FileOutputStream fos = new FileOutputStream(f);
            try { fos.write(text.getBytes("UTF-8")); } finally { fos.close(); }
        } catch (Throwable ignored) { }
    }

    private static String describe(Thread t, Throwable e) {
        StringBuilder sb = new StringBuilder();
        sb.append(TAG_HEAD).append(" v").append(versionName()).append('\n');
        sb.append("thread: ").append(t == null ? "?" : t.getName()).append('\n');
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
          .append(" / Android ").append(Build.VERSION.RELEASE)
          .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("time: ").append(new java.util.Date().toString()).append('\n');
        if (e != null) {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            e.printStackTrace(pw);
            pw.flush();
            sb.append(sw.toString());
        } else {
            sb.append("(no throwable)\n");
        }
        return sb.toString();
    }

    /** Best effort: reflect the manifest version without touching R at crash time. */
    private static String versionName() {
        try {
            Context c = App.ctx;
            if (c == null) return "?";
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable ignored) { return "?"; }
    }
}
