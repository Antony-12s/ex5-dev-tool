package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Plain-main tests for MiniJson, ApvpConfig, ApvpCodec, the APVP CSV and PermSummary. */
public final class ApvpLogicTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    static final String CONFIG = "[{\"id\":{\"name\":\"ChrgLidAcSts\",\"value\":306184632},\"module\":\"ZCUD\",\"readOnly\":true,\"valueType\":4194304,"
            + "\"enumDefine\":{\"name\":\"DoorSts2\",\"items\":[{\"name\":\"Ukwn \",\"value\":0},{\"name\":\"Opend \",\"value\":1},{\"name\":\"Clsd \",\"value\":2}]}},"
            + "{\"id\":{\"name\":\"HvConvPwrAct\",\"value\":306184676},\"module\":\"ZCUD\",\"readOnly\":true,\"valueType\":4194304},"
            + "{\"id\":{\"name\":\"IsgIDc\",\"value\":308281832},\"module\":\"ZCUD\",\"readOnly\":false,\"valueType\":6291456},"
            + "{\"id\":{\"name\":\"CellArr\",\"value\":309332001},\"module\":\"B\",\"readOnly\":true,\"valueType\":4259840},"
            + "{\"id\":{\"name\":\"PA_Cell\",\"value\":309332908},\"module\":\"B\",\"readOnly\":true,\"valueType\":7340032,\"structDefine\":{\"name\":\"T6\",\"fields\":["
            + "{\"name\":\"availability\",\"arrayLen\":0,\"type\":4},{\"name\":\"data\",\"arrayLen\":6,\"type\":0},{\"name\":\"format\",\"arrayLen\":0,\"type\":4},{\"name\":\"status\",\"arrayLen\":0,\"type\":4}]}},"
            + "{\"id\":{\"name\":\"PosnBrief\",\"value\":309000001},\"module\":\"N\",\"readOnly\":true,\"valueType\":4194304},"
            + "{\"id\":{\"name\":\"bad\"}}]";

    public static void main(String[] args) throws Exception {
        Object j = MiniJson.parse("{\"a\":[1,2.5,\"x\\u0041\",true,null],\"b\":{}}");
        check("minijson nested", j.toString().equals("{a=[1, 2.5, xA, true, null], b={}}"));
        boolean threw = false;
        try { MiniJson.parse("[1,"); } catch (IllegalArgumentException e) { threw = true; }
        check("minijson rejects truncated", threw);

        ApvpConfig cfg = ApvpConfig.parse(CONFIG);
        check("config skips malformed entry", cfg.signals.size() == 6);
        ApvpConfig.Signal lid = cfg.byName("ChrgLidAcSts");
        check("config enum", lid != null && lid.enums.get(1).equals("Opend ") && lid.typeName().equals("Enum") && lid.module.equals("ZCUD"));
        check("config struct", cfg.byId(309332908).fields.size() == 4 && cfg.byId(309332908).fields.get(1).arrayLen == 6);
        check("private by name", cfg.byName("PosnBrief").isPrivate() && !lid.isPrivate());

        // real trimmed firmware files from Catfish Battery, if present on this machine
        java.nio.file.Path real = Paths.get("D:/Project/Geely/EX5/catfish-battery/battery/src/test/resources/apvp/signal_config_264133_trimmed.json");
        if (Files.exists(real)) {
            ApvpConfig r = ApvpConfig.parse(new String(Files.readAllBytes(real), StandardCharsets.UTF_8));
            check("real 264133 config parses 44 signals", r.signals.size() == 44 && r.byName("HvBattUDc") != null);
        }

        byte[] sub = ApvpCodec.subscription(cfg.signals);
        List<ApvpCodec.Pb> idents = ApvpCodec.fields(sub);
        check("subscription skips private signals", idents.size() == 5 && idents.stream().allMatch(f -> f.tag == 2));
        List<ApvpCodec.Pb> first = ApvpCodec.fields(idents.get(0).bytes);
        check("subscription ident = id + name", first.get(0).number == 306184632 && new String(first.get(1).bytes, StandardCharsets.UTF_8).equals("ChrgLidAcSts"));

        // enum 1 zigzag -> varint 2
        List<ApvpCodec.Reading> rs = ApvpCodec.decode(update(sig(306184632, "ChrgLidAcSts", 3, new byte[] {2})), cfg);
        check("enum decode", rs.size() == 1 && rs.get(0).display.equals("1 (Opend )") && rs.get(0).option.equals("Opend "));
        check("enum unknown value", ApvpCodec.decode(update(sig(306184632, "ChrgLidAcSts", 3, new byte[] {10})), cfg).get(0).display.equals("5 (?)"));
        // int 640 -> zigzag 1280 -> 80 0a
        check("int decode 640", ApvpCodec.decode(update(sig(306184676, "HvConvPwrAct", 3, new byte[] {(byte) 0x80, 0x0a})), cfg).get(0).display.equals("640 (0x280)"));
        check("int decode -30", ApvpCodec.decode(update(sig(306184676, "HvConvPwrAct", 3, new byte[] {59})), cfg).get(0).display.equals("-30 (0x-1E)"));
        byte[] f = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(3.8004476E7f).array();
        check("float decode", ApvpCodec.decode(update(sig(308281832, "IsgIDc", 5, f)), cfg).get(0).display.equals("3.8004476E7"));
        check("int array decode", ApvpCodec.decode(update(sig(309332001, "CellArr", 3, new byte[] {2, 4, 1})), cfg).get(0).display.equals("[1, 2, -1]"));
        ByteBuffer st = ByteBuffer.allocate(4 + 6 + 8).order(ByteOrder.LITTLE_ENDIAN);
        st.putInt(0); st.put(new byte[] {20, 21, 22, 23, 24, 25}); st.putInt(1); st.putInt(0);
        check("struct packed", ApvpCodec.decode(update(sig(309332908, "PA_Cell", 7, st.array())), cfg).get(0).display
                .equals("availability=0, data=[20,21,22,23,24,25], format=1, status=0"));
        ByteBuffer sp = ByteBuffer.allocate(4 + 8 + 8).order(ByteOrder.LITTLE_ENDIAN);
        sp.putInt(0); sp.put(new byte[] {1, 2, 3, 4, 5, 6, 0, 0}); sp.putInt(0); sp.putInt(0);
        check("struct padded", ApvpCodec.decode(update(sig(309332908, "PA_Cell", 7, sp.array())), cfg).get(0).display.startsWith("availability=0, data=[1,2,3,4,5,6], format=0"));
        check("struct size mismatch", ApvpCodec.decode(update(sig(309332908, "PA_Cell", 7, new byte[5])), cfg).get(0).display.equals("[5 bytes]"));
        check("shifted id matched by name", ApvpCodec.decode(update(sig(306184677, "HvConvPwrAct", 3, new byte[] {2})), cfg).get(0).id == 306184676);
        check("private reply dropped", ApvpCodec.decode(update(sig(309000001, "PosnBrief", 3, new byte[] {2})), cfg).isEmpty());
        check("unknown signal dropped", ApvpCodec.decode(update(sig(1, "Nope", 3, new byte[] {2})), cfg).isEmpty());
        check("missing value left empty", ApvpCodec.decode(update(sig(306184676, "HvConvPwrAct", 9, new byte[] {1})), cfg).isEmpty());

        SignalStore store = new SignalStore();
        store.update(306184632, 306184632, 0, 0, "1 (Opend )", 1000);
        store.takeSnapshot(1000);
        store.update(306184632, 306184632, 0, 0, "2 (Clsd )", 2000);
        List<SignalStore.Row> rows = store.rows(id -> cfg.byId(id) == null ? "" : cfg.byId(id).name, "lid", false, null);
        check("store neutral update + name lookup", rows.size() == 1 && rows.get(0).changedSnapshot && rows.get(0).name.equals("ChrgLidAcSts"));
        String csv = SignalCsv.buildApvp(rows, cfg, true);
        String[] line = csv.split("\r\n")[1].split(",", -1);
        check("apvp csv 22 cols", line.length == 22);
        check("apvp csv content", line[0].equals("306184632") && line[2].equals("ZCUD") && line[5].equals("ChrgLidAcSts")
                && line[11].equals("2 (Clsd )") && line[12].equals("Clsd ") && line[14].equals("0=Ukwn;1=Opend;2=Clsd") && line[16].equals("1 (Opend )"));
        store.clear();
        check("store clear", store.size() == 0 && !store.hasSnapshot());

        List<PermSummary.App> apps = new ArrayList<>();
        apps.add(new PermSummary.App("com.a", "Zeta", false, Arrays.asList(
                new PermSummary.Perm("android.permission.INTERNET", true, false),
                new PermSummary.Perm("android.permission.CAMERA", false, true))));
        apps.add(new PermSummary.App("com.b", "Alpha", false, Arrays.asList(
                new PermSummary.Perm("android.permission.ACCESS_FINE_LOCATION", true, true))));
        apps.add(new PermSummary.App("com.sys", "", true, Arrays.asList(
                new PermSummary.Perm("android.permission.READ_SMS", true, true))));
        List<PermSummary.App> shown = PermSummary.filter(apps, "", false);
        check("perm hides system apps", shown.size() == 2);
        check("perm dangerous-granted first", shown.get(0).pkg.equals("com.b"));
        check("perm counts", apps.get(0).granted == 1 && apps.get(0).denied == 1 && apps.get(0).dangerousGranted == 0);
        check("perm search by permission", PermSummary.filter(apps, "camera", true).size() == 1);
        check("perm label fallback + system shown", PermSummary.filter(apps, "sms", true).get(0).label.equals("com.sys"));
        check("perm sort inside app", apps.get(0).perms.get(0).shortName().equals("INTERNET") && apps.get(0).perms.get(1).shortName().equals("CAMERA"));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }

    static byte[] sig(int id, String name, int valueTag, byte[] value) {
        ByteArrayOutputStream ident = new ByteArrayOutputStream();
        ApvpCodec.varint(ident, 8); ApvpCodec.varint(ident, id);
        ApvpCodec.field(ident, 2, name.getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        ApvpCodec.field(s, 1, ident.toByteArray());
        if (valueTag == 5) { ApvpCodec.varint(s, 5 * 8 + 2); ApvpCodec.varint(s, value.length); s.write(value, 0, value.length); }
        else ApvpCodec.field(s, valueTag, value);
        return s.toByteArray();
    }

    static byte[] update(byte[] signal) {
        ByteArrayOutputStream u = new ByteArrayOutputStream();
        ApvpCodec.field(u, 3, signal);
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        ApvpCodec.field(msg, 1, u.toByteArray());
        return msg.toByteArray();
    }
}
