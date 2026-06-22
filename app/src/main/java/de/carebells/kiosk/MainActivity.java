package de.carebells.kiosk;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * CareBells kiosk WebView.
 * Fullscreen lock, media volume floored at 60% (raise allowed, lower blocked),
 * camera/mic/location auto-granted, persistent cookies/session so login sticks.
 * Device-level lockdown (home/recents/status bar/other apps) is enforced by the
 * MDM single-app / lock-task policy, not by this app.
 */
public class MainActivity extends Activity {

    // ---- Settings ----
    private static final String  START_URL            = "https://test.carebells.com"; // startURL
    private static final boolean KEEP_SCREEN_ON       = true;
    private static final boolean ALLOW_AUTOPLAY_MEDIA = true;   // Bella speaks without a tap
    private static final boolean ENABLE_ZOOM          = false;
    private static final boolean DISABLE_CONTEXT_MENU = true;
    private static final long    IDLE_RELOAD_SECONDS  = 3600;   // reload only after this many seconds of no touch (0 disables)
    private static final double  VOLUME_FLOOR_FRACTION = 0.60;  // media volume can never drop below 60%
    // Orientation = landscape, set in AndroidManifest.xml.

    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable idleReloadTask;
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_CHOOSER_CODE = 1001;

    private static final String[] RUNTIME_PERMISSIONS = new String[]{
            android.Manifest.permission.CAMERA,
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.ACCESS_FINE_LOCATION
    };

    // Re-clamp media volume if anything lowers it below the floor.
    private final ContentObserver volumeObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { enforceVolumeFloor(); }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Show over the lock screen, turn the screen on.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                  | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                  | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        if (KEEP_SCREEN_ON) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        // Volume keys act on the media stream.
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        enforceVolumeFloor();
        getContentResolver().registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver);

        requestRuntimePermissions();

        web = new WebView(this);
        setContentView(web);
        configureWebView();

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(START_URL);
        }

        resetIdleReload();
    }

    private void requestRuntimePermissions() {
        // Under MDM Device Owner these are auto-granted by the runtime-permission policy.
        boolean needed = false;
        for (String p : RUNTIME_PERMISSIONS) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) { needed = true; break; }
        }
        if (needed) requestPermissions(RUNTIME_PERMISSIONS, 1);
    }

    // ---- Volume floor ----
    private void enforceVolumeFloor() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int floor = (int) Math.ceil(max * VOLUME_FLOOR_FRACTION);
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) < floor) {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, floor, 0);
        }
    }

    private void handleVolumeKey(boolean up) {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am == null) return;
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int floor = (int) Math.ceil(max * VOLUME_FLOOR_FRACTION);
        int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int next = up ? Math.min(max, cur + 1) : Math.max(floor, cur - 1);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, next, AudioManager.FLAG_SHOW_UI);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
            // Consume both so the system can never push media below the 60% floor.
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                handleVolumeKey(kc == KeyEvent.KEYCODE_VOLUME_UP);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @SuppressLint({"SetJavaScriptEnabled", "deprecation"})
    private void configureWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);                        // localStorage / sessionStorage (keeps session)
        s.setDatabaseEnabled(true);
        s.setSaveFormData(true);                             // remember form fields / credentials
        s.setMediaPlaybackRequiresUserGesture(!ALLOW_AUTOPLAY_MEDIA);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setGeolocationEnabled(true);                       // location always allowed
        s.setAllowFileAccess(true);                          // allow file picker uploads
        s.setSupportZoom(ENABLE_ZOOM);
        s.setBuiltInZoomControls(ENABLE_ZOOM);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        // Persistent cookies so login survives reloads and reboots.
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    handler.postDelayed(() -> { if (web != null) web.loadUrl(START_URL); }, 5000);
                }
            }
            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                recreate();
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(() -> request.grant(request.getResources())); // auto-grant camera/mic
            }
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                cb.invoke(origin, true, false); // auto-grant location
            }
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), FILE_CHOOSER_CODE);
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });

        if (DISABLE_CONTEXT_MENU) {
            web.setLongClickable(false);
            web.setOnLongClickListener(v -> true);
            web.setHapticFeedbackEnabled(false);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_CODE && filePathCallback != null) {
            filePathCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            filePathCallback = null;
        }
    }

    private void resetIdleReload() {
        if (IDLE_RELOAD_SECONDS <= 0) return;
        if (idleReloadTask != null) handler.removeCallbacks(idleReloadTask);
        idleReloadTask = () -> { if (web != null) web.reload(); };
        handler.postDelayed(idleReloadTask, IDLE_RELOAD_SECONDS * 1000);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        resetIdleReload();
        return super.dispatchTouchEvent(ev);
    }

    private void enterImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
              | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
              | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
              | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
              | View.SYSTEM_UI_FLAG_FULLSCREEN
              | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersive();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
        CookieManager.getInstance().flush(); // persist session cookies to disk
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        enforceVolumeFloor();
    }

    @Override
    protected void onDestroy() {
        if (idleReloadTask != null) handler.removeCallbacks(idleReloadTask);
        getContentResolver().unregisterContentObserver(volumeObserver);
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
