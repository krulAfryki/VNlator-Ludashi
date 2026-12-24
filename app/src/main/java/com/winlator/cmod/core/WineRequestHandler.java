package com.winlator.cmod.core;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.Log;

import androidx.preference.PreferenceManager;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Serves requests of programs in the guest: opening a web page (Wine's winebrowser) or a document (vnopen.exe) and the
 * clipboard (vnclip.exe,
 * Winlator runtimes). The guest connects to 127.0.0.1, so nothing else is listened on: the port gives access to the
 * phone's clipboard and must not be reachable from the network.
 */
public class WineRequestHandler {
    private static final String TAG = "WineRequestHandler";
    static final int PORT = 20000;
    static final int MAX_URL_BYTES = 16 * 1024;
    static final int MAX_CLIPBOARD_BYTES = 1024 * 1024;
    private static final int CF_UNICODETEXT = 13;

    abstract class RequestCodes {
        static final int OPEN_URL = 1;
        static final int GET_WINE_CLIPBOARD = 2;
        static final int SET_WINE_CLIPBAORD = 3;
        static final int OPEN_FILE = 4;
    }

    static final int MAX_PATH_BYTES = 4096;

    /** Shows what the guest asked for; the handler itself decides nothing about files. */
    public interface Opener {
        /** A Windows path (vnopen.exe). False: refused. */
        boolean openFile(String windowsPath);
        void openWeb(String url);
    }

    private final Context context;
    private final ClipboardSync clipboardSync = new ClipboardSync();
    private volatile ServerSocket serverSocket;
    private volatile boolean stopped;

    private final Opener opener;

    public WineRequestHandler(Context context, Opener opener) {
        this.context = context;
        this.opener = opener;
    }

    public void start() {
        stopped = false;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try (ServerSocket server = new ServerSocket()) {
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 8);
                serverSocket = server;
                while (!stopped) {
                    try (Socket socket = server.accept()) {
                        socket.setSoTimeout(5000);
                        DataInputStream inputStream = new DataInputStream(socket.getInputStream());
                        DataOutputStream outputStream = new DataOutputStream(socket.getOutputStream());
                        handleRequest(inputStream, outputStream, inputStream.readInt());
                        outputStream.flush();
                    } catch (IOException | RuntimeException e) {
                        // One bad request must not end the server.
                        if (!stopped) Log.w(TAG, "Request failed: " + e);
                    }
                }
            } catch (IOException e) {
                if (!stopped) Log.w(TAG, "Cannot listen: " + e);
            }
        });
        executor.shutdown();
    }

    public void stop() {
        stopped = true;
        ServerSocket server = serverSocket;
        if (server != null) {
            try {
                server.close();
            } catch (IOException e) {
            }
        }
    }

    public void handleRequest(DataInputStream inputStream, DataOutputStream outputStream, int requestCode) throws IOException {
        switch(requestCode) {
            case RequestCodes.OPEN_URL:
                openURL(inputStream);
                break;
            case RequestCodes.GET_WINE_CLIPBOARD:
                getWineClipboard(inputStream);
                break;
            case RequestCodes.SET_WINE_CLIPBAORD:
                setWineClipboard(outputStream);
                break;
            case RequestCodes.OPEN_FILE:
                String path = new String(readBytes(inputStream, MAX_PATH_BYTES), StandardCharsets.UTF_8);
                outputStream.writeInt(opener.openFile(path) ? 0 : 1);
                break;
        }
    }

    private boolean isEnabled(String preference) {
        return PreferenceManager.getDefaultSharedPreferences(context).getBoolean(preference, false);
    }

    static byte[] readBytes(DataInputStream inputStream, int max) throws IOException {
        int length = inputStream.readInt();
        if (length < 0 || length > max) throw new IOException("Request of " + length + " bytes");
        byte[] data = new byte[length];
        inputStream.readFully(data);
        return data;
    }

    static boolean isWebUrl(String url) {
        return url.regionMatches(true, 0, "http://", 0, 7) || url.regionMatches(true, 0, "https://", 0, 8);
    }

    private void openURL(DataInputStream inputStream) throws IOException {
        String url = new String(readBytes(inputStream, MAX_URL_BYTES), StandardCharsets.UTF_8).replace("\0", "").trim();
        if (!isEnabled("open_with_android_browser") || !isWebUrl(url)) {
            Log.w(TAG, "OPEN_URL refused");
            return;
        }
        opener.openWeb(url);
    }

    private String androidClipboardText(ClipboardManager clipboardManager) {
        ClipData clipData = clipboardManager.getPrimaryClip();
        if (clipData == null || clipData.getItemCount() == 0) return null;
        CharSequence text = clipData.getItemAt(0).getText();
        return text == null ? null : text.toString();
    }

    private void getWineClipboard(DataInputStream inputStream) throws IOException {
        int format = inputStream.readInt();
        byte[] data = readBytes(inputStream, MAX_CLIPBOARD_BYTES);
        if (format != CF_UNICODETEXT || !isEnabled("share_android_clipboard")) return;
        ClipboardManager clipboardManager = (ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
        String text = clipboardSync.acceptFromGuest(new String(data, StandardCharsets.UTF_16LE),
                androidClipboardText(clipboardManager));
        if (text != null) clipboardManager.setPrimaryClip(ClipData.newPlainText("", text));
    }

    private void setWineClipboard(DataOutputStream outputStream) throws IOException {
        String text = null;
        if (isEnabled("share_android_clipboard"))
            text = androidClipboardText((ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE));
        if (text != null && text.length() > MAX_CLIPBOARD_BYTES / 4) text = text.substring(0, MAX_CLIPBOARD_BYTES / 4);
        byte[] data = (clipboardSync.serveToGuest(text) + "\0").getBytes(StandardCharsets.UTF_16LE);
        outputStream.writeInt(CF_UNICODETEXT);
        outputStream.writeInt(data.length);
        outputStream.write(data);
    }
}
