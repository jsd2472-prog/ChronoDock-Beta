package com.jsdconcepts.chronodock.studio;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String VIRTUAL_HOST = "appassets.androidplatform.net";
    private static final String ENTRY_URL = "https://" + VIRTUAL_HOST + "/assets/studio/mobile.html";
    private static final String STORE_FILENAME = "chronodock_mobile_projects.json";

    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_SAVE_BUNDLE = 1002;
    private static final int REQ_OPEN_BUNDLE = 1003;
    private static final int REQ_CAMERA_PERM = 1004;

    private WebView webView;
    private final ExecutorService ioPool = Executors.newCachedThreadPool();

    private ValueCallback<Uri[]> pendingFileChooserCallback;
    private PermissionRequest pendingWebPermissionRequest;
    private String pendingSaveContent;
    private String pendingSaveFilename;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0B0E14"));
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);

        webView.addJavascriptInterface(new MobileBridge(), "ChronoMobileBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                // Strictly keep the offline WebView locked to bundled local app assets
                return uri == null || !VIRTUAL_HOST.equalsIgnoreCase(uri.getHost());
            }

            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && VIRTUAL_HOST.equalsIgnoreCase(uri.getHost())) {
                    String path = uri.getPath();
                    if (path != null && path.startsWith("/assets/")) {
                        String assetPath = path.substring("/assets/".length());
                        try {
                            InputStream is = getAssets().open(assetPath);
                            String mime = guessMime(assetPath);
                            Map<String, String> headers = new HashMap<>();
                            headers.put("Access-Control-Allow-Origin", "*");
                            headers.put("Cache-Control", "no-cache");
                            return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, is);
                        } catch (Exception ignored) {
                            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", null, null);
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(
                    WebView webView,
                    ValueCallback<Uri[]> filePathCallback,
                    FileChooserParams fileChooserParams
            ) {
                if (pendingFileChooserCallback != null) {
                    pendingFileChooserCallback.onReceiveValue(null);
                }
                pendingFileChooserCallback = filePathCallback;
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                String[] accepts = fileChooserParams != null ? fileChooserParams.getAcceptTypes() : null;
                if (accepts != null && accepts.length > 0 && accepts[0] != null && !accepts[0].isEmpty()) {
                    intent.setType(accepts[0].contains("image") ? "image/*" : "*/*");
                } else {
                    intent.setType("*/*");
                }
                try {
                    startActivityForResult(Intent.createChooser(intent, "Select File"), REQ_FILE_CHOOSER);
                } catch (Exception e) {
                    pendingFileChooserCallback = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    boolean wantsCamera = false;
                    for (String r : request.getResources()) {
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                            wantsCamera = true;
                            break;
                        }
                    }
                    if (wantsCamera) {
                        if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA)
                                == PackageManager.PERMISSION_GRANTED) {
                            request.grant(request.getResources());
                        } else {
                            pendingWebPermissionRequest = request;
                            ActivityCompat.requestPermissions(
                                    MainActivity.this,
                                    new String[]{Manifest.permission.CAMERA},
                                    REQ_CAMERA_PERM
                            );
                        }
                    } else {
                        request.deny();
                    }
                });
            }
        });

        webView.loadUrl(ENTRY_URL);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        ioPool.shutdownNow();
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA_PERM && pendingWebPermissionRequest != null) {
            PermissionRequest req = pendingWebPermissionRequest;
            pendingWebPermissionRequest = null;
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                req.grant(req.getResources());
            } else {
                req.deny();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_FILE_CHOOSER) {
            if (pendingFileChooserCallback != null) {
                Uri[] result = (resultCode == Activity.RESULT_OK && data != null && data.getData() != null)
                        ? new Uri[]{data.getData()}
                        : null;
                pendingFileChooserCallback.onReceiveValue(result);
                pendingFileChooserCallback = null;
            }
            return;
        }

        if (requestCode == REQ_SAVE_BUNDLE) {
            String content = pendingSaveContent;
            String fname = pendingSaveFilename != null ? pendingSaveFilename : "WatchFace.chronodock";
            pendingSaveContent = null;
            pendingSaveFilename = null;
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null || content == null) {
                notifyExportDone(false, "Save canceled.");
                return;
            }
            Uri targetUri = data.getData();
            ioPool.execute(() -> {
                try (OutputStream os = getContentResolver().openOutputStream(targetUri)) {
                    if (os == null) throw new Exception("Unable to open output file.");
                    os.write(content.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    notifyExportDone(true, "Saved " + fname);
                } catch (Exception e) {
                    notifyExportDone(false, "Save failed: " + e.getMessage());
                }
            });
            return;
        }

        if (requestCode == REQ_OPEN_BUNDLE) {
            if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
                notifyImportFile("", "", "CANCELED");
                return;
            }
            Uri srcUri = data.getData();
            ioPool.execute(() -> {
                try {
                    String name = queryDisplayName(srcUri);
                    try (InputStream is = getContentResolver().openInputStream(srcUri)) {
                        if (is == null) throw new Exception("Unable to read selected file.");
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = is.read(buf)) > 0) {
                            baos.write(buf, 0, n);
                        }
                        String text = new String(baos.toByteArray(), StandardCharsets.UTF_8);
                        notifyImportFile(name, text, "");
                    }
                } catch (Exception e) {
                    notifyImportFile("", "", "Read failed: " + e.getMessage());
                }
            });
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return "import.chronodock";
    }

    private void evalJs(String js) {
        runOnUiThread(() -> {
            if (webView != null) {
                webView.evaluateJavascript(js, null);
            }
        });
    }

    private void notifyExportDone(boolean ok, String msg) {
        evalJs("window.__onChronoExportDone && window.__onChronoExportDone("
                + (ok ? "true" : "false") + ", " + JSONObject.quote(msg != null ? msg : "") + ");");
    }

    private void notifyImportFile(String filename, String content, String error) {
        evalJs("window.__onChronoImportFile && window.__onChronoImportFile("
                + JSONObject.quote(filename != null ? filename : "") + ", "
                + JSONObject.quote(content != null ? content : "") + ", "
                + JSONObject.quote(error != null ? error : "") + ");");
    }

    private static String guessMime(String path) {
        String low = path.toLowerCase();
        if (low.endsWith(".html")) return "text/html";
        if (low.endsWith(".js") || low.endsWith(".mjs")) return "application/javascript";
        if (low.endsWith(".css")) return "text/css";
        if (low.endsWith(".ttf")) return "font/ttf";
        if (low.endsWith(".otf")) return "font/otf";
        if (low.endsWith(".woff2")) return "font/woff2";
        if (low.endsWith(".png")) return "image/png";
        if (low.endsWith(".jpg") || low.endsWith(".jpeg")) return "image/jpeg";
        if (low.endsWith(".svg")) return "image/svg+xml";
        if (low.endsWith(".json")) return "application/json";
        return "application/octet-stream";
    }

    public class MobileBridge {
        @JavascriptInterface
        public boolean isNativeAndroid() {
            return true;
        }

        @JavascriptInterface
        public boolean saveStore(String json) {
            try {
                File f = new File(getFilesDir(), STORE_FILENAME);
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write((json != null ? json : "[]").getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String loadStore() {
            try {
                File f = new File(getFilesDir(), STORE_FILENAME);
                if (!f.exists()) return "";
                try (FileInputStream fis = new FileInputStream(f);
                     ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = fis.read(buf)) > 0) baos.write(buf, 0, n);
                    return new String(baos.toByteArray(), StandardCharsets.UTF_8);
                }
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public void exportFile(String filename, String content, String mode) {
            String safeName = (filename != null && !filename.trim().isEmpty())
                    ? filename.replaceAll("[^a-zA-Z0-9._-]", "_")
                    : "WatchFace.chronodock";
            if ("save".equalsIgnoreCase(mode)) {
                pendingSaveContent = content != null ? content : "";
                pendingSaveFilename = safeName;
                runOnUiThread(() -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/octet-stream");
                        intent.putExtra(Intent.EXTRA_TITLE, safeName);
                        startActivityForResult(intent, REQ_SAVE_BUNDLE);
                    } catch (Exception e) {
                        notifyExportDone(false, "Cannot open save dialog: " + e.getMessage());
                    }
                });
                return;
            }

            // Share mode via FileProvider -> Quick Share / Drive / Email / USB
            ioPool.execute(() -> {
                try {
                    File exportDir = new File(getCacheDir(), "exports");
                    if (!exportDir.exists()) exportDir.mkdirs();
                    File outFile = new File(exportDir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write((content != null ? content : "").getBytes(StandardCharsets.UTF_8));
                        fos.flush();
                    }
                    Uri uri = FileProvider.getUriForFile(
                            MainActivity.this,
                            getPackageName() + ".fileprovider",
                            outFile
                    );
                    runOnUiThread(() -> {
                        try {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("application/octet-stream");
                            share.putExtra(Intent.EXTRA_STREAM, uri);
                            share.putExtra(Intent.EXTRA_SUBJECT, safeName);
                            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(Intent.createChooser(share, "Share " + safeName));
                            notifyExportDone(true, "Opened share sheet for " + safeName);
                        } catch (Exception e) {
                            notifyExportDone(false, "Share failed: " + e.getMessage());
                        }
                    });
                } catch (Exception e) {
                    notifyExportDone(false, "Export failed: " + e.getMessage());
                }
            });
        }

        @JavascriptInterface
        public void pickChronoDockFile() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    startActivityForResult(intent, REQ_OPEN_BUNDLE);
                } catch (Exception e) {
                    notifyImportFile("", "", "Cannot open file picker: " + e.getMessage());
                }
            });
        }

        @JavascriptInterface
        public void httpRequest(String reqId, String method, String urlStr, String pin, String body) {
            ioPool.execute(() -> {
                JSONObject res = new JSONObject();
                Socket socket = null;
                try {
                    URI uri = new URI(urlStr);
                    String host = uri.getHost();
                    int port = uri.getPort() > 0 ? uri.getPort() : 43910;
                    if (host == null || host.trim().isEmpty()) {
                        throw new SecurityException("Missing LAN host.");
                    }
                    // Strictly allow ONLY private home Wi-Fi LAN / loopback IP addresses (zero public internet access)
                    InetAddress addr = InetAddress.getByName(host.trim());
                    if (!addr.isSiteLocalAddress() && !addr.isLoopbackAddress()) {
                        throw new SecurityException("Blocked non-LAN host: only private local Wi-Fi IPs are allowed.");
                    }

                    String safeMethod = "POST".equalsIgnoreCase(method) ? "POST" : "GET";
                    String rawPath = uri.getRawPath();
                    if (rawPath == null || rawPath.isEmpty()) rawPath = "/";
                    String rawQuery = uri.getRawQuery();
                    if (rawQuery != null && !rawQuery.isEmpty()) rawPath = rawPath + "?" + rawQuery;

                    byte[] bodyBytes = ("POST".equals(safeMethod) && body != null)
                            ? body.getBytes(StandardCharsets.UTF_8)
                            : new byte[0];

                    StringBuilder reqHeader = new StringBuilder();
                    reqHeader.append(safeMethod).append(' ').append(rawPath).append(" HTTP/1.0\r\n");
                    reqHeader.append("Host: ").append(host).append(':').append(port).append("\r\n");
                    reqHeader.append("X-ChronoDock-Pin: ").append(pin != null ? pin.replaceAll("[\\r\\n]", "") : "").append("\r\n");
                    reqHeader.append("Connection: close\r\n");
                    if ("POST".equals(safeMethod)) {
                        reqHeader.append("Content-Type: application/json; charset=utf-8\r\n");
                        reqHeader.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
                    }
                    reqHeader.append("\r\n");

                    socket = new Socket();
                    socket.connect(new InetSocketAddress(addr, port), 8000);
                    socket.setSoTimeout(18000);

                    OutputStream os = socket.getOutputStream();
                    os.write(reqHeader.toString().getBytes(StandardCharsets.US_ASCII));
                    if (bodyBytes.length > 0) {
                        os.write(bodyBytes);
                    }
                    os.flush();

                    InputStream is = socket.getInputStream();
                    ByteArrayOutputStream rawResp = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = is.read(buf)) > 0) {
                        rawResp.write(buf, 0, n);
                    }

                    byte[] all = rawResp.toByteArray();
                    int sep = findHeaderSeparator(all);
                    String headerBlock = sep >= 0
                            ? new String(all, 0, sep, StandardCharsets.ISO_8859_1)
                            : new String(all, StandardCharsets.ISO_8859_1);
                    String bodyStr = sep >= 0
                            ? new String(all, sep + 4, all.length - (sep + 4), StandardCharsets.UTF_8)
                            : "";

                    int code = 0;
                    int firstLineEnd = headerBlock.indexOf("\r\n");
                    String statusLine = firstLineEnd > 0 ? headerBlock.substring(0, firstLineEnd) : headerBlock;
                    String[] statusParts = statusLine.trim().split("\\s+");
                    if (statusParts.length >= 2) {
                        try {
                            code = Integer.parseInt(statusParts[1]);
                        } catch (NumberFormatException ignored) {
                        }
                    }

                    res.put("ok", code >= 200 && code < 300);
                    res.put("status", code);
                    res.put("text", bodyStr);
                } catch (Exception e) {
                    try {
                        res.put("ok", false);
                        res.put("status", 0);
                        res.put("text", "");
                        res.put("error", e.getMessage() != null ? e.getMessage() : e.toString());
                    } catch (Exception ignored) {
                    }
                } finally {
                    if (socket != null) {
                        try {
                            socket.close();
                        } catch (Exception ignored) {
                        }
                    }
                }

                final String payload = res.toString();
                evalJs("window.__onChronoHttpResult && window.__onChronoHttpResult("
                        + JSONObject.quote(reqId) + ", " + JSONObject.quote(payload) + ");");
            });
        }

        private int findHeaderSeparator(byte[] data) {
            for (int i = 0; i <= data.length - 4; i++) {
                if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                    return i;
                }
            }
            return -1;
        }
    }
}
