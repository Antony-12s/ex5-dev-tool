package com.ex5.devtool;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local IPv4 addresses for the "connect from PC" card. */
public final class NetInfo {
    private NetInfo() {}

    /** Entries like "wlan0 192.0.2.112", Wi-Fi interfaces first, loopback and down interfaces skipped. */
    public static List<String> localIpv4() {
        List<String> wifi = new ArrayList<>();
        List<String> other = new ArrayList<>();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address)) continue;
                    String entry = nif.getName() + " " + addr.getHostAddress();
                    (nif.getName().startsWith("wlan") ? wifi : other).add(entry);
                }
            }
        } catch (java.net.SocketException ignored) {
            // no interfaces readable: return what we have
        }
        wifi.addAll(other);
        return wifi;
    }

    /** Picks just the address of an entry from {@link #localIpv4()}. */
    public static String addressOf(String entry) {
        int space = entry.indexOf(' ');
        return space < 0 ? entry : entry.substring(space + 1);
    }
}
