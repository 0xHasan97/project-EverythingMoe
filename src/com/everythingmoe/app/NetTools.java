package com.everythingmoe.app;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Wake on LAN and a small local network scan. Plain sockets only, no third-party library. */
final class NetTools {

    interface ScanListener {
        void found(String ip, int port);

        /** count is -1 when there is no local IPv4 address to scan. */
        void done(int count);
    }

    /** Common service ports; a host that answers one of them is shown in the scan. */
    private static final int[] SCAN_PORTS = {80, 443, 8080, 22, 445, 8096, 8123, 3389};
    private static final int CONNECT_TIMEOUT_MS = 140;

    private NetTools() {
    }

    /** First Wi-Fi, Ethernet or hotspot IPv4 address, else any non-loopback IPv4, else null. */
    static String localIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nic = ifaces.nextElement();
                if (!nic.isUp() || nic.isLoopback()) {
                    continue;
                }
                String name = nic.getName() == null ? "" : nic.getName().toLowerCase(Locale.US);
                boolean lan = name.startsWith("wlan") || name.startsWith("eth")
                        || name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("rndis");
                Enumeration<InetAddress> addrs = nic.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()
                            || addr.isLinkLocalAddress()) {
                        continue;
                    }
                    if (lan) {
                        return addr.getHostAddress();
                    }
                    if (fallback == null) {
                        fallback = addr.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            return fallback;
        }
        return fallback;
    }

    /** Sends the 102-byte Wake on LAN magic packet to the subnet and global broadcast. */
    static boolean wakeOnLan(Context context, String mac) {
        String clean = Commands.normalizeMac(mac);
        if (clean == null) {
            return false;
        }
        byte[] packet = new byte[6 + 16 * 6];
        for (int i = 0; i < 6; i++) {
            packet[i] = (byte) 0xFF;
        }
        byte[] addr = new byte[6];
        String[] parts = clean.split(":");
        for (int i = 0; i < 6; i++) {
            addr[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        for (int i = 0; i < 16; i++) {
            System.arraycopy(addr, 0, packet, 6 + i * 6, 6);
        }
        Set<String> targets = new LinkedHashSet<String>();
        targets.add("255.255.255.255");
        String subnet = subnetBroadcast(context);
        if (subnet != null) {
            targets.add(subnet);
        }
        DatagramSocket socket = null;
        boolean sent = false;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            for (String target : targets) {
                InetAddress address = InetAddress.getByName(target);
                for (int port : new int[]{9, 7}) {
                    socket.send(new DatagramPacket(packet, packet.length, address, port));
                    sent = true;
                }
            }
        } catch (Exception e) {
            return sent;
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
        return sent;
    }

    private static String subnetBroadcast(Context context) {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            DhcpInfo info = wifi == null ? null : wifi.getDhcpInfo();
            if (info == null || info.ipAddress == 0 || info.netmask == 0) {
                return null;
            }
            int broadcast = info.ipAddress | ~info.netmask;
            return String.format(Locale.US, "%d.%d.%d.%d", broadcast & 0xFF,
                    (broadcast >> 8) & 0xFF, (broadcast >> 16) & 0xFF, (broadcast >> 24) & 0xFF);
        } catch (Exception e) {
            return null;
        }
    }

    /** Scans every host of the local /24 for the first open port. Callbacks run in the background. */
    static void scan(final ScanListener listener) {
        final String local = localIpv4();
        if (local == null || local.lastIndexOf('.') < 0) {
            Bg.start(new Runnable() {
                @Override
                public void run() {
                    listener.done(-1);
                }
            });
            return;
        }
        final String prefix = local.substring(0, local.lastIndexOf('.') + 1);
        final int own = Integer.parseInt(local.substring(local.lastIndexOf('.') + 1));
        final AtomicInteger pending = new AtomicInteger(254);
        final AtomicInteger found = new AtomicInteger(0);
        for (int i = 1; i <= 254; i++) {
            final String ip = prefix + i;
            if (i == own) {
                if (pending.decrementAndGet() == 0) {
                    notifyDone(listener, found);
                }
                continue;
            }
            Bg.NET.execute(new Runnable() {
                @Override
                public void run() {
                    int port = probe(ip);
                    if (port > 0) {
                        found.incrementAndGet();
                        final int hitPort = port;
                        Bg.start(new Runnable() {
                            @Override
                            public void run() {
                                listener.found(ip, hitPort);
                            }
                        });
                    }
                    if (pending.decrementAndGet() == 0) {
                        notifyDone(listener, found);
                    }
                }
            });
        }
    }

    private static void notifyDone(final ScanListener listener, final AtomicInteger found) {
        final int count = found.get();
        Bg.start(new Runnable() {
            @Override
            public void run() {
                listener.done(count);
            }
        });
    }

    private static int probe(String ip) {
        for (int port : SCAN_PORTS) {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(ip, port), CONNECT_TIMEOUT_MS);
                return port;
            } catch (Exception e) {
                // Port closed or filtered: try the next one.
            } finally {
                try {
                    socket.close();
                } catch (Exception e) {
                    // Nothing left to free.
                }
            }
        }
        return 0;
    }
}
