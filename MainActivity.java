package com.livecanvas.studio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * LiveCanvas Studio v8.0 — Android-оболочка поверх нативной C++17 NDK библиотеки (liblivecanvas.so).
 * Добавлено: запрос разрешений при старте, автосоздание и автосохранение в Documents/LiveCanvasStudio.
 */
public class MainActivity extends Activity {

    static {
        System.loadLibrary("livecanvas");
    }

    private native byte[] nativeLoadAppCore();
    private native String nativeGetEngineInfo();
    private native String nativeGetAppSignature();

    private static final int FILE_CHOOSER_REQ = 1001;
    private static final int PERMISSION_REQ = 2002;
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPressTime = 0;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN
        );
        getWindow().setFlags(
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        );
        getWindow().getDecorView().setBackgroundColor(Color.parseColor("#0b0c10"));

        // Запрос разрешений на работу с папкой Документы и медиа при старте
        requestStoragePermissionsIfNeeded(false);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0b0c10"));
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView view,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
            ) {
                if (MainActivity.this.filePathCallback != null) {
                    MainActivity.this.filePathCallback.onReceiveValue(null);
                }
                MainActivity.this.filePathCallback = filePathCallback;
                try {
                    Intent intent = fileChooserParams.createIntent();
                    startActivityForResult(intent, FILE_CHOOSER_REQ);
                    return true;
                } catch (Exception e) {
                    MainActivity.this.filePathCallback = null;
                    Toast.makeText(MainActivity.this, "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
        });

        setContentView(webView);
        applyImmersiveMode();

        byte[] coreBytes = nativeLoadAppCore();
        String appPayload = (coreBytes != null && coreBytes.length > 0)
                ? new String(coreBytes, StandardCharsets.UTF_8)
                : "<html><body style='background:#0b0c10;color:#fff;padding:24px;'>Ошибка C++ ядра</body></html>";
        webView.loadDataWithBaseURL("https://livecanvas.local/", appPayload, "text/html", "UTF-8", null);
    }

    private void requestStoragePermissionsIfNeeded(boolean notifyIfAlreadyGranted) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            ensureDocumentsFolderLegacy();
            return;
        }
        List<String> needed = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.READ_MEDIA_IMAGES") != PackageManager.PERMISSION_GRANTED) {
                needed.add("android.permission.READ_MEDIA_IMAGES");
            }
            if (checkSelfPermission("android.permission.READ_MEDIA_VIDEO") != PackageManager.PERMISSION_GRANTED) {
                needed.add("android.permission.READ_MEDIA_VIDEO");
            }
        } else {
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q &&
                    checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }

        if (!needed.isEmpty()) {
            requestPermissions(needed.toArray(new String[0]), PERMISSION_REQ);
        } else {
            ensureDocumentsFolderLegacy();
            if (notifyIfAlreadyGranted) {
                Toast.makeText(this, "✅ Доступ к папке Документы/LiveCanvasStudio активен", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void ensureDocumentsFolderLegacy() {
        try {
            File docsDir = new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    "LiveCanvasStudio"
            );
            if (!docsDir.exists()) {
                docsDir.mkdirs();
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQ) {
            ensureDocumentsFolderLegacy();
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted) {
                Toast.makeText(this, "📁 Разрешение получено! Папка Документы/LiveCanvasStudio готова.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void writeBytesToDocuments(String safeName, String mimeType, byte[] bytes, boolean overwrite) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Uri collection = MediaStore.Files.getContentUri("external");
            String relPath = Environment.DIRECTORY_DOCUMENTS + "/LiveCanvasStudio/";
            Uri targetUri = null;

            if (overwrite) {
                String sel = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
                try (Cursor c = getContentResolver().query(collection, new String[]{MediaStore.MediaColumns._ID}, sel, new String[]{safeName, relPath}, null)) {
                    if (c != null && c.moveToFirst()) {
                        long id = c.getLong(0);
                        targetUri = Uri.withAppendedPath(collection, String.valueOf(id));
                    }
                } catch (Exception ignored) {}
            }

            if (targetUri == null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, safeName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType != null ? mimeType : "application/octet-stream");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
                targetUri = getContentResolver().insert(collection, values);
            }

            if (targetUri != null) {
                try (OutputStream out = getContentResolver().openOutputStream(targetUri, "wt")) {
                    if (out != null) {
                        out.write(bytes);
                        out.flush();
                    }
                }
            }
        } else {
            File dir = new File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    "LiveCanvasStudio"
            );
            if (!dir.exists()) dir.mkdirs();
            File outFile = new File(dir, safeName);
            try (FileOutputStream fos = new FileOutputStream(outFile, false)) {
                fos.write(bytes);
                fos.flush();
            }
        }
    }

    private void applyImmersiveMode() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersiveMode();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ) {
            if (filePathCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK && data != null) {
                    String dataStr = data.getDataString();
                    if (dataStr != null) results = new Uri[]{Uri.parse(dataStr)};
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBackPressTime < 2000) {
            super.onBackPressed();
        } else {
            lastBackPressTime = now;
            Toast.makeText(this, "Нажмите «Назад» ещё раз для выхода", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    private class AndroidBridge {
        @JavascriptInterface
        public String getNativeEngineInfo() {
            return nativeGetEngineInfo();
        }

        @JavascriptInterface
        public String getAppSignature() {
            return nativeGetAppSignature();
        }

        @JavascriptInterface
        public void requestDocumentsPermission() {
            runOnUiThread(() -> requestStoragePermissionsIfNeeded(true));
        }

        @JavascriptInterface
        public void autoSaveToDocuments(final String fileName, final String utf8Json) {
            new Thread(() -> {
                try {
                    String safeName = fileName.replaceAll("[^a-zA-Z0-9._а-яА-ЯёЁ-]", "_");
                    byte[] bytes = utf8Json.getBytes(StandardCharsets.UTF_8);
                    writeBytesToDocuments(safeName, "application/json", bytes, true);
                } catch (Exception ignored) {}
            }).start();
        }

        @JavascriptInterface
        public void setSecureScreen(final boolean enabled) {
            runOnUiThread(() -> {
                if (enabled) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            });
        }

        @JavascriptInterface
        public void vibrate(final int ms) {
            try {
                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (v == null || !v.hasVibrator()) return;
                int dur = Math.max(5, Math.min(120, ms));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createOneShot(dur, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    v.vibrate(dur);
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void saveFile(final String fileName, final String mimeType, final String base64Data, final boolean isPrivate) {
            new Thread(() -> {
                try {
                    byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
                    String safeName = fileName.replaceAll("[^a-zA-Z0-9._а-яА-ЯёЁ-]", "_");

                    if (isPrivate) {
                        File vaultDir = new File(getExternalFilesDir(null), "PrivateVault");
                        if (!vaultDir.exists()) vaultDir.mkdirs();
                        File nomedia = new File(vaultDir, ".nomedia");
                        if (!nomedia.exists()) nomedia.createNewFile();
                        File outFile = new File(vaultDir, safeName);
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            fos.write(bytes);
                            fos.flush();
                        }
                        runOnUiThread(() -> Toast.makeText(
                                MainActivity.this,
                                "🔒 Сохранено в скрытый сейф: " + safeName,
                                Toast.LENGTH_LONG
                        ).show());
                        return;
                    }

                    writeBytesToDocuments(safeName, mimeType, bytes, false);
                    runOnUiThread(() -> Toast.makeText(
                            MainActivity.this,
                            "📁 Сохранено в Документы/LiveCanvasStudio/" + safeName,
                            Toast.LENGTH_LONG
                    ).show());
                } catch (final Exception e) {
                    runOnUiThread(() -> Toast.makeText(
                            MainActivity.this,
                            "Ошибка сохранения: " + e.getMessage(),
                            Toast.LENGTH_LONG
                    ).show());
                }
            }).start();
        }
    }
}
