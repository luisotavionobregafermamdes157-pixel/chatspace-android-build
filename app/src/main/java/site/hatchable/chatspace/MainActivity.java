package site.hatchable.chatspace;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_MEDIA = 41;
    private static final int REQUEST_FILE = 42;
    private static final int REQUEST_SCREEN = 43;
    private static final String HOME = "https://chatspace-cij7.hatchable.site";
    private static final String CHATSPACE_HOST = "chatspace-cij7.hatchable.site";

    private WebView webView;
    private PermissionRequest pendingPermission;
    private ValueCallback<Uri[]> fileCallback;
    private final List<String> pendingAndroidPermissions = new ArrayList<>();
    private boolean screenRequestPending;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(android.graphics.Color.rgb(17, 17, 27));
        getWindow().setNavigationBarColor(android.graphics.Color.rgb(17, 17, 27));

        webView = new WebView(this);
        setContentView(webView);
        webView.addJavascriptInterface(new ScreenCaptureBridge(), "ChatspaceAndroidScreen");
        ScreenCaptureService.setFrameListener((base64, width, height) -> runOnUiThread(() -> {
            if (webView == null) return;
            webView.evaluateJavascript("window.ChatspaceNativeScreen&&window.ChatspaceNativeScreen.onFrame('"
                    + base64 + "'," + width + "," + height + ")", null);
        }));
        ScreenCaptureService.setStoppedListener(() -> runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(
                    "window.ChatspaceNativeScreen&&window.ChatspaceNativeScreen.onStopped()", null);
        }));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setLoadsImagesAutomatically(true);
        webView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null);
        webView.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("https".equalsIgnoreCase(uri.getScheme())
                        && CHATSPACE_HOST.equalsIgnoreCase(uri.getHost())) {
                    return false;
                }
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
                return true;
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermissionRequest(request));
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingPermission == request) {
                    pendingPermission = null;
                    pendingAndroidPermissions.clear();
                }
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), REQUEST_FILE);
                    return true;
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    return false;
                }
            }
        });

        if (state == null) webView.loadUrl(HOME);
        else webView.restoreState(state);
    }

    private boolean isChatspacePage() {
        if (webView == null || webView.getUrl() == null) return false;
        Uri uri = Uri.parse(webView.getUrl());
        return "https".equalsIgnoreCase(uri.getScheme())
                && CHATSPACE_HOST.equalsIgnoreCase(uri.getHost());
    }

    private final class ScreenCaptureBridge {
        @JavascriptInterface
        public void startScreenCapture() {
            runOnUiThread(() -> {
                if (!isChatspacePage() || screenRequestPending) return;
                screenRequestPending = true;
                MediaProjectionManager manager =
                        (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
                startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_SCREEN);
            });
        }

        @JavascriptInterface
        public void stopScreenCapture() {
            runOnUiThread(() -> {
                if (isChatspacePage()) stopService(new Intent(MainActivity.this, ScreenCaptureService.class));
            });
        }
    }

    private void handleWebPermissionRequest(PermissionRequest request) {
        Uri origin = request.getOrigin();
        if (origin == null || !"https".equalsIgnoreCase(origin.getScheme())
                || !CHATSPACE_HOST.equalsIgnoreCase(origin.getHost())) {
            request.deny();
            return;
        }
        if (pendingPermission != null) {
            request.deny();
            return;
        }
        pendingPermission = request;
        pendingAndroidPermissions.clear();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                addIfMissing(Manifest.permission.RECORD_AUDIO);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                addIfMissing(Manifest.permission.CAMERA);
            }
        }
        if (pendingAndroidPermissions.isEmpty()) grantAllowedWebResources();
        else requestPermissions(pendingAndroidPermissions.toArray(new String[0]), REQUEST_MEDIA);
    }

    private void addIfMissing(String permission) {
        if (!pendingAndroidPermissions.contains(permission)) pendingAndroidPermissions.add(permission);
    }

    private void grantAllowedWebResources() {
        PermissionRequest request = pendingPermission;
        pendingPermission = null;
        pendingAndroidPermissions.clear();
        if (request == null) return;
        ArrayList<String> allowed = new ArrayList<>();
        for (String resource : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                allowed.add(resource);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)
                    && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                allowed.add(resource);
            }
        }
        try {
            if (allowed.isEmpty()) request.deny();
            else request.grant(allowed.toArray(new String[0]));
        } catch (IllegalStateException ignored) { }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_MEDIA) grantAllowedWebResources();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FILE && fileCallback != null) {
            Uri[] result = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
            fileCallback.onReceiveValue(result);
            fileCallback = null;
        } else if (requestCode == REQUEST_SCREEN) {
            screenRequestPending = false;
            if (resultCode == RESULT_OK && data != null && isChatspacePage()) {
                Intent service = new Intent(this, ScreenCaptureService.class);
                service.putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode);
                service.putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data);
                startForegroundService(service);
            } else if (webView != null) {
                webView.evaluateJavascript(
                        "window.ChatspaceNativeScreen&&window.ChatspaceNativeScreen.onError('A permissão de captura de tela foi cancelada.')", null);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (webView != null) webView.saveState(out);
    }

    @Override
    protected void onDestroy() {
        if (pendingPermission != null) {
            try { pendingPermission.deny(); } catch (Exception ignored) { }
            pendingPermission = null;
        }
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }
        ScreenCaptureService.setFrameListener(null);
        ScreenCaptureService.setStoppedListener(null);
        stopService(new Intent(this, ScreenCaptureService.class));
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}