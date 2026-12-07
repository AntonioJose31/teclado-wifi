package com.teclado.receptor;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

public class MainActivity extends Activity {
    private TextView info;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setTextSize(22f);
        title.setText("Receptor Teclado WiFi");
        root.addView(title);

        TextView steps = new TextView(this);
        steps.setPadding(0, pad, 0, pad);
        steps.setText("1. Conecta esta tablet al punto de acceso WiFi del móvil.\n"
                + "2. Pulsa el botón y activa «Teclado WiFi (receptor)» en Accesibilidad.\n"
                + "3. En el móvil, pulsa Conectar (encuentra la tablet sola; si no, escribe la IP de abajo).");
        root.addView(steps);

        Button open = new Button(this);
        open.setText("Abrir ajustes de accesibilidad");
        open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        root.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        info = new TextView(this);
        info.setTextSize(20f);
        info.setPadding(0, pad, 0, 0);
        root.addView(info);

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        StringBuilder sb = new StringBuilder("IP de esta tablet:\n");
        boolean any = false;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        sb.append(a.getHostAddress()).append("\n");
                        any = true;
                    }
                }
            }
        } catch (Exception ignored) { }
        if (!any) sb.append("(no se encontró; ¿está conectada al WiFi?)");
        info.setText(sb.toString());
    }
}
