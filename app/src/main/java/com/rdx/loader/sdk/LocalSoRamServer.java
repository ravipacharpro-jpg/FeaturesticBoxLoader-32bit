package com.rdx.loader.sdk;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Serves a user-selected .so strictly from RAM over 127.0.0.1 loopback
 * so the SDK loads it into memfd without writing to disk.
 */
public final class LocalSoRamServer {

    private static volatile byte[] sSoBytes = null;
    private static volatile int sPort = -1;
    private static volatile ServerSocket sServer = null;

    private LocalSoRamServer() {}

    public static synchronized String loadFromUri(Context ctx, Uri uri) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IllegalStateException("Cannot open selected .so file");
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        }
        byte[] data = bos.toByteArray();
        if (data.length < 16 || data[0] != 0x7F || data[1] != 'E' || data[2] != 'L' || data[3] != 'F') {
            throw new IllegalArgumentException("Invalid ELF .so file");
        }
        sSoBytes = data;
        ensureServerStarted();
        return "http://127.0.0.1:" + sPort + "/plugin.so?t=" + System.currentTimeMillis();
    }

    public static int getLoadedSize() {
        return sSoBytes != null ? sSoBytes.length : 0;
    }

    private static synchronized void ensureServerStarted() throws Exception {
        if (sServer != null && !sServer.isClosed() && sPort > 0) return;
        sServer = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        sPort = sServer.getLocalPort();
        Thread t = new Thread(() -> {
            while (sServer != null && !sServer.isClosed()) {
                try {
                    Socket sock = sServer.accept();
                    handleClient(sock);
                } catch (Throwable ignored) {}
            }
        }, "LocalSoRamServer");
        t.setDaemon(true);
        t.start();
    }

    private static void handleClient(Socket sock) {
        try (Socket s = sock) {
            byte[] data = sSoBytes;
            OutputStream os = s.getOutputStream();
            if (data == null) {
                os.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
                os.flush();
                return;
            }
            String hdr = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: application/octet-stream\r\n"
                    + "Content-Length: " + data.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            os.write(hdr.getBytes());
            os.write(data);
            os.flush();
        } catch (Throwable ignored) {}
    }
}
