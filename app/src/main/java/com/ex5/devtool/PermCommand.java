package com.ex5.devtool;

import java.util.regex.Pattern;

/**
 * Builds the root shell command for granting/revoking one runtime permission, sent through GMW.
 * Names come from PackageManager, but they are still checked against a strict pattern so no shell metacharacter can
 * ever reach the root shell. Only runtime ("dangerous") permissions can be changed this way.
 */
public final class PermCommand {
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");

    private PermCommand() {}

    public static boolean isSafeName(String value) {
        return value != null && value.length() <= 200 && NAME.matcher(value).matches();
    }

    /** {@code pm grant|revoke --user U pkg perm}, or null when any part is unsafe. */
    public static String build(boolean grant, int user, String pkg, String perm) {
        if (user < 0 || !isSafeName(pkg) || !isSafeName(perm)) return null;
        return "pm " + (grant ? "grant" : "revoke") + " --user " + user + " " + pkg + " " + perm;
    }

    /** Android user id from a uid (uid = user * 100000 + app id). */
    public static int userOf(int uid) { return uid / 100000; }
}
