package com.xpbrowser.app.proxy;

import android.util.Base64;

import com.xpbrowser.app.core.XpLog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 本地 HTTP CONNECT 桥。WebView 的 ProxyController 不支持代理 URL 中带用户名密码，
 * 因此由本机 127.0.0.1 端口接收无认证 HTTP 代理请求，再按 HTTPS/SOCKS5 上游完成认证。
 */
public final class ProxyBridge {
    private static ServerSocket server;
    private static Thread acceptThread;
    private static volatile ProxyProfile profile;
    private static volatile boolean running;

    private ProxyBridge() {}

    public static synchronized int start(ProxyProfile p) throws IOException {
        stop();
        profile = p;
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        running = true;
        acceptThread = new Thread(ProxyBridge::acceptLoop, "xp-proxy-accept");
        acceptThread.start();
        XpLog.i("ProxyBridge", "started 127.0.0.1:" + server.getLocalPort()
                + " upstream=" + p.type + " " + p.host + ":" + p.port);
        return server.getLocalPort();
    }

    public static synchronized int currentPort() {
        return server == null ? -1 : server.getLocalPort();
    }

    public static synchronized void stop() {
        running = false;
        profile = null;
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
            server = null;
        }
        acceptThread = null;
        XpLog.i("ProxyBridge", "stopped");
    }

    private static void acceptLoop() {
        while (running) {
            try {
                Socket client = server.accept();
                Thread t = new Thread(() -> handle(client), "xp-proxy-client");
                t.start();
            } catch (IOException e) {
                if (running) XpLog.e("ProxyBridge", "accept failed", e);
            }
        }
    }

    private static void handle(Socket client) {
        ProxyProfile p = profile;
        if (p == null) { close(client); return; }
        try {
            client.setSoTimeout(20000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            String header = readHeader(in);
            if (header.isEmpty()) { close(client); return; }
            String firstLine = header.split("\\r?\\n", 2)[0];
            String[] parts = firstLine.split(" ");
            if (parts.length < 2) { close(client); return; }
            String method = parts[0];
            String target = parts[1];

            if ("CONNECT".equalsIgnoreCase(method)) {
                Socket upstream = openTunnel(p, target);
                if (upstream == null) {
                    out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    close(client);
                    return;
                }
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                tunnel(client, upstream);
            } else {
                handlePlainHttp(p, client, header, target);
            }
        } catch (Exception e) {
            XpLog.e("ProxyBridge", "handle failed", e);
            close(client);
        }
    }

    private static Socket openTunnel(ProxyProfile p, String target) throws IOException {
        if (ProxyProfile.TYPE_SOCKS5.equals(p.type)) return openSocks5(p, target);
        return openHttpsProxy(p, target);
    }

    private static Socket openSocks5(ProxyProfile p, String target) throws IOException {
        String[] hp = splitHostPort(target, 443);
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(p.host, p.port), 15000);
        socket.setSoTimeout(15000);
        InputStream in = socket.getInputStream();
        OutputStream out = socket.getOutputStream();

        boolean auth = p.username != null && !p.username.isEmpty();
        if (auth) {
            out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
        } else {
            out.write(new byte[]{0x05, 0x01, 0x00});
        }
        out.flush();
        byte[] resp = readN(in, 2);
        if (resp[0] != 0x05 || resp[1] == (byte)0xFF) throw new IOException("SOCKS5 method rejected");
        if (resp[1] == 0x02) {
            byte[] user = p.username.getBytes(StandardCharsets.UTF_8);
            byte[] pass = (p.password == null ? "" : p.password).getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream authReq = new ByteArrayOutputStream();
            authReq.write(0x01);
            authReq.write(user.length);
            authReq.write(user);
            authReq.write(pass.length);
            authReq.write(pass);
            out.write(authReq.toByteArray());
            out.flush();
            byte[] authResp = readN(in, 2);
            if (authResp[1] != 0x00) throw new IOException("SOCKS5 auth failed");
        }

        byte[] hostBytes = hp[0].getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(0x05); req.write(0x01); req.write(0x00); req.write(0x03);
        req.write(hostBytes.length); req.write(hostBytes);
        int port = Integer.parseInt(hp[1]);
        req.write((port >> 8) & 0xFF); req.write(port & 0xFF);
        out.write(req.toByteArray());
        out.flush();
        byte[] head = readN(in, 4);
        if (head[0] != 0x05 || head[1] != 0x00) throw new IOException("SOCKS5 connect failed code=" + head[1]);
        int atyp = head[3] & 0xFF;
        if (atyp == 0x01) readN(in, 4);
        else if (atyp == 0x03) readN(in, in.read());
        else if (atyp == 0x04) readN(in, 16);
        readN(in, 2);
        socket.setSoTimeout(0);
        XpLog.i("ProxyBridge", "socks5 tunnel " + target);
        return socket;
    }

    private static Socket openHttpsProxy(ProxyProfile p, String target) throws IOException {
        SSLSocket socket = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
        socket.connect(new InetSocketAddress(p.host, p.port), 15000);
        socket.setSoTimeout(15000);
        socket.startHandshake();
        String auth = Base64.encodeToString((p.username + ":" + (p.password == null ? "" : p.password))
                .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        String req = "CONNECT " + target + " HTTP/1.1\r\n"
                + "Host: " + target + "\r\n"
                + "Proxy-Authorization: Basic " + auth + "\r\n"
                + "Proxy-Connection: keep-alive\r\n\r\n";
        socket.getOutputStream().write(req.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().flush();
        String resp = readHeader(socket.getInputStream());
        if (!resp.startsWith("HTTP/1.1 200") && !resp.startsWith("HTTP/1.0 200")) {
            throw new IOException("HTTPS proxy CONNECT rejected: " + firstLine(resp));
        }
        socket.setSoTimeout(0);
        XpLog.i("ProxyBridge", "https proxy tunnel " + target);
        return socket;
    }

    private static void handlePlainHttp(ProxyProfile p, Socket client, String header, String absoluteUrl) throws IOException {
        String host;
        int port = 80;
        String path = "/";
        try {
            java.net.URL url = new java.net.URL(absoluteUrl);
            host = url.getHost();
            port = url.getPort() > 0 ? url.getPort() : url.getDefaultPort();
            path = url.getFile();
            if (path.isEmpty()) path = "/";
        } catch (Exception e) {
            throw new IOException("bad http url: " + absoluteUrl);
        }
        Socket upstream;
        String request;
        if (ProxyProfile.TYPE_SOCKS5.equals(p.type)) {
            upstream = openSocks5(p, host + ":" + port);
            request = rebuildRequest(header, path);
        } else {
            SSLSocket ssl = (SSLSocket) SSLSocketFactory.getDefault().createSocket();
            ssl.connect(new InetSocketAddress(p.host, p.port), 15000);
            ssl.startHandshake();
            upstream = ssl;
            String auth = Base64.encodeToString((p.username + ":" + (p.password == null ? "" : p.password))
                    .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            request = header.replaceFirst("^[A-Z]+ [^ ]+", "GET " + absoluteUrl)
                    .replace("\r\n\r\n", "\r\nProxy-Authorization: Basic " + auth + "\r\n\r\n");
        }
        upstream.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
        upstream.getOutputStream().flush();
        tunnel(client, upstream);
    }

    private static String rebuildRequest(String header, String path) {
        String[] lines = header.split("\\r?\\n", 2);
        String first = lines[0];
        String method = first.split(" ")[0];
        return method + " " + path + " HTTP/1.1\r\n" + (lines.length > 1 ? lines[1] : "");
    }

    private static void tunnel(Socket a, Socket b) {
        Thread t1 = new Thread(() -> copy(a, b), "xp-proxy-up");
        Thread t2 = new Thread(() -> copy(b, a), "xp-proxy-down");
        t1.start(); t2.start();
        try { t1.join(); t2.join(); } catch (InterruptedException ignored) {}
        close(a); close(b);
    }

    private static void copy(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
        } finally {
            try { to.shutdownOutput(); } catch (IOException ignored) {}
            close(from);
        }
    }

    private static String readHeader(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0;
        int b;
        while ((b = in.read()) != -1) {
            out.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = 0;
            if (state == 4) break;
            if (out.size() > 65536) break;
        }
        return out.toString("UTF-8");
    }

    private static byte[] readN(InputStream in, int n) throws IOException {
        byte[] data = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(data, off, n - off);
            if (r < 0) throw new IOException("unexpected EOF");
            off += r;
        }
        return data;
    }

    private static String[] splitHostPort(String target, int defaultPort) {
        int idx = target.lastIndexOf(':');
        if (idx < 0) return new String[]{target, String.valueOf(defaultPort)};
        return new String[]{target.substring(0, idx), target.substring(idx + 1)};
    }

    private static String firstLine(String header) {
        int idx = header.indexOf('\n');
        return idx < 0 ? header : header.substring(0, idx).trim();
    }

    private static void close(Socket socket) {
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
    }
}
