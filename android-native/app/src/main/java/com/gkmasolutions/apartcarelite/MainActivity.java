package com.gkmasolutions.apartcarelite;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.UUID;

public class MainActivity extends Activity {
    private static final int PICK_FILE = 1;
    private final Uri home = Uri.parse(BuildConfig.WEB_URL);
    // Only the script injected into our own pages knows this, so other frames cannot use the bridge.
    private final String token = UUID.randomUUID().toString();
    private WebView web;
    private View offline;
    private ValueCallback<Uri[]> fileCallback;
    private boolean printing;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        offline = buildOfflineView();
        offline.setVisibility(View.GONE);
        root.addView(web);
        root.addView(offline);
        // Keep content clear of status bar, navigation bar and keyboard.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT < 30) root.setFitsSystemWindows(true);
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Bridge(), "ApartCareNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!r.isForMainFrame() && "https".equals(u.getScheme())) return false;
                if (isOurs(u) || isPayment(u)) return false;
                openExternal(u);
                return true;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                if (isOurs(Uri.parse(url))) v.evaluateJavascript(shim(), null);
            }
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) offline.setVisibility(View.VISIBLE);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                String accept = String.join(",", p.getAcceptTypes());
                if (accept.contains(".xlsx")) {
                    i.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                } else if (accept.contains("image/")) {
                    String[] types = accept.contains("pdf")
                            ? new String[]{"image/*", "application/pdf"} : new String[]{"image/*"};
                    i.putExtra(Intent.EXTRA_MIME_TYPES, types);
                }
                try {
                    startActivityForResult(i, PICK_FILE);
                } catch (Exception e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, length) -> {
            if (!url.startsWith("https:")) return;
            try {
                String name = URLUtil.guessFileName(url, disposition, mime);
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url))
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) req.addRequestHeader("Cookie", cookie);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(req);
                toast("Downloading " + name);
            } catch (Exception e) {
                toast("Download failed");
            }
        });

        if (state == null || web.restoreState(state) == null) web.loadUrl(home.toString());
    }

    private boolean isOurs(Uri u) {
        if (!"https".equals(u.getScheme()) || u.getHost() == null) return false;
        return bare(u.getHost()).equals(bare(home.getHost()));
    }

    private static String bare(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private boolean isPayment(Uri u) {
        String h = u.getHost();
        return "https".equals(u.getScheme()) && h != null && (h.equals("razorpay.com") || h.endsWith(".razorpay.com"));
    }

    /** WhatsApp, phone, mail, UPI and other links leave the app. */
    private void openExternal(Uri u) {
        String scheme = u.getScheme();
        if (scheme == null || scheme.equals("file") || scheme.equals("content") || scheme.equals("intent")) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception e) {
            toast("No app can open this link");
        }
    }

    /** WebView has no print, share or blob download support, so these are routed to Android. */
    private String shim() {
        return "(function(){if(window.__ac)return;window.__ac=1;var N=window.ApartCareNative,T='" + token + "';"
            + "var blobs=new Map(),make=URL.createObjectURL.bind(URL);"
            + "URL.createObjectURL=function(b){var u=make(b);blobs.set(u,b);setTimeout(function(){blobs.delete(u)},60000);return u};"
            + "function read(b){return new Promise(function(ok,no){var r=new FileReader();r.onload=function(){ok(r.result.split(',')[1]||'')};r.onerror=no;r.readAsDataURL(b)})}"
            + "var click=HTMLAnchorElement.prototype.click;"
            + "HTMLAnchorElement.prototype.click=function(){var b=blobs.get(this.href),n=this.download||'ApartCare_download';"
            + "if(b){read(b).then(function(d){N.save(T,d,n,b.type)});return}return click.call(this)};"
            + "navigator.canShare=function(d){return !!(d&&d.files&&d.files.length)};"
            + "navigator.share=function(d){var f=d&&d.files&&d.files[0];if(!f){N.shareText(T,(d&&(d.text||d.url))||'');return Promise.resolve()}"
            + "return read(f).then(function(x){N.share(T,x,f.name,f.type,d.text||'')})};"
            // The page removes its print classes after about a second; put them back until printing ends.
            + "window.print=function(){var c=document.body.className;setTimeout(function(){document.body.className=c},1400);N.print(T)};"
            + "})()";
    }

    private class Bridge {
        @JavascriptInterface
        public void save(String t, String data, String name, String mime) {
            if (!token.equals(t)) return;
            if (write(data, name, mime) != null) toast("Saved to Downloads: " + name);
        }

        @JavascriptInterface
        public void share(String t, String data, String name, String mime, String text) {
            if (!token.equals(t)) return;
            Uri uri = write(data, name, mime);
            if (uri == null) return;
            Intent i = new Intent(Intent.ACTION_SEND).setType(cleanMime(mime))
                    .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.setClipData(ClipData.newRawUri(name, uri));
            runOnUiThread(() -> startActivity(Intent.createChooser(i, "Share report")));
        }

        @JavascriptInterface
        public void shareText(String t, String text) {
            if (!token.equals(t)) return;
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            runOnUiThread(() -> startActivity(Intent.createChooser(i, "Share")));
        }

        @JavascriptInterface
        public void print(String t) {
            if (!token.equals(t)) return;
            web.postDelayed(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                printing = true;
                pm.print("ApartCare Report", web.createPrintDocumentAdapter("ApartCare Report"),
                        new PrintAttributes.Builder().build());
            }, 1600);
        }
    }

    private static String cleanMime(String mime) {
        String m = mime == null ? "" : mime.split(";")[0].trim();
        return m.isEmpty() ? "application/octet-stream" : m;
    }

    private Uri write(String data, String name, String mime) {
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name.replaceAll("[\\\\/:*?\"<>|]", "_"));
            v.put(MediaStore.Downloads.MIME_TYPE, cleanMime(mime));
            uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(Base64.decode(data, Base64.DEFAULT));
            }
            return uri;
        } catch (Exception e) {
            if (uri != null) getContentResolver().delete(uri, null, null);
            toast("Could not save the file");
            return null;
        }
    }

    private View buildOfflineView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xFFF6F9FC);
        box.setClickable(true);
        TextView text = new TextView(this);
        text.setText("Cannot reach ApartCare.\nCheck your internet connection.");
        text.setGravity(Gravity.CENTER);
        text.setTextSize(17);
        Button retry = new Button(this);
        retry.setText("Retry");
        retry.setOnClickListener(x -> {
            offline.setVisibility(View.GONE);
            if (web.getUrl() == null) web.loadUrl(home.toString()); else web.reload();
        });
        box.addView(text);
        box.addView(retry, new LinearLayout.LayoutParams(-2, -2));
        return box;
    }

    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && printing) {
            printing = false;
            web.evaluateJavascript("document.body.className=document.body.className.replace(/apartcare-print-[a-z-]+/g,'').trim()", null);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_FILE || fileCallback == null) return;
        fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
        fileCallback = null;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
