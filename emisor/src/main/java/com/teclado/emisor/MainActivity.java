package com.teclado.emisor;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PORT = 5000;
    private static final int DISCOVERY_PORT = 5001;
    private static final float SENS = 2.0f;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Socket socket;
    private PrintWriter out;
    private TextView status;
    private EditText ipField;
    private EditText typeField;
    private boolean suppress = false;

    interface Sender { void send(String line); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final float d = getResources().getDisplayMetrics().density;
        final int pad = (int) (8 * d);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        // Fila de conexión
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        ipField = new EditText(this);
        ipField.setHint("IP de la tablet (vacío = buscar sola)");
        ipField.setSingleLine(true);
        ipField.setInputType(InputType.TYPE_CLASS_PHONE);
        SharedPreferences sp = getSharedPreferences("p", Context.MODE_PRIVATE);
        ipField.setText(sp.getString("ip", ""));
        row1.addView(ipField, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button connect = new Button(this);
        connect.setText("Conectar");
        connect.setOnClickListener(v -> connect());
        row1.addView(connect);
        root.addView(row1);

        status = new TextView(this);
        status.setText("Sin conectar");
        root.addView(status);

        // Touchpad + franja de scroll
        LinearLayout padRow = new LinearLayout(this);
        padRow.setOrientation(LinearLayout.HORIZONTAL);
        Sender s = this::send;
        TouchPad pad1 = new TouchPad(this, false, s, "Desliza aquí para mover el ratón");
        TouchPad pad2 = new TouchPad(this, true, s, "Scroll");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.setMargins(0, pad, pad, pad);
        padRow.addView(pad1, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams((int) (70 * d), ViewGroup.LayoutParams.MATCH_PARENT);
        lp2.setMargins(0, pad, 0, pad);
        padRow.addView(pad2, lp2);
        root.addView(padRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Dos botones de ratón
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        Button left = new Button(this);
        left.setText("Clic izquierdo");
        left.setOnClickListener(v -> send("L"));
        Button right = new Button(this);
        right.setText("Clic derecho (Atrás)");
        right.setOnClickListener(v -> send("R"));
        btnRow.addView(left, new LinearLayout.LayoutParams(0, (int) (64 * d), 1f));
        btnRow.addView(right, new LinearLayout.LayoutParams(0, (int) (64 * d), 1f));
        root.addView(btnRow);

        // Inicio / Recientes
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        Button home = new Button(this);
        home.setText("Inicio");
        home.setOnClickListener(v -> send("H"));
        Button recents = new Button(this);
        recents.setText("Recientes");
        recents.setOnClickListener(v -> send("V"));
        navRow.addView(home, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        navRow.addView(recents, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(navRow);

        // Campo para escribir
        typeField = new EditText(this);
        typeField.setHint("Escribe aquí y se envía a la tablet");
        typeField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        typeField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void afterTextChanged(Editable e) {
                if (!suppress && e.length() > 200) {
                    suppress = true;
                    e.clear();
                    suppress = false;
                }
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppress) return;
                for (int i = 0; i < before; i++) send("D");
                if (count > 0) send("T " + escape(s.subSequence(start, start + count).toString()));
            }
        });
        root.addView(typeField);

        setContentView(root);
    }

    private static String escape(String t) {
        return t.replace("\\", "\\\\").replace("\n", "\\n");
    }

    private void setStatus(final String t) {
        runOnUiThread(() -> status.setText(t));
    }

    private void connect() {
        final String ip = ipField.getText().toString().trim();
        setStatus("Conectando...");
        io.execute(() -> {
            try {
                if (socket != null) socket.close();
            } catch (Exception ignored) { }
            out = null;
            if (!ip.isEmpty() && tryConnect(ip, 2000)) return;
            setStatus("Buscando la tablet en la red...");
            final String found = discover();
            if (found == null) {
                setStatus("No se encontró la tablet. Comprueba que está conectada al WiFi del móvil "
                        + "y que «Teclado WiFi (receptor)» está activado en Accesibilidad.");
                return;
            }
            runOnUiThread(() -> ipField.setText(found));
            tryConnect(found, 4000);
        });
    }

    private boolean tryConnect(String ip, int timeoutMs) {
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(ip, PORT), timeoutMs);
            s.setTcpNoDelay(true);
            socket = s;
            out = new PrintWriter(new BufferedWriter(
                    new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8)), false);
            getSharedPreferences("p", Context.MODE_PRIVATE).edit().putString("ip", ip).apply();
            setStatus("Conectado a " + ip);
            return true;
        } catch (Exception e) {
            setStatus("No se pudo conectar a " + ip + ". ¿Está activado el servicio en Accesibilidad de la tablet?");
            return false;
        }
    }

    /** Envía un aviso por difusión y devuelve la IP de la tablet que responda, o null. */
    private String discover() {
        try (DatagramSocket ds = new DatagramSocket()) {
            ds.setBroadcast(true);
            ds.setSoTimeout(700);
            byte[] msg = "TECLADO?".getBytes(StandardCharsets.UTF_8);
            byte[] buf = new byte[64];
            for (int attempt = 0; attempt < 4; attempt++) {
                for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        InetAddress b = ia.getBroadcast();
                        if (b == null) continue;
                        try {
                            ds.send(new DatagramPacket(msg, msg.length, b, DISCOVERY_PORT));
                        } catch (Exception ignored) { }
                    }
                }
                try {
                    DatagramPacket in = new DatagramPacket(buf, buf.length);
                    ds.receive(in);
                    String r = new String(in.getData(), 0, in.getLength(), StandardCharsets.UTF_8);
                    if (r.startsWith("TECLADO!")) return in.getAddress().getHostAddress();
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void send(final String line) {
        io.execute(() -> {
            PrintWriter w = out;
            if (w == null) return;
            w.print(line + "\n");
            w.flush();
            if (w.checkError()) {
                out = null;
                setStatus("Desconectado");
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.execute(() -> {
            try {
                if (socket != null) socket.close();
            } catch (Exception ignored) { }
        });
        io.shutdown();
    }

    /** Superficie táctil: mueve el ratón o hace scroll. */
    static class TouchPad extends View {
        private final boolean scroll;
        private final Sender sender;
        private final String label;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tx = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float lx, ly, downX, downY, acc;
        private long downT;
        private boolean moved;

        TouchPad(Context c, boolean scroll, Sender sender, String label) {
            super(c);
            this.scroll = scroll;
            this.sender = sender;
            this.label = label;
            bg.setColor(Color.rgb(225, 228, 232));
            tx.setColor(Color.GRAY);
            tx.setTextSize(36f);
            tx.setTextAlign(Paint.Align.CENTER);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), 24f, 24f, bg);
            if (!scroll) canvas.drawText(label, getWidth() / 2f, getHeight() / 2f, tx);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lx = x; ly = y; downX = x; downY = y;
                    downT = System.currentTimeMillis();
                    moved = false; acc = 0;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = x - lx, dy = y - ly;
                    lx = x; ly = y;
                    if (Math.hypot(x - downX, y - downY) > 20) moved = true;
                    if (scroll) {
                        acc += dy;
                        if (Math.abs(acc) >= 60) {
                            sender.send("S " + Math.round(acc));
                            acc = 0;
                        }
                    } else if (dx != 0 || dy != 0) {
                        sender.send(String.format(Locale.US, "M %.1f %.1f", dx * SENS, dy * SENS));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!scroll && !moved && System.currentTimeMillis() - downT < 250) {
                        sender.send("L");
                    }
                    return true;
                default:
                    return true;
            }
        }
    }
}
