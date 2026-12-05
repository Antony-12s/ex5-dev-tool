package com.ex5.devtool;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Small LAN file-share server (plain java.net): a browser page to list/download files under the given roots and to
 * upload into one inbox folder. Every request needs the one-time token from the QR code; 20 wrong tokens stop the
 * server. Paths are resolved strictly under a root. No delete, no overwrite, nothing outside the roots.
 */
public final class WebShare {
    public interface Listener {
        void onEvent(String line);      // human-readable log line
        void onStopped(String reason);
    }

    public static final int DEFAULT_PORT = 8686;
    public static final long MAX_UPLOAD = 4L << 30;
    private static final int MAX_BAD_TOKENS = 20;

    private final Map<String, File> roots;
    private final File inbox;
    private final String token;
    private final Listener listener;
    private final AtomicInteger badTokens = new AtomicInteger();
    private volatile ServerSocket server;
    private volatile long lastUseMs = System.currentTimeMillis();
    private ExecutorService pool;

    public WebShare(Map<String, File> roots, File inbox, String token, Listener listener) {
        this.roots = new LinkedHashMap<>(roots);
        this.inbox = inbox;
        this.token = token;
        this.listener = listener;
        this.roots.put("inbox", inbox);
    }

    /** 8 characters without look-alikes (no 0/O, 1/l/I). */
    public static String newToken() {
        String alphabet = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 8; i++) b.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return b.toString();
    }

    public synchronized int start(int port) throws IOException {
        if (server != null) return server.getLocalPort();
        if (!inbox.isDirectory() && !inbox.mkdirs()) throw new IOException("cannot create " + inbox);
        ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(port), 8);
        server = s;
        pool = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "WebShare-conn");
            t.setDaemon(true);   // a connection thread must never keep the process alive after stop()
            return t;
        });
        Thread accept = new Thread(() -> {
            while (!s.isClosed()) {
                try {
                    Socket c = s.accept();
                    c.setSoTimeout(30_000);
                    pool.execute(() -> handle(c));
                } catch (IOException e) { break; }
            }
        }, "WebShare");
        accept.setDaemon(true);
        accept.start();
        lastUseMs = System.currentTimeMillis();
        return s.getLocalPort();
    }

    public void stop(String reason) {
        ServerSocket s;
        synchronized (this) { s = server; server = null; }
        if (s == null) return;
        try { s.close(); } catch (IOException ignored) { }
        if (pool != null) pool.shutdownNow();
        listener.onStopped(reason);
    }

    public boolean isRunning() { return server != null; }
    public long lastUseMs() { return lastUseMs; }
    public String token() { return token; }
    public int port() { ServerSocket s = server; return s == null ? -1 : s.getLocalPort(); }

    // ---- HTTP ----------------------------------------------------------------------------

    private void handle(Socket c) {
        try (Socket sock = c) {
            InputStream in = new BufferedInputStream(sock.getInputStream());
            try {
                respond(sock, in, sock.getOutputStream());
            } finally {
                closeGently(sock, in);
            }
        } catch (IOException | RuntimeException ignored) {
            // client went away or sent garbage: drop the connection
        }
    }

    /** Most a refused request may still send before the server gives up waiting and resets the connection. */
    static final long DRAIN_MAX_BYTES = 8L << 20;
    static final int DRAIN_MAX_MS = 3000;

    /**
     * Ends our side first, then reads and drops what the client still sends (bounded), and only then closes. Closing a
     * socket with unread request bytes sends a TCP reset on Windows and Android, and the client then never sees our
     * 403/413 (a refused 1 MB upload failed every time with "connection aborted").
     */
    private static void closeGently(Socket sock, InputStream in) {
        try {
            sock.shutdownOutput();
            sock.setSoTimeout(500);
            long deadline = System.currentTimeMillis() + DRAIN_MAX_MS, left = DRAIN_MAX_BYTES;
            byte[] buf = new byte[16 * 1024];
            for (int n; left > 0 && System.currentTimeMillis() < deadline
                    && (n = in.read(buf, 0, (int) Math.min(buf.length, left))) > 0; ) left -= n;
        } catch (IOException ignored) {
            // timed out or reset: close anyway
        }
    }

    private void respond(Socket sock, InputStream in, OutputStream out) throws IOException {
        String requestLine = readLine(in);
        if (requestLine == null) return;
        Map<String, String> headers = new LinkedHashMap<>();
        for (String h; (h = readLine(in)) != null && !h.isEmpty(); ) {
            int colon = h.indexOf(':');
            if (colon > 0) headers.put(h.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT), h.substring(colon + 1).trim());
            if (headers.size() > 50) { send(out, 431, "text/plain", "too many headers"); return; }
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) { send(out, 400, "text/plain", "bad request"); return; }
        String method = parts[0], target = parts[1];
        int q = target.indexOf('?');
        String path = q < 0 ? target : target.substring(0, q);
        Map<String, String> query = parseQuery(q < 0 ? "" : target.substring(q + 1));
        if (!tokenOk(query.get("t"))) {
            if (badTokens.incrementAndGet() >= MAX_BAD_TOKENS) {
                send(out, 403, "text/plain", "forbidden");
                new Thread(() -> stop("too many wrong tokens")).start();
                return;
            }
            send(out, 403, "text/plain", "forbidden: open the link from the QR code on the car screen");
            return;
        }
        lastUseMs = System.currentTimeMillis();
        String who = sock.getInetAddress().getHostAddress();
        if (method.equals("GET") && (path.equals("/") || path.equals("/index.html"))) {
            send(out, 200, "text/html; charset=utf-8", page());
        } else if (method.equals("GET") && path.equals("/api/list")) {
            list(out, query);
        } else if (method.equals("GET") && path.equals("/api/get")) {
            download(out, query, who);
        } else if ((method.equals("PUT") || method.equals("POST")) && path.equals("/api/put")) {
            upload(in, out, headers, query, who);
        } else {
            send(out, 404, "text/plain", "not found");
        }
    }

    private boolean tokenOk(String given) {
        if (given == null) return false;
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8));
    }

    private File target(Map<String, String> query) {
        File root = roots.get(query.getOrDefault("root", ""));
        return root == null ? null : FileOps.resolve(root, query.getOrDefault("path", ""));
    }

    private void list(OutputStream out, Map<String, String> query) throws IOException {
        StringBuilder b = new StringBuilder("{\"roots\":[");
        boolean first = true;
        for (Map.Entry<String, File> e : roots.entrySet()) {
            b.append(first ? "" : ",").append("{\"id\":").append(json(e.getKey())).append(",\"name\":").append(json(rootLabel(e.getKey()))).append('}');
            first = false;
        }
        b.append("],\"items\":[");
        File dir = target(query);
        if (dir == null || !dir.isDirectory()) { send(out, 404, "application/json", "{\"error\":\"not found\"}"); return; }
        first = true;
        for (File f : FileOps.list(dir)) {
            if (f.getName().startsWith(".")) continue;
            b.append(first ? "" : ",").append("{\"name\":").append(json(f.getName())).append(",\"dir\":").append(f.isDirectory())
                    .append(",\"size\":").append(f.isFile() ? f.length() : 0).append(",\"time\":").append(f.lastModified()).append('}');
            first = false;
        }
        b.append("]}");
        send(out, 200, "application/json; charset=utf-8", b.toString());
    }

    private void download(OutputStream out, Map<String, String> query, String who) throws IOException {
        File f = target(query);
        if (f == null || !f.isFile() || !f.canRead()) { send(out, 404, "text/plain", "not found"); return; }
        String name = f.getName();
        String header = "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: " + f.length()
                + "\r\nContent-Disposition: attachment; filename*=UTF-8''" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                + "\r\nConnection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        try (InputStream fin = new FileInputStream(f)) { FileOps.pipe(fin, out, Long.MAX_VALUE); }
        out.flush();
        listener.onEvent("↓ " + name + " (" + FileOps.size(f.length()) + ") → " + who);
    }

    private void upload(InputStream in, OutputStream out, Map<String, String> headers, Map<String, String> query, String who) throws IOException {
        long length;
        try { length = Long.parseLong(headers.getOrDefault("content-length", "-1")); } catch (NumberFormatException e) { length = -1; }
        if (length < 0) { send(out, 411, "text/plain", "Content-Length required"); return; }
        if (length > MAX_UPLOAD) { send(out, 413, "text/plain", "too large"); return; }
        File dest = FileOps.unique(inbox, FileOps.safeName(query.get("name")));
        File part = new File(inbox, "." + dest.getName() + ".part");
        long got;
        try (OutputStream fout = new FileOutputStream(part)) { got = FileOps.pipe(in, fout, length); }
        if (got != length || !part.renameTo(dest)) {
            part.delete();
            send(out, 500, "text/plain", "upload incomplete");
            listener.onEvent("✗ ↑ " + dest.getName() + " incomplete from " + who);
            return;
        }
        send(out, 200, "application/json; charset=utf-8", "{\"saved\":" + json(dest.getName()) + "}");
        listener.onEvent("↑ " + dest.getName() + " (" + FileOps.size(length) + ") ← " + who);
    }

    private String rootLabel(String id) {
        if (id.equals("inbox")) return "Received";
        if (id.equals("internal")) return "Car storage";
        return id;
    }

    private static void send(OutputStream out, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        String reason = code == 200 ? "OK" : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : "Error";
        out.write(("HTTP/1.1 " + code + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) throw new IOException("line too long");
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }

    static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String pair : q.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            try {
                m.put(URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), "UTF-8"), eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return m;
    }

    static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 32 || c == '<' || c == '>' || c == '&') b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private String page() {
        String title = "EX5 Dev Tool · Files";
        String up = "Send files to the car";
        String pick = "Choose files";
        String saved = "Files go to Received";
        String upFolder = "↑ Up";
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>" + title + "</title><style>"
                + "body{margin:0;background:#141413;color:#ece9e1;font:16px system-ui,sans-serif}main{max-width:760px;margin:auto;padding:16px}"
                + "h1{font-size:20px}.card{background:#1c1c1a;border:1px solid #2e2e2a;border-radius:14px;padding:14px;margin:12px 0}"
                + "button,label.b{background:#24241f;color:#ece9e1;border:1px solid #3a3a34;border-radius:10px;padding:10px 14px;font-size:15px;cursor:pointer}"
                + ".p{background:#5aa2ff;color:#131312;border:0;font-weight:700}.row{display:flex;gap:8px;flex-wrap:wrap;align-items:center}"
                + "a{color:#ece9e1;text-decoration:none}.it{display:flex;justify-content:space-between;padding:10px 4px;border-top:1px solid #2e2e2a}"
                + ".m{color:#9b978d;font-size:13px}.on{border-color:#5aa2ff}progress{width:100%}</style></head><body><main>"
                + "<h1>" + title + "</h1>"
                + "<div class=card><b>" + up + "</b><p class=m>" + saved + "</p><div class=row><label class='b p'>" + pick
                + "<input id=f type=file multiple hidden></label></div><div id=up></div></div>"
                + "<div class=card><div class=row id=roots></div><p class=m id=path></p><button id=upb>" + upFolder + "</button><div id=items></div></div>"
                + "</main><script>"
                + "const T=new URLSearchParams(location.search).get('t');let root='internal',path='';"
                + "const esc=s=>s.replace(/[&<>\"']/g,c=>'&#'+c.charCodeAt(0)+';');"
                + "const sz=n=>n<1024?n+' B':n<1048576?(n/1024).toFixed(1)+' KB':n<1073741824?(n/1048576).toFixed(1)+' MB':(n/1073741824).toFixed(2)+' GB';"
                + "const q=o=>Object.entries(Object.assign({t:T},o)).map(([k,v])=>k+'='+encodeURIComponent(v)).join('&');"
                + "async function load(){const r=await fetch('/api/list?'+q({root,path}));const j=await r.json();"
                + "roots.innerHTML=j.roots.map((x,i)=>`<button data-r=${i} class=${x.id==root?'on':'x'}>${esc(x.name)}</button>`).join('');"
                + "roots.querySelectorAll('button').forEach(b=>b.onclick=()=>{root=j.roots[b.dataset.r].id;path='';load()});"
                + "document.getElementById('path').textContent='/'+path;"
                + "items.innerHTML=(j.items||[]).map((x,i)=>x.dir?`<div class=it><a href=# data-i=${i}>📁 ${esc(x.name)}</a></div>`"
                + ":`<div class=it><a href=\"/api/get?${q({root,path:(path?path+'/':'')+x.name})}\">⬇ ${esc(x.name)}</a><span class=m>${sz(x.size)}</span></div>`).join('');"
                + "items.querySelectorAll('a[data-i]').forEach(a=>a.onclick=e=>{e.preventDefault();const n=j.items[a.dataset.i].name;path=path?path+'/'+n:n;load()})}"
                + "upb.onclick=()=>{path=path.includes('/')?path.slice(0,path.lastIndexOf('/')):'';load()};"
                + "f.onchange=()=>{for(const file of f.files){const d=document.createElement('div');d.innerHTML=`<p class=m>${esc(file.name)}</p><progress max=100 value=0></progress>`;up.appendChild(d);"
                + "const x=new XMLHttpRequest();x.open('PUT','/api/put?'+q({name:file.name}));x.upload.onprogress=e=>d.querySelector('progress').value=e.loaded*100/e.total;"
                + "x.onload=()=>{d.querySelector('p').textContent=(x.status==200?'✓ ':'✗ ')+file.name;if(root=='inbox')load()};x.send(file)}f.value=''};"
                + "load()</script></body></html>";
    }
}
