package com.everythingmoe.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * The online/offline engine for the offline call screen. It reads the internet state
 * from the active network and reports changes while the screen watches it. The offline
 * chat itself never needs the internet.
 */
final class CallNet {

    interface Listener {
        void onOnline(boolean online);
    }

    private CallNet() {
    }

    static boolean online(Context context) {
        ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            Network network = manager.getActiveNetwork();
            if (network == null) {
                return false;
            }
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return false;
        }
    }

    /** Starts watching. Returns a handle for {@link #stop}. */
    static Object watch(Context context, final Listener listener) {
        final ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return null;
        }
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                listener.onOnline(true);
            }

            @Override
            public void onLost(Network network) {
                listener.onOnline(online(context));
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                listener.onOnline(caps != null
                        && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
            }
        };
        try {
            manager.registerDefaultNetworkCallback(callback);
        } catch (Exception e) {
            return null;
        }
        listener.onOnline(online(context));
        return callback;
    }

    static void stop(Context context, Object handle) {
        if (!(handle instanceof ConnectivityManager.NetworkCallback)) {
            return;
        }
        ConnectivityManager manager =
                (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.unregisterNetworkCallback((ConnectivityManager.NetworkCallback) handle);
        } catch (Exception e) {
            // Already unregistered.
        }
    }
}
