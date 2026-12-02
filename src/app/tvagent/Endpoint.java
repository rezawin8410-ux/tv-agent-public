package app.tvagent;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;

/**
 * Publishes the bridge endpoint to a small file on shared storage.
 *
 * The bridge listens on a RANDOM port per launch (a fixed port is trivially
 * probed by anything that can reach loopback). Without a discovery file the user
 * would have to read the port number off the screen and type it into the agent.
 * With this file the on-device agent just reads it.
 *
 * The file contains the port and the tokens, so it is written with owner-only
 * permissions and is deleted when the app stops. Nothing else on the device
 * should be able to read it — on a shared-storage path that is a best-effort
 * guarantee, so the tokens are ALSO gated by the one-shot pairing window: the
 * file only becomes useful while the app is running and the user has explicitly
 * opened the pairing window.
 */
public class Endpoint {

    /** Shared folder + file the agent reads. */
    public static final String DIR = "/sdcard/Documents/.tvagent";
    public static final String FILE = DIR + "/endpoint.json";

    public static void publish() {
        try {
            File dir = new File(DIR);
            if (!dir.exists() && !dir.mkdirs()) return;
            File f = new File(FILE);
            JSONObject o = new JSONObject();
            o.put("port", App.port);
            o.put("pid", android.os.Process.myPid());
            o.put("updated", System.currentTimeMillis());
            o.put("paired", App.bridgePaired);
            o.put("mcp_url", "http://127.0.0.1:" + App.port + "/mcp");
            if (App.bridgePaired || App.pairingOpen()) {
                o.put("token", App.bridgeToken);
                o.put("eval_token", App.evalToken);
            }
            FileOutputStream fos = new FileOutputStream(f);
            try {
                fos.getFD().sync();
                Writer w = new OutputStreamWriter(fos, "UTF-8");
                w.write(o.toString());
                w.flush();
                w.close();
            } finally {
                try { fos.close(); } catch (Exception ignored) { }
            }
            try { f.setReadable(false, false); f.setReadable(true, true); f.setWritable(false, false); f.setWritable(true, true); }
            catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    /** Removes the endpoint file (app stopped / bridge disabled). */
    public static void clear() {
        try { new File(FILE).delete(); } catch (Exception ignored) { }
    }
}
