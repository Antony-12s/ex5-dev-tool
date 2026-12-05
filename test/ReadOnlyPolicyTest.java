package com.ex5.devtool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Read-only policy: no app source may name a car write API (comment lines are ignored). Arg 0 = source root. */
public final class ReadOnlyPolicyTest {
    private static final Pattern WRITE = Pattern.compile(
            "\\b(setFuncValue|writeSignal|setProperty|setIntProperty|setFloatProperty|setBooleanProperty|SetPropertyValue)\\b");
    // Deliberate exception (2026-12-05, DECISIONS.md "Keep car awake"): the root helper PcmTool writes the Parking
    // Comfort timer (VHAL 0x2140705c) through car_service, started only by the command template KeepAwake.command:
    // "CLASSPATH=<apk>:/system/framework/android.car.jar app_process /system/bin com.ex5.devtool.PcmTool set|restore ...".
    // Exactly one reflective setProperty line in exactly that file is allowed; any other write API, line or file fails.
    private static final String ALLOWED_FILE = "PcmTool.java";
    private static final String ALLOWED_LINE = "property.getClass().getMethod(\"setProperty\", valueClass, listenerIface)";
    private static final int ALLOWED_HITS = 1;
    private static final String TEMPLATE = "app_process /system/bin \" + TOOL_CLASS";

    public static void main(String[] args) throws IOException {
        Path root = Paths.get(args.length > 0 ? args[0] : "app/src/main/java");
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) { files = s.filter(Files::isRegularFile).collect(Collectors.toList()); }
        int hits = 0, allowed = 0, templates = 0;
        for (Path f : files) {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            boolean allowFile = f.getFileName().toString().equals(ALLOWED_FILE);
            for (int i = 0; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) continue;
                if (t.contains(TEMPLATE)) templates++;
                Matcher m = WRITE.matcher(t);
                if (m.find()) {
                    if (allowFile && t.startsWith(ALLOWED_LINE)) { allowed++; continue; }
                    System.out.println("FAIL write API " + m.group(1) + " in " + f + ":" + (i + 1));
                    hits++;
                }
            }
        }
        boolean ok = hits == 0 && files.size() > 10;
        System.out.println((ok ? "PASS " : "FAIL ") + "no car write API in " + files.size() + " app source files");
        boolean allowOk = allowed == ALLOWED_HITS;
        System.out.println((allowOk ? "PASS " : "FAIL ") + "Parking Comfort root helper is the one allow-listed write ("
                + allowed + " line in " + ALLOWED_FILE + ")");
        boolean templateOk = templates == 1;
        System.out.println((templateOk ? "PASS " : "FAIL ") + "one app_process command template starts the helper (" + templates + ")");
        if (!ok || !allowOk || !templateOk) System.exit(1);
        System.out.println("all passed");
    }
}
