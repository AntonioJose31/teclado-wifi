package com.teclado.receptor;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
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
    private TextView state;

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
        open.setText("Activar Teclado WiFi (ir a Accesibilidad)");
        open.setOnClickListener(v -> openServiceSettings());
        root.addView(open, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        state = new TextView(this);
        state.setTextSize(18f);
        state.setPadding(0, pad, 0, 0);
        root.addView(state);

        TextView hint = new TextView(this);
        hint.setPadding(0, pad, 0, 0);
        hint.setText("Si Android dice «Ajuste restringido» o no deja activarlo: Ajustes > Aplicaciones > "
                + "Teclado WiFi (receptor) > menú de tres puntos (arriba a la derecha) > "
                + "«Permitir ajustes restringidos», y vuelve a intentarlo.");
        root.addView(hint);

        info = new TextView(this);
        info.setTextSize(20f);
        info.setPadding(0, pad, 0, 0);
        root.addView(info);

        setContentView(root);
    }

    private ComponentName serviceComponent() {
        return new ComponentName(this, ReceptorService.class);
    }

    private boolean serviceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        String me = serviceComponent().flattenToString();
        String meShort = serviceComponent().flattenToShortString();
        for (String c : enabled.split(":")) {
            if (c.equalsIgnoreCase(me) || c.equalsIgnoreCase(meShort)) return true;
        }
        return false;
    }

    /** Abre Accesibilidad y, donde Android lo permite, resalta directamente nuestro servicio. */
    private void openServiceSettings() {
        String key = serviceComponent().flattenToString();
        Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", key);
        i.putExtra(":settings:fragment_args_key", key);
        i.putExtra(":settings:show_fragment_args", args);
        try {
            startActivity(i);
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean on = serviceEnabled();
        state.setText(on ? "✔ Servicio activado: ya puedes conectar desde el móvil."
                : "✘ Servicio desactivado: pulsa el botón y activa «Teclado WiFi (receptor)».");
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
