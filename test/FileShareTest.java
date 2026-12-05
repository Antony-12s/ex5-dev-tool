package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** FileOps, ApkInstall and a real WebShare server on a loopback port with temp folders. */
public final class FileShareTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) {
        // Any exception is a failure that must end the run: a live WebShare must never keep the JVM (and build.sh) waiting.
        try { run(); } catch (Throwable t) { t.printStackTrace(System.out); System.out.println("FAIL unexpected " + t); System.exit(1); }
        System.exit(failures > 0 ? 1 : 0);
    }

    private static void run() throws Exception {
        File base = Files.createTempDirectory("devtool-share").toFile();
        File storage = new File(base, "storage"), inbox = new File(storage, "Download/DevTool"), outside = new File(base, "secret.txt");
        new File(storage, "Music").mkdirs();
        Files.write(new File(storage, "Music/song.mp3").toPath(), new byte[3000]);
        Files.write(outside.toPath(), "secret".getBytes());

        // ---- FileOps
        check("resolve inside", FileOps.resolve(storage, "Music/song.mp3") != null);
        check("resolve rejects ..", FileOps.resolve(storage, "../secret.txt") == null && FileOps.resolve(storage, "Music/../../secret.txt") == null);
        check("resolve leading slash stays inside", FileOps.resolve(storage, "/Music").getName().equals("Music"));
        check("safeName strips path and dots", FileOps.safeName("../../evil.apk").equals("evil.apk") && FileOps.safeName("..\\..\\x").equals("x")
                && FileOps.safeName("").equals("file") && FileOps.safeName("a<b>.txt").equals("a_b_.txt") && FileOps.safeName(".bashrc").equals("bashrc"));
        File u1 = FileOps.unique(new File(storage, "Music"), "song.mp3");
        check("unique name", u1.getName().equals("song (2).mp3"));
        check("size text", FileOps.size(500).equals("500 B") && FileOps.size(1536).equals("1.5 KB") && FileOps.size(5L << 30).equals("5.0 GB"));
        File copied = FileOps.copyInto(new File(storage, "Music"), new File(storage, "Download"));
        check("copy folder", new File(copied, "song.mp3").length() == 3000);
        boolean threw = false;
        try { FileOps.copyInto(new File(storage, "Download"), copied); } catch (java.io.IOException e) { threw = true; }
        check("copy into own subtree refused", threw);
        check("delete tree", FileOps.deleteTree(copied) && !copied.exists());
        Files.write(new File(storage, "Music/app.apk").toPath(), new byte[10]);
        check("find apks", FileOps.findApks(Arrays.asList(storage), 3, 10).size() == 1);
        check("find apks dedupes nested roots", FileOps.findApks(Arrays.asList(storage, new File(storage, "Music")), 3, 10).size() == 1);
        List<File> listed = FileOps.list(storage);
        check("list folders first", listed.get(0).isDirectory());

        // ---- ApkInstall
        String staged = ApkInstall.stagedPath(11);
        String cmd = ApkInstall.command(11, staged, true);
        check("install command shape", cmd != null && cmd.contains("cp " + staged + " " + ApkInstall.TMP_APK) && cmd.contains("pm install -r --user 11 " + ApkInstall.TMP_APK) && cmd.contains("package_verifier_enable 0"));
        check("install removes the temp copy", cmd.indexOf("rm -f " + ApkInstall.TMP_APK) > cmd.indexOf("pm install"));
        check("install restores verifier after", cmd.lastIndexOf("${P/null/1}") > cmd.indexOf("pm install"));
        check("install command fits GMW (<1000 bytes)", cmd.getBytes(StandardCharsets.UTF_8).length < 1000);
        check("install rejects other paths/users", ApkInstall.command(11, "/sdcard/x.apk", true) == null
                && ApkInstall.command(11, ApkInstall.stagedPath(0), true) == null
                && ApkInstall.command(11, "/data/media/11/Android/data/com.ex5.devtool/files/install/a;reboot.apk", true) == null);
        check("install without verifier change", !ApkInstall.command(11, staged, false).contains("settings"));
        check("pm result parse", ApkInstall.failure("Performing Streamed Install\nSuccess\nexit=0") == null
                && "INSTALL_FAILED_VERSION_DOWNGRADE".equals(ApkInstall.failure("Failure [INSTALL_FAILED_VERSION_DOWNGRADE]\nexit=1"))
                && "no result".equals(ApkInstall.failure(null))
                && "Failed to parse APK file".equals(ApkInstall.failure("Exception occurred while executing 'install':\njava.lang.IllegalArgumentException: Error: Failed to parse APK file: /data/x.apk: boom\nexit=255")));

        // ---- WebShare over HTTP
        List<String> events = new ArrayList<>();
        Map<String, File> roots = new LinkedHashMap<>();
        roots.put("internal", storage);
        String token = WebShare.newToken();
        check("token 8 chars", token.length() == 8 && token.matches("[a-z2-9]+"));
        WebShare share = new WebShare(roots, inbox, token, new WebShare.Listener() {
            public void onEvent(String line) { synchronized (events) { events.add(line); } }
            public void onStopped(String reason) { synchronized (events) { events.add("stopped:" + reason); } }
        });
        int port = share.start(0);
        String baseUrl = "http://127.0.0.1:" + port;
        check("page needs token", code(baseUrl + "/") == 403 && code(baseUrl + "/?t=wrong") == 403);
        check("page with token", code(baseUrl + "/?t=" + token) == 200 && get(baseUrl + "/?t=" + token).contains("EX5 Dev Tool"));
        String list = get(baseUrl + "/api/list?t=" + token + "&root=internal&path=Music");
        check("list folder", list.contains("\"song.mp3\"") && list.contains("\"inbox\""));
        check("list traversal refused", code(baseUrl + "/api/list?t=" + token + "&root=internal&path=..") == 404);
        check("download", get(baseUrl + "/api/get?t=" + token + "&root=internal&path=Music/song.mp3").length() == 3000);
        check("download outside root refused", code(baseUrl + "/api/get?t=" + token + "&root=internal&path=../secret.txt") == 404);
        check("unknown root refused", code(baseUrl + "/api/get?t=" + token + "&root=x&path=secret.txt") == 404);
        byte[] payload = "hello car".getBytes(StandardCharsets.UTF_8);
        check("upload", put(baseUrl + "/api/put?t=" + token + "&name=" + URLEncoder.encode("../../test.txt", "UTF-8"), payload) == 200);
        File up = new File(inbox, "test.txt");
        check("upload saved in inbox only, name sanitised", up.isFile() && Arrays.equals(Files.readAllBytes(up.toPath()), payload));
        check("second upload does not overwrite", put(baseUrl + "/api/put?t=" + token + "&name=" + URLEncoder.encode("test.txt", "UTF-8"), payload) == 200 && new File(inbox, "test (2).txt").isFile());
        check("upload without token refused", put(baseUrl + "/api/put?t=nope&name=x.txt", payload) == 403 && !new File(inbox, "x.txt").exists());
        // WebShare writes the response before it logs the event, so the client can finish first: wait for the lines.
        check("events logged", awaitEvent(events, "↑ test.txt") && awaitEvent(events, "↓ song.mp3"));
        for (int i = 0; i < 20; i++) code(baseUrl + "/?t=bad" + i);
        Thread.sleep(300);
        check("too many wrong tokens stops server", !share.isRunning());
        synchronized (events) { check("stop reason reported", events.contains("stopped:too many wrong tokens")); }

        // A refused upload still gets its answer: the server must not reset the connection while the body is unread
        // (Windows and Android send RST when a socket closes with unread bytes; the client then saw "connection aborted").
        WebShare refusing = new WebShare(roots, inbox, WebShare.newToken(), new WebShare.Listener() {
            public void onEvent(String line) { }
            public void onStopped(String reason) { }
        });
        String refUrl = "http://127.0.0.1:" + refusing.start(0);
        byte[] body = new byte[1024 * 1024];   // 1 MB: before the fix this failed every time, tiny bodies about 1 in 150
        int refused = 0;
        for (int i = 0; i < 10; i++) {
            try { if (put(refUrl + "/api/put?t=nope&name=x" + i + ".bin", body) == 403) refused++; } catch (java.io.IOException ignored) { }
        }
        check("refused 1 MB upload answers 403 every time (" + refused + "/10)", refused == 10);
        refusing.stop("test end");

        FileOps.deleteTree(base);
        if (failures > 0) System.out.println(failures + " failed"); else System.out.println("all passed");
    }

    static int code(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(3000); c.setReadTimeout(5000);
        try { return c.getResponseCode(); } catch (java.io.IOException e) { return -1; } finally { c.disconnect(); }
    }

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            FileOps.pipe(in, b, Long.MAX_VALUE);
            return b.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    static int put(String url, byte[] body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("PUT"); c.setDoOutput(true); c.setFixedLengthStreamingMode(body.length);
        try (OutputStream o = c.getOutputStream()) { o.write(body); }
        try { return c.getResponseCode(); } finally { c.disconnect(); }
    }

    /** Polls the event log for up to 2 s; WebShare logs after the HTTP response, so a client can get there first. */
    private static boolean awaitEvent(List<String> events, String prefix) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (events) { if (events.stream().anyMatch(e -> e.startsWith(prefix))) return true; }
            Thread.sleep(10);
        }
        return false;
    }
}
