package com.ex5.devtool;

public final class RemoteTotpTest {
    private static int failures = 0;
    private static int passes = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++; else passes++;
    }

    private static String at(byte[] k, long t) {
        return RemoteTotp.code(k, t / 30);
    }

    public static void main(String[] args) {
        byte[] k = "12345678901234567890".getBytes();
        check("rfc T=59", at(k, 59L).equals("287082"));
        check("rfc T=1111111109", at(k, 1111111109L).equals("081804"));
        check("rfc T=1111111111", at(k, 1111111111L).equals("050471"));
        check("rfc T=1234567890", at(k, 1234567890L).equals("005924"));
        check("rfc T=2000000000", at(k, 2000000000L).equals("279037"));
        check("b32 encode foobar", RemoteTotp.base32Encode("foobar".getBytes()).equals("MZXW6YTBOI"));
        check("b32 decode foobar", new String(RemoteTotp.base32Decode("mzxw 6ytb-oi==")).equals("foobar"));
        check("b32 encode key", RemoteTotp.base32Encode(k).equals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"));
        check("b32 encode odd bytes", RemoteTotp.base32Encode(new byte[]{0, (byte) 0xff, 0x10}).equals("AD7RA"));
        check("b32 round trip", java.util.Arrays.equals(RemoteTotp.base32Decode("AD7RA"), new byte[]{0, (byte) 0xff, 0x10}));
        long now = 1_000_000_000_000L;
        long step = now / 30000L;
        check("match current", RemoteTotp.matchStep(k, RemoteTotp.code(k, step), now, -1) == step);
        check("replay rejected", RemoteTotp.matchStep(k, RemoteTotp.code(k, step), now, step) == -1);
        check("one step earlier ok", RemoteTotp.matchStep(k, RemoteTotp.code(k, step - 1), now, -1) == step - 1);
        check("one step later ok", RemoteTotp.matchStep(k, RemoteTotp.code(k, step + 1), now, -1) == step + 1);
        check("two steps away rejected", RemoteTotp.matchStep(k, RemoteTotp.code(k, step + 2), now, -1) == -1
                && RemoteTotp.matchStep(k, RemoteTotp.code(k, step - 2), now, -1) == -1);
        check("non-6-digit rejected", RemoteTotp.matchStep(k, "12345", now, -1) == -1
                && RemoteTotp.matchStep(k, "1234567", now, -1) == -1
                && RemoteTotp.matchStep(k, "12345a", now, -1) == -1
                && RemoteTotp.matchStep(k, null, now, -1) == -1);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteTotpTest OK");
    }
}
