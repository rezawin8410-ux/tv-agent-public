package app.tvagent;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Performs REAL OS-level touch gestures (API 24+). These are trusted input events,
 * identical to a human finger — not synthetic JS events.
 */
public class AgentA11y extends AccessibilityService {
    public static volatile AgentA11y instance;

    @Override protected void onServiceConnected() { instance = this; App.event("a11y connected"); }
    /**
     * The service used to ignore every event. Now it keeps a shallow snapshot of
     * the window tree, so the agent can ask "what is actually on screen?" even
     * for content the page does not expose to JavaScript (canvas, native dialogs,
     * PDF viewers). Only a bounded amount is kept — a full tree would be huge.
     */
    /**
     * Throttled. Walking the window tree on EVERY accessibility event pegged the
     * CPU on this phone (content-change events fire dozens of times per second),
     * which made the whole device unresponsive. Now: at most one walk every
     * 1.2s, never two at once, bounded to 120 nodes, and no per-event logging.
     */
    private static final java.util.concurrent.atomic.AtomicBoolean walkBusy =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile long lastWalkAt = 0;
    private static volatile long lastEventLogAt = 0;

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) return;
        long now = System.currentTimeMillis();
        // only window switches are worth a log line, and only once a second
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastEventLogAt > 1000) {
            lastEventLogAt = now;
            try {
                String cls = e.getClassName() == null ? "" : e.getClassName().toString();
                App.event("a11y window " + cls);
            } catch (Exception ignored) { }
        }
        if (now - lastWalkAt < 1200) return;
        if (!walkBusy.compareAndSet(false, true)) return;
        lastWalkAt = now;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return;
            java.util.ArrayList<String> tmp = new java.util.ArrayList<>();
            collect(root, 0, tmp, 120);
            synchronized (treeLock) {
                lastTree.clear();
                lastTree.addAll(tmp);
                lastTreeAt = System.currentTimeMillis();
            }
        } catch (Exception ignored) {
        } finally {
            walkBusy.set(false);
        }
    }
    @Override public void onInterrupt() { }

    private static final Object treeLock = new Object();
    private static final java.util.ArrayList<String> lastTree = new java.util.ArrayList<>();
    private static volatile long lastTreeAt = 0;

    /** One line per node: "class | text | desc | clickable | x,y w x h". */
    private static void collect(AccessibilityNodeInfo n, int depth, java.util.ArrayList<String> out, int max) {
        if (n == null || out.size() >= max) return;
        String text = n.getText() == null ? "" : n.getText().toString();
        String desc = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
        String cls = n.getClassName() == null ? "" : n.getClassName().toString();
        android.graphics.Rect r = new android.graphics.Rect();
        n.getBoundsInScreen(r);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(cls);
        if (!text.isEmpty()) sb.append(" | ").append(text.length() > 80 ? text.substring(0, 80) : text);
        if (!desc.isEmpty() && !desc.equals(text)) sb.append(" | ").append(desc.length() > 80 ? desc.substring(0, 80) : desc);
        if (n.isClickable()) sb.append(" | clickable");
        if (n.isEditable()) sb.append(" | editable");
        sb.append(" | ").append(r.left).append(",").append(r.top).append(" ")
          .append(r.width()).append("x").append(r.height());
        out.add(sb.toString());
        int count = n.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null) continue;
            collect(c, depth + 1, out, max);
            c.recycle();
        }
    }

    /** Snapshot of the last known window tree (lines). */
    public static String[] tree() {
        synchronized (treeLock) {
            return lastTree.toArray(new String[0]);
        }
    }

    public static long treeAge() { return lastTreeAt == 0 ? -1 : System.currentTimeMillis() - lastTreeAt; }
    @Override public boolean onUnbind(android.content.Intent intent) { instance = null; return super.onUnbind(intent); }

    public static boolean ready() { return instance != null && Build.VERSION.SDK_INT >= 24; }

    private boolean stroke(Path p, long start, long dur) {
        if (!ready()) return false;
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, start, dur)).build();
        boolean dispatched = instance.dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription d) { ok.set(true); latch.countDown(); }
            @Override public void onCancelled(GestureDescription d) { latch.countDown(); }
        }, null);
        if (!dispatched) return false;
        try { latch.await(dur + 3000, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
        return ok.get();
    }

    public boolean tap(float x, float y) {
        float tx = StealthEngine.jitterCoord(x, 2.5f);
        float ty = StealthEngine.jitterCoord(y, 2.5f);
        Path p = new Path(); p.moveTo(tx, ty);
        return stroke(p, 0, StealthEngine.randDurationMs(78, 36));
    }

    /** Two-finger pinch around (x,y). factor > 1 zooms in, < 1 zooms out. */
    public boolean pinch(float x, float y, float factor, long dur) {
        if (!ready()) return false;
        float d = 60;
        Path p1 = new Path(); p1.moveTo(x - d, y); p1.lineTo(x - d * factor, y);
        Path p2 = new Path(); p2.moveTo(x + d, y); p2.lineTo(x + d * factor, y);
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean ok = new AtomicBoolean(false);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p1, 0, dur))
                .addStroke(new GestureDescription.StrokeDescription(p2, 0, dur)).build();
        boolean dispatched = instance.dispatchGesture(g, new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription dd) { ok.set(true); latch.countDown(); }
            @Override public void onCancelled(GestureDescription dd) { latch.countDown(); }
        }, null);
        if (!dispatched) return false;
        try { latch.await(dur + 3000, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
        return ok.get();
    }

    public boolean longPress(float x, float y, long ms) {
        float tx = StealthEngine.jitterCoord(x, 2.0f);
        float ty = StealthEngine.jitterCoord(y, 2.0f);
        Path p = new Path(); p.moveTo(tx, ty);
        return stroke(p, 0, Math.max(300, ms));
    }

    public boolean swipe(float x1, float y1, float x2, float y2, long ms) {
        Path p = new Path();
        p.moveTo(x1, y1);
        if (StealthEngine.humanSwipe) {
            float mx = (x1 + x2) * 0.5f + StealthEngine.jitterCoord(0f, 18f);
            float my = (y1 + y2) * 0.5f + StealthEngine.jitterCoord(0f, 18f);
            p.quadTo(Math.max(1f, mx), Math.max(1f, my), x2, y2);
        } else {
            p.lineTo(x2, y2);
        }
        return stroke(p, 0, Math.max(50, StealthEngine.randDurationMs(ms, 40)));
    }

    /** Types into the currently focused input via ACTION_SET_TEXT (real framework input). */
    public boolean typeText(String text) {
        if (instance == null) return false;
        AccessibilityNodeInfo root = instance.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus == null) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    /** Direct semantic AccessibilityNodeInfo action by text, contentDescription, or viewIdResourceName. */
    public boolean nodeAction(String query, String by, String action, String textArg) {
        if (instance == null || query == null || query.isEmpty()) return false;
        AccessibilityNodeInfo root = instance.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo match = findMatchingNode(root, query.toLowerCase(java.util.Locale.US), by == null ? "text" : by);
        if (match == null) {
            try { root.recycle(); } catch (Throwable ignored) {}
            return false;
        }
        boolean res = false;
        try {
            String act = action == null ? "click" : action.toLowerCase(java.util.Locale.US);
            if ("longclick".equals(act) || "long_click".equals(act)) {
                res = match.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
            } else if ("settext".equals(act) || "set_text".equals(act) || "type".equals(act)) {
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textArg == null ? "" : textArg);
                res = match.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            } else if ("focus".equals(act)) {
                res = match.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            } else {
                AccessibilityNodeInfo cur = match;
                while (cur != null && !cur.isClickable()) {
                    cur = cur.getParent();
                }
                res = (cur != null ? cur : match).performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        } finally {
            try { match.recycle(); } catch (Throwable ignored) {}
            try { root.recycle(); } catch (Throwable ignored) {}
        }
        return res;
    }

    private AccessibilityNodeInfo findMatchingNode(AccessibilityNodeInfo n, String qLow, String by) {
        if (n == null) return null;
        String val = "";
        if ("desc".equals(by)) {
            val = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
        } else if ("viewId".equals(by) || "id".equals(by)) {
            val = n.getViewIdResourceName() == null ? "" : n.getViewIdResourceName();
        } else {
            String t = n.getText() == null ? "" : n.getText().toString();
            String d = n.getContentDescription() == null ? "" : n.getContentDescription().toString();
            val = !t.isEmpty() ? t : d;
        }
        if (!val.isEmpty() && val.toLowerCase(java.util.Locale.US).contains(qLow)) return n;
        int cnt = n.getChildCount();
        for (int i = 0; i < cnt; i++) {
            AccessibilityNodeInfo ch = n.getChild(i);
            if (ch == null) continue;
            AccessibilityNodeInfo found = findMatchingNode(ch, qLow, by);
            if (found != null) return found;
            try { ch.recycle(); } catch (Throwable ignored) {}
        }
        return null;
    }

    public boolean global(String name) {
        if (instance == null) return false;
        int action;
        switch (name.toUpperCase()) {
            case "BACK": action = GLOBAL_ACTION_BACK; break;
            case "HOME": action = GLOBAL_ACTION_HOME; break;
            case "RECENTS": action = GLOBAL_ACTION_RECENTS; break;
            case "NOTIFICATIONS": action = GLOBAL_ACTION_NOTIFICATIONS; break;
            default: return false;
        }
        return instance.performGlobalAction(action);
    }
}