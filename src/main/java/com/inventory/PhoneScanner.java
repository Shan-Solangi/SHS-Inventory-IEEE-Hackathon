package com.inventory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.swing.SwingUtilities;

/**
 * Turns a phone (e.g. a Galaxy A52) into a wireless barcode scanner, with no app to install:
 * the inventory app serves a small HTTPS page on the local Wi-Fi; the phone's browser opens the
 * camera, reads barcodes (Chrome's built-in BarcodeDetector) and posts each code back here.
 * HTTPS is required by browsers for camera access, so a self-signed certificate is made once
 * with the JDK's own keytool. A random pairing code stops other devices on the network.
 */
final class PhoneScanner {
    /** Called on the Swing thread with each scanned code; returns the message shown on the phone. */
    interface Handler {
        String scanned(String code);
    }

    static final int DEFAULT_PORT = 8443;
    private static final char[] PASS = "smart-inventory-scanner".toCharArray();
    private static HttpsServer server;
    private static ExecutorService pool;
    private static String token;
    private static volatile Handler handler;

    private PhoneScanner() {}

    static synchronized boolean running() {
        return server != null;
    }

    static synchronized int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    static synchronized String token() {
        return token;
    }

    static String url() {
        return "https://" + lanIp() + ":" + port() + "/?k=" + token();
    }

    /** Starts the server (port 0 = any free port) or just swaps the handler if already running. */
    static synchronized String start(int port, Handler h) {
        handler = h;
        if (server != null) return url();
        try {
            File ks = keystore();
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = new FileInputStream(ks)) {
                store.load(in, PASS);
            }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(store, PASS);
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(kmf.getKeyManagers(), null, null);
            HttpsServer s = HttpsServer.create(new InetSocketAddress(port), 0);
            s.setHttpsConfigurator(new HttpsConfigurator(ssl));
            token = String.format("%06d", new SecureRandom().nextInt(1_000_000));
            s.createContext("/", PhoneScanner::page);
            s.createContext("/scan", PhoneScanner::scan);
            pool = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "phone-scanner");
                t.setDaemon(true);
                return t;
            });
            s.setExecutor(pool);
            s.start();
            server = s;
            return url();
        } catch (java.net.BindException e) {
            throw new AppException("Port " + port + " is already in use. Close the other program or restart the scanner.");
        } catch (AppException e) {
            throw e;
        } catch (Exception e) {
            throw new AppException("Could not start the phone scanner: " + e.getMessage());
        }
    }

    static synchronized void stop() {
        if (server != null) server.stop(0);
        if (pool != null) pool.shutdownNow();
        server = null;
        pool = null;
        token = null;
    }

    /** Self-signed certificate for the HTTPS page, created once with the JDK's keytool. */
    static File keystore() throws Exception {
        File f = new File(System.getProperty("inventory.scanner.keystore", "data" + File.separator + "scanner-cert.p12"));
        if (f.isFile() && f.length() > 0) return f;
        if (f.getAbsoluteFile().getParentFile() != null) f.getAbsoluteFile().getParentFile().mkdirs();
        String exe = System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool";
        File keytool = new File(System.getProperty("java.home"), "bin" + File.separator + exe);
        Process p = new ProcessBuilder(keytool.getPath(), "-genkeypair", "-alias", "scanner", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "3650", "-keystore", f.getPath(), "-storetype", "PKCS12", "-storepass", new String(PASS), "-keypass", new String(PASS),
            "-dname", "CN=Smart Inventory Phone Scanner", "-ext", "SAN=dns:localhost,ip:127.0.0.1,ip:" + lanIp())
            .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0 || !f.isFile()) throw new AppException("keytool could not create the certificate: " + out.trim());
        return f;
    }

    /** Best guess at this PC's Wi-Fi/LAN IPv4 address. */
    static String lanIp() {
        String fallback = "127.0.0.1";
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String n = (ni.getDisplayName() + " " + ni.getName()).toLowerCase();
                if (n.contains("virtual") || n.contains("vmware") || n.contains("vbox") || n.contains("hyper-v") || n.contains("wsl")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip.startsWith("192.168.")) return ip;
                    fallback = ip;
                }
            }
        } catch (Exception ignored) {
            // keep fallback
        }
        return fallback;
    }

    private static String query(HttpExchange ex, String key) {
        String q = ex.getRequestURI().getRawQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(key)) return java.net.URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
        }
        return null;
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws java.io.IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    private static void page(HttpExchange ex) throws java.io.IOException {
        if (!"/".equals(ex.getRequestURI().getPath())) {
            send(ex, 404, "text/plain", "Not found");
            return;
        }
        if (token == null || !token.equals(query(ex, "k"))) {
            send(ex, 403, "text/html", "<h2 style='font-family:sans-serif'>Wrong or missing pairing code.</h2>"
                + "<p style='font-family:sans-serif'>Open the exact link shown in the Smart Inventory app.</p>");
            return;
        }
        send(ex, 200, "text/html", PAGE.replace("%TOKEN%", token));
    }

    private static void scan(HttpExchange ex) throws java.io.IOException {
        if (!"POST".equals(ex.getRequestMethod())) {
            send(ex, 405, "application/json", "{\"ok\":false,\"message\":\"POST only\"}");
            return;
        }
        if (token == null || !token.equals(query(ex, "k"))) {
            send(ex, 403, "application/json", "{\"ok\":false,\"message\":\"Wrong pairing code\"}");
            return;
        }
        String code = new String(ex.getRequestBody().readNBytes(256), StandardCharsets.UTF_8).trim();
        if (code.isEmpty()) {
            send(ex, 400, "application/json", "{\"ok\":false,\"message\":\"Empty code\"}");
            return;
        }
        AtomicReference<String> msg = new AtomicReference<>();
        AtomicReference<Boolean> ok = new AtomicReference<>(true);
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    Handler h = handler;
                    msg.set(h == null ? "Scanner page is closed on the PC" : h.scanned(code));
                } catch (AppException e) {
                    ok.set(false);
                    msg.set(e.getMessage());
                }
            });
        } catch (Exception e) {
            ok.set(false);
            msg.set("PC error: " + e.getMessage());
        }
        String m = msg.get() == null ? "" : msg.get();
        if (m.startsWith("!")) {
            ok.set(false);
            m = m.substring(1);
        }
        send(ex, 200, "application/json", Json.write(Json.map("ok", ok.get(), "code", code, "message", m)));
    }

    private static final String PAGE = """
        <!DOCTYPE html>
        <html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
        <title>Smart Inventory Scanner</title>
        <style>
          *{box-sizing:border-box} body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#111827;color:#fff}
          header{padding:14px 16px;background:linear-gradient(90deg,#4F46E5,#7C3AED)}
          header b{font-size:18px} header div{font-size:12px;opacity:.85}
          .cam{position:relative;margin:12px;border-radius:16px;overflow:hidden;background:#000;aspect-ratio:4/3}
          video{width:100%;height:100%;object-fit:cover;display:block}
          .frame{position:absolute;left:10%;right:10%;top:30%;bottom:30%;border:3px solid #A5B4FC;border-radius:12px;box-shadow:0 0 0 999px rgba(0,0,0,.35)}
          .laser{position:absolute;left:12%;right:12%;top:50%;height:2px;background:#F43F5E;box-shadow:0 0 12px #F43F5E;animation:l 1.6s ease-in-out infinite}
          @keyframes l{0%,100%{transform:translateY(-40px)}50%{transform:translateY(40px)}}
          #st{margin:0 14px;padding:10px 12px;border-radius:10px;background:#1F2937;font-size:14px}
          button,input{font:inherit} .row{display:flex;gap:8px;margin:12px 14px}
          #go{flex:1;padding:12px;border:0;border-radius:10px;background:#4F46E5;color:#fff;font-weight:600}
          form{display:flex;gap:8px;margin:0 14px 12px} #code{flex:1;padding:10px;border-radius:10px;border:1px solid #374151;background:#0B1220;color:#fff}
          form button{padding:10px 14px;border:0;border-radius:10px;background:#7C3AED;color:#fff}
          ul{list-style:none;margin:0 14px 20px;padding:0} li{padding:10px 12px;margin-bottom:8px;border-radius:10px;background:#1F2937;border-left:5px solid #16A34A}
          li.bad{border-left-color:#DC2626} li b{display:block;font-size:13px;opacity:.75} li span{font-size:14px}
        </style></head><body>
        <header><b>Smart Inventory &middot; Phone scanner</b><div>Codes go straight to the app on your PC</div></header>
        <div class="cam"><video id="v" playsinline muted autoplay></video><div class="frame"></div><div class="laser"></div></div>
        <div id="st">Tap Start camera</div>
        <div class="row"><button id="go">Start camera</button></div>
        <form id="f"><input id="code" placeholder="Or type a barcode / SKU" autocomplete="off"><button>Send</button></form>
        <ul id="log"></ul>
        <script>
        const K = "%TOKEN%";
        const video = document.getElementById('v'), st = document.getElementById('st'), log = document.getElementById('log');
        let last = '', lastAt = 0, started = false;
        function beep(ok){ try { const a = new (window.AudioContext || window.webkitAudioContext)(); const o = a.createOscillator(), g = a.createGain();
          o.frequency.value = ok ? 1850 : 320; g.gain.value = 0.15; o.connect(g); g.connect(a.destination); o.start(); setTimeout(() => { o.stop(); a.close(); }, ok ? 110 : 260); } catch (e) {} }
        function add(code, msg, ok){ const li = document.createElement('li'); if (!ok) li.className = 'bad';
          const b = document.createElement('b'); b.textContent = code; const s = document.createElement('span'); s.textContent = msg;
          li.appendChild(b); li.appendChild(s); log.prepend(li); st.textContent = msg; }
        async function send(code){ const now = Date.now(); if (code === last && now - lastAt < 2500) return; last = code; lastAt = now;
          if (navigator.vibrate) navigator.vibrate(70);
          try { const r = await fetch('/scan?k=' + K, {method: 'POST', headers: {'Content-Type': 'text/plain'}, body: code});
            const j = await r.json(); beep(j.ok); add(code, j.message, j.ok);
          } catch (e) { beep(false); add(code, 'Could not reach the PC. Same Wi-Fi? App still open?', false); } }
        async function start(){
          if (started) return; started = true;
          if (!window.isSecureContext || !navigator.mediaDevices) { st.textContent = 'The camera needs the https:// link. Type the code below instead.'; started = false; return; }
          let stream;
          try { stream = await navigator.mediaDevices.getUserMedia({video: {facingMode: {ideal: 'environment'}, width: {ideal: 1280}, height: {ideal: 720}}, audio: false});
            video.srcObject = stream; await video.play();
          } catch (e) { st.textContent = 'Camera blocked (' + e.name + '). Allow camera access for this site and reload.'; started = false; return; }
          document.getElementById('go').textContent = 'Camera on';
          if ('BarcodeDetector' in window) {
            const formats = await BarcodeDetector.getSupportedFormats();
            const det = new BarcodeDetector({formats: formats});
            st.textContent = 'Point the camera at a barcode';
            const loop = async () => { try { const r = await det.detect(video); if (r.length) send(r[0].rawValue); } catch (e) {} setTimeout(loop, 160); };
            loop();
          } else {
            st.textContent = 'Loading barcode reader...';
            const s = document.createElement('script'); s.src = 'https://unpkg.com/@zxing/library@0.21.3/umd/index.min.js';
            s.onload = () => { stream.getTracks().forEach(t => t.stop()); const r = new ZXing.BrowserMultiFormatReader();
              r.decodeFromConstraints({video: {facingMode: 'environment'}}, video, (res) => { if (res) send(res.getText()); });
              st.textContent = 'Point the camera at a barcode'; };
            s.onerror = () => { st.textContent = 'No barcode reader in this browser. Use Chrome, or type codes below.'; };
            document.head.appendChild(s);
          }
        }
        document.getElementById('go').onclick = start;
        document.getElementById('f').onsubmit = (e) => { e.preventDefault(); const i = document.getElementById('code'); const v = i.value.trim(); if (v) { last = ''; send(v); } i.value = ''; };
        start();
        </script></body></html>
        """;
}
