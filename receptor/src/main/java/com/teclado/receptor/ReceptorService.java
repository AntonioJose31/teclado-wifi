package com.teclado.receptor;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class ReceptorService extends AccessibilityService {
    static final int PORT = 5000;
    static final int DISCOVERY_PORT = 5001;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private CursorView cursor;
    private WindowManager.LayoutParams lp;
    private int sw, sh;
    private float cx, cy;
    private volatile boolean running;
    private ServerSocket server;
    private DatagramSocket discovery;
    private WifiManager.MulticastLock mlock;

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (cursor != null) return;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        updateScreenSize();
        cx = sw / 2f;
        cy = sh / 2f;

        int size = (int) (32 * getResources().getDisplayMetrics().density);
        cursor = new CursorView(this);
        lp = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = (int) cx;
        lp.y = (int) cy;
        wm.addView(cursor, lp);

        running = true;
        try {
            WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                mlock = wifi.createMulticastLock("teclado-wifi");
                mlock.setReferenceCounted(false);
                mlock.acquire();
            }
        } catch (Exception ignored) { }
        new Thread(this::serverLoop, "receptor-server").start();
        new Thread(this::discoveryLoop, "receptor-discovery").start();
    }

    private void updateScreenSize() {
        if (Build.VERSION.SDK_INT >= 30) {
            Rect r = wm.getMaximumWindowMetrics().getBounds();
            sw = r.width();
            sh = r.height();
        } else {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            sw = dm.widthPixels;
            sh = dm.heightPixels;
        }
    }

    /** Responde a los avisos "TECLADO?" del móvil para que encuentre la IP solo. */
    private void discoveryLoop() {
        try {
            discovery = new DatagramSocket(null);
            discovery.setReuseAddress(true);
            discovery.setBroadcast(true);
            discovery.bind(new InetSocketAddress(DISCOVERY_PORT));
            byte[] buf = new byte[64];
            byte[] reply = "TECLADO!".getBytes(StandardCharsets.UTF_8);
            while (running) {
                DatagramPacket in = new DatagramPacket(buf, buf.length);
                discovery.receive(in);
                String msg = new String(in.getData(), 0, in.getLength(), StandardCharsets.UTF_8);
                if (msg.startsWith("TECLADO?")) {
                    discovery.send(new DatagramPacket(reply, reply.length, in.getAddress(), in.getPort()));
                }
            }
        } catch (Exception ignored) { }
    }

    private void serverLoop() {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT));
        } catch (Exception e) {
            return;
        }
        while (running) {
            try {
                Socket s = server.accept();
                s.setTcpNoDelay(true);
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                String line;
                while (running && (line = r.readLine()) != null) {
                    process(line);
                }
                s.close();
            } catch (Exception e) {
                if (!running) break;
            }
        }
    }

    private void process(String line) {
        if (line.isEmpty()) return;
        final String[] p = line.split(" ", 2);
        final String arg = p.length > 1 ? p[1] : "";
        try {
            switch (p[0]) {
                case "M": {
                    String[] v = arg.split(" ");
                    final float dx = Float.parseFloat(v[0]);
                    final float dy = Float.parseFloat(v[1]);
                    main.post(() -> moveCursor(dx, dy));
                    break;
                }
                case "L": main.post(this::click); break;
                case "R": main.post(() -> performGlobalAction(GLOBAL_ACTION_BACK)); break;
                case "H": main.post(() -> performGlobalAction(GLOBAL_ACTION_HOME)); break;
                case "V": main.post(() -> performGlobalAction(GLOBAL_ACTION_RECENTS)); break;
                case "S": {
                    final float dy = Float.parseFloat(arg.trim());
                    main.post(() -> scroll(dy));
                    break;
                }
                case "T": {
                    final String text = unescape(arg);
                    main.post(() -> typeText(text));
                    break;
                }
                case "D": main.post(this::backspace); break;
                default: break;
            }
        } catch (Exception ignored) { }
    }

    private static String unescape(String t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < t.length()) {
                char n = t.charAt(++i);
                sb.append(n == 'n' ? '\n' : n);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private void moveCursor(float dx, float dy) {
        updateScreenSize();
        cx = Math.max(0, Math.min(sw - 1, cx + dx));
        cy = Math.max(0, Math.min(sh - 1, cy + dy));
        lp.x = (int) cx;
        lp.y = (int) cy;
        wm.updateViewLayout(cursor, lp);
    }

    private void click() {
        Path path = new Path();
        path.moveTo(cx, cy);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 50))
                .build();
        dispatchGesture(g, null, null);
    }

    private void scroll(float dy) {
        float endY = Math.max(1, Math.min(sh - 2, cy + dy * 3));
        Path path = new Path();
        path.moveTo(cx, cy);
        path.lineTo(cx, endY);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 150))
                .build();
        dispatchGesture(g, null, null);
    }

    private AccessibilityNodeInfo focusedInput() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        return root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
    }

    private String currentText(AccessibilityNodeInfo n) {
        CharSequence cur = n.getText();
        if (cur == null || n.isShowingHintText()) return "";
        return cur.toString();
    }

    private void setText(AccessibilityNodeInfo n, String t) {
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t);
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    private void typeText(String t) {
        AccessibilityNodeInfo n = focusedInput();
        if (n == null) return;
        setText(n, currentText(n) + t);
    }

    private void backspace() {
        AccessibilityNodeInfo n = focusedInput();
        if (n == null) return;
        String base = currentText(n);
        if (base.isEmpty()) return;
        setText(n, base.substring(0, base.length() - 1));
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        running = false;
        try {
            if (server != null) server.close();
        } catch (Exception ignored) { }
        try {
            if (discovery != null) discovery.close();
        } catch (Exception ignored) { }
        try {
            if (mlock != null && mlock.isHeld()) mlock.release();
        } catch (Exception ignored) { }
        if (cursor != null && wm != null) {
            try {
                wm.removeView(cursor);
            } catch (Exception ignored) { }
            cursor = null;
        }
    }

    /** Flecha blanca con borde negro. */
    static class CursorView extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path p = new Path();

        CursorView(Context c) {
            super(c);
            fill.setColor(Color.WHITE);
            stroke.setColor(Color.BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(3f);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = getWidth();
            p.reset();
            p.moveTo(2, 2);
            p.lineTo(2, s * 0.85f);
            p.lineTo(s * 0.25f, s * 0.65f);
            p.lineTo(s * 0.5f, s * 0.95f);
            p.lineTo(s * 0.65f, s * 0.85f);
            p.lineTo(s * 0.4f, s * 0.55f);
            p.lineTo(s * 0.75f, s * 0.55f);
            p.close();
            canvas.drawPath(p, fill);
            canvas.drawPath(p, stroke);
        }
    }
}
