package com.example.checkers;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.io.BufferedReader;
import java.io.Closeable;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final UUID ID = UUID.fromString("7b0c6a52-2f1e-4d7a-9c3e-5a1f8e2b9d41");
    private WebView web;
    private volatile BluetoothServerSocket server;
    private volatile BluetoothSocket socket;
    private volatile int session;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(this, "Android");
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);
    }

    @Override
    protected void onDestroy() {
        closeAll();
        super.onDestroy();
    }

    private void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript(code, null));
    }

    private void status(String text) {
        js("btStatus('" + text + "')");
    }

    private BluetoothAdapter ready() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.BLUETOOTH_CONNECT}, 1);
            status("Allow Bluetooth, then tap the button again.");
            return null;
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            status("Turn on Bluetooth first.");
            return null;
        }
        return adapter;
    }

    @JavascriptInterface
    public void host() {
        runOnUiThread(() -> {
            BluetoothAdapter adapter = ready();
            if (adapter == null) return;
            closeAll();
            int mine = session;
            status("Waiting for the other player to join...");
            new Thread(() -> {
                try {
                    server = adapter.listenUsingRfcommWithServiceRecord("Checkers", ID);
                    BluetoothSocket s = server.accept();
                    close(server);
                    listen(s, true, mine);
                } catch (Exception e) {
                    if (mine == session) status("Could not host. Try again.");
                }
            }).start();
        });
    }

    @JavascriptInterface
    public void join() {
        runOnUiThread(() -> {
            BluetoothAdapter adapter = ready();
            if (adapter == null) return;
            List<BluetoothDevice> devices = new ArrayList<>(adapter.getBondedDevices());
            if (devices.isEmpty()) {
                status("Pair the two phones in Bluetooth settings first.");
                return;
            }
            String[] names = new String[devices.size()];
            for (int i = 0; i < names.length; i++) names[i] = devices.get(i).getName();
            new AlertDialog.Builder(this).setTitle("Choose the host phone")
                    .setItems(names, (d, i) -> connect(devices.get(i))).show();
        });
    }

    private void connect(BluetoothDevice device) {
        closeAll();
        int mine = session;
        status("Connecting...");
        new Thread(() -> {
            try {
                BluetoothSocket s = device.createRfcommSocketToServiceRecord(ID);
                socket = s;
                s.connect();
                listen(s, false, mine);
            } catch (Exception e) {
                if (mine == session) status("Could not connect. Tap host on the other phone first.");
            }
        }).start();
    }

    private void listen(BluetoothSocket s, boolean host, int mine) {
        socket = s;
        js("btConnected(" + host + ")");
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
            String line;
            while ((line = in.readLine()) != null) {
                if (line.matches("new|\\[[0-9,]+\\]")) js("btMessage('" + line + "')");
            }
        } catch (Exception ignored) {
        }
        if (mine == session) js("btLost()");
    }

    @JavascriptInterface
    public void send(String line) {
        try {
            OutputStream out = socket.getOutputStream();
            out.write((line + "\n").getBytes("UTF-8"));
            out.flush();
        } catch (Exception e) {
            closeAll();
            js("btLost()");
        }
    }

    private void closeAll() {
        session++;
        close(server);
        close(socket);
    }

    private void close(Closeable c) {
        try {
            if (c != null) c.close();
        } catch (Exception ignored) {
        }
    }
}
