package com.ex5.devtool;

public final class PermCommandTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) {
        check("grant command", "pm grant --user 11 com.kooo.evcc android.permission.CAMERA".equals(PermCommand.build(true, 11, "com.kooo.evcc", "android.permission.CAMERA")));
        check("revoke command", "pm revoke --user 0 com.a.b android.permission.RECORD_AUDIO".equals(PermCommand.build(false, 0, "com.a.b", "android.permission.RECORD_AUDIO")));
        check("rejects shell injection in package", PermCommand.build(true, 11, "com.a;reboot", "android.permission.CAMERA") == null);
        check("rejects spaces / substitution in permission", PermCommand.build(true, 11, "com.a", "android.permission.CAMERA $(id)") == null
                && PermCommand.build(true, 11, "com.a", "a.b`id`") == null && PermCommand.build(true, 11, "com.a", "a.b&&c") == null);
        check("rejects null, single word and negative user", PermCommand.build(true, 11, null, "a.b") == null
                && PermCommand.build(true, 11, "camera", "a.b") == null && PermCommand.build(true, -1, "com.a", "a.b") == null);
        check("vendor permission names allowed", PermCommand.isSafeName("com.geely.permission.CAR_INFO_2"));
        check("user from uid", PermCommand.userOf(1110123) == 11 && PermCommand.userOf(10123) == 0);
        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
