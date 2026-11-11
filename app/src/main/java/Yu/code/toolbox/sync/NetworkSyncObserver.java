package Yu.code.toolbox.sync;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.util.Log;

/**
 * Triggers a quiet sync when a usable network appears. The periodic job covers
 * long-running background sync; this callback handles the common "I just got
 * signal back" case without waiting for the next six-hour window.
 */
public final class NetworkSyncObserver {
    private static final String TAG = "NetworkSyncObserver";
    private static ConnectivityManager.NetworkCallback callback;

    private NetworkSyncObserver() {
    }

    public static synchronized void start(Context context) {
        if (callback != null) return;
        Context app = context.getApplicationContext();
        ConnectivityManager manager =
                (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return;
        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                if (!CloudSyncManager.isLoggedIn(app)) return;
                CloudSyncManager.syncNow(app, null);
            }
        };
        try {
            manager.registerDefaultNetworkCallback(callback);
        } catch (RuntimeException exception) {
            Log.w(TAG, "无法注册网络恢复监听", exception);
            callback = null;
        }
    }
}
