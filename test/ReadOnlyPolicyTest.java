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

    public static void main(String[] args) throws IOException {
        Path root = Paths.get(args.length > 0 ? args[0] : "app/src/main/java");
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) { files = s.filter(Files::isRegularFile).collect(Collectors.toList()); }
        int hits = 0;
        for (Path f : files) {
            List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String t = lines.get(i).trim();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) continue;
                Matcher m = WRITE.matcher(t);
                if (m.find()) {
                    System.out.println("FAIL write API " + m.group(1) + " in " + f + ":" + (i + 1));
                    hits++;
                }
            }
        }
        boolean ok = hits == 0 && files.size() > 10;
        System.out.println((ok ? "PASS " : "FAIL ") + "no car write API in " + files.size() + " app source files");
        if (!ok) System.exit(1);
        System.out.println("all passed");
    }
}
