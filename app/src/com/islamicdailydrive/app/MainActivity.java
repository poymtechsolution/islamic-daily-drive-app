package com.islamicdailydrive.app;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.widget.*;

public class MainActivity extends Activity {
    private WebView web;
    private ProgressBar progress;
    private TextView splash, offlineBanner;
    private OfflineCache cache;
    private OfflinePack pack;
    private boolean savedToastShown = false;
    private volatile boolean resumed = false;
    private volatile boolean shimConfirmed = false;
    private volatile boolean webDead = false;
    private boolean notifAsked = false;
    // v2.1 safe mode: long-press Log button toggles native service OFF
    // (plain WebView audio) to isolate whether the service is the crash.
    private boolean safeMode() {
        return getSharedPreferences("idd", MODE_PRIVATE).getBoolean("safeMode", false);
    }
    // Website is BUNDLED in assets/index.html (v1.5) and loaded locally,
    // so the app opens instantly offline with no Muse wrapper header.
    public static final String HOME = "https://appassets.androidplatform.net/assets/index.html";

    protected void onCreate(Bundle b) {
        super.onCreate(b);
        CrashLog.install(this);
        CrashLog.breadcrumb(this, "MainActivity.onCreate sdk=" + Build.VERSION.SDK_INT);
        cache = new OfflineCache(this);
        pack = new OfflinePack(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(4, 59, 42));

        web = new WebView(this);
        // v2.1: software layer. Hardware-accelerated WebView snapshots
        // for the Recents screen are a known native-crash trigger on
        // low-end Itel/HiOS GPUs — Basheer's crash happens exactly
        // when Recents opens while audio plays.
        web.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        // Offline: prefer saved copies when there is no connection.
        s.setCacheMode(isOnline() ? WebSettings.LOAD_DEFAULT
                                   : WebSettings.LOAD_CACHE_ELSE_NETWORK);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        // Native background audio: page <audio> playback is routed to
        // AudioService (foreground media service) so Qur'an/adhkar keep
        // playing when the app is minimized or the screen is off.
        web.addJavascriptInterface(new AudioBridge(), "NativeAudio");
        AudioService.listener = new AudioService.Listener() {
            public void onEvent(final String type, final int gen, final double dur) {
                runOnUiThread(new Runnable() { public void run() {
                    if (web == null) return;
                    try {
                        web.evaluateJavascript(
                            "window.__iddNativeAudioEvent&&window.__iddNativeAudioEvent('"
                            + type + "'," + gen + "," + dur + ")", null);
                    } catch (Exception ignored) {}
                } });
            }
        };

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        splash = new TextView(this);
        splash.setText("\u262A\nIslamic Daily Drive\nQur'an \u2022 Prayer \u2022 Adhkar\nby Abubakar Muhammad Basheer");
        splash.setTextColor(Color.rgb(212, 175, 55));
        splash.setTextSize(24);
        splash.setGravity(Gravity.CENTER);

        offlineBanner = new TextView(this);
        offlineBanner.setText("Offline \u2014 app works without data. Downloaded Qur'an/audio also available.");
        offlineBanner.setTextColor(Color.WHITE);
        offlineBanner.setBackgroundColor(Color.rgb(120, 85, 0));
        offlineBanner.setGravity(Gravity.CENTER);
        offlineBanner.setPadding(16, 10, 16, 10);
        offlineBanner.setVisibility(isOnline() ? View.GONE : View.VISIBLE);

        web.setWebViewClient(new WebViewClient() {
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return handle(r.getUrl().toString());
            }
            public boolean shouldOverrideUrlLoading(WebView v, String u) { return handle(u); }
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                WebResourceResponse fromPack = pack.intercept(r, isOnline());
                if (fromPack != null) return fromPack;
                return cache.intercept(r, isOnline());
            }
            public void onPageFinished(WebView v, String u) {
                installNativeAudioShim(v);
                hideHostChrome(v, u);
                splash.setVisibility(View.GONE);
                progress.setVisibility(View.GONE);
                offlineBanner.setVisibility(isOnline() ? View.GONE : View.VISIBLE);
                if (false && isOnline() && cache.hasHome() && !savedToastShown) {
                    savedToastShown = true;
                    Toast.makeText(MainActivity.this,
                        "Saved for offline use \u2014 you can open the app without data.",
                        Toast.LENGTH_LONG).show();
                }
            }
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                // Renderer died (low memory on minimize). The WebView is
                // unusable after this: reusing it crashes the app.
                // Destroy it and recreate the activity once.
                CrashLog.breadcrumb(MainActivity.this, "onRenderProcessGone didCrash="
                        + (d != null && d.didCrash()));
                try {
                    ViewGroup parent = (ViewGroup) v.getParent();
                    if (parent != null) parent.removeView(v);
                } catch (Exception ignored) {}
                try { v.destroy(); } catch (Exception ignored) {}
                if (web == v) web = null;
                // v2.1: do NOT recreate() while possibly backgrounded
                // (minimize is when the renderer dies on low RAM);
                // recreating in the background can loop/crash.
                // onResume recreates when the user returns. Audio in
                // AudioService is unaffected.
                webDead = true;
                return true;
            }
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r != null && r.isForMainFrame() && !isOnline()) {
                    offlineBanner.setVisibility(View.VISIBLE);

                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p < 100 ? View.VISIBLE : View.GONE);
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-1, 12);
        pp.gravity = Gravity.TOP; root.addView(progress, pp);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2);
        bp.gravity = Gravity.BOTTOM; root.addView(offlineBanner, bp);
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));
        Button offlineBtn = new Button(this);
        offlineBtn.setText("\u2B07 Offline");
        offlineBtn.setTextColor(Color.WHITE);
        offlineBtn.setBackgroundColor(Color.rgb(4, 80, 55));
        offlineBtn.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showOfflineDialog(); } });
        offlineBtn.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { confirmDeletePack(); return true; } });
        FrameLayout.LayoutParams obp = new FrameLayout.LayoutParams(-2, -2);
        obp.gravity = Gravity.BOTTOM | Gravity.END;
        obp.setMargins(0, 0, 24, 90);
        root.addView(offlineBtn, obp);
        Button logBtn = new Button(this);
        logBtn.setText("\uD83D\uDCCB Log");
        logBtn.setTextColor(Color.WHITE);
        logBtn.setBackgroundColor(Color.rgb(90, 70, 10));
        logBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showCrashLog(); } });
        logBtn.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) { toggleSafeMode(); return true; } });
        FrameLayout.LayoutParams lbp = new FrameLayout.LayoutParams(-2, -2);
        lbp.gravity = Gravity.BOTTOM | Gravity.END;
        lbp.setMargins(0, 0, 24, 210);
        root.addView(logBtn, lbp);
        setContentView(root);

        // v2.1: POST_NOTIFICATIONS is requested on first Play instead
        // of at startup, so no permission dialog is ever on screen
        // when the app is minimized. (Denied permission does not stop
        // the foreground service; it only hides its notification.)
        try { ReminderReceiver.scheduleAll(this); } catch (Exception ignored) {}
        // v1.9: NO startup dialogs. v1.8 showed a background-audio /
        // battery dialog 2.5s after launch (and an offline dialog at
        // 4s); if Basheer minimized the app in that window, showing a
        // dialog / launching battery settings from a paused activity
        // could crash or appear to close the app on the Itel. The
        // Offline button still opens that dialog on tap.

        // v2.1: never restoreState/saveState. web.saveState() ran on
        // every minimize and is a classic crash/TransactionTooLarge
        // trigger with a large bundled page. Reloading home is safe.
        loadBundled();
    }

    private void loadBundled() {
        try {
            java.io.InputStream in = getAssets().open("index.html");
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            in.close();
            web.loadDataWithBaseURL(HOME, new String(o.toByteArray(), "UTF-8"),
                    "text/html", "UTF-8", null);
        } catch (Exception e) {
            Toast.makeText(this, "App content could not load.", Toast.LENGTH_LONG).show();
        }
    }

    // The muse.ai public-page wrapper adds its own top header with a
    // "Sign up" button. That is host chrome, not part of Islamic Daily
    // Drive. Hide it defensively: only on muse.ai pages, only elements
    // near the top of the viewport whose text is a host auth action, plus
    // a small host branding banner if present. App content/navigation
    // (which contains none of these labels) is untouched.
    private void hideHostChrome(WebView v, String u) {
        if (u == null || !u.contains("muse.ai")) return;
        String js =
            "(function(){"
            + "if(window.__iddHideHost)return;window.__iddHideHost=1;"
            + "var labels=['sign up','sign in','log in','get started','create account'];"
            + "function txt(e){return (e.innerText||e.textContent||'').trim().toLowerCase();}"
            + "function hide(e){try{e.style.setProperty('display','none','important');}catch(x){}}"
            + "function sweep(){"
            + "var els=document.querySelectorAll('a,button,[role=\"button\"]');"
            + "for(var i=0;i<els.length;i++){var e=els[i],t=txt(e);"
            + "if(labels.indexOf(t)===-1)continue;"
            + "var r=e.getBoundingClientRect();"
            + "if(r.top>160||r.height===0)continue;"
            + "hide(e);"
            + "var p=e.parentElement;"
            + "for(var d=0;d<5&&p;d++,p=p.parentElement){"
            + "var pr=p.getBoundingClientRect();"
            + "var tag=(p.tagName||'').toLowerCase();"
            + "if((tag==='header'||tag==='nav')&&pr.height>0&&pr.height<180&&pr.top<80){hide(p);break;}"
            + "if(pr.height>0&&pr.height<120&&pr.top<40&&pr.width>=window.innerWidth*0.9){hide(p);break;}"
            + "}}"
            + "var all=document.querySelectorAll('header,nav,div,section,aside,footer');"
            + "for(var j=0;j<all.length;j++){var b=all[j],bt=txt(b);"
            + "if(bt.length>80)continue;"
            + "if(bt.indexOf('made with muse')>-1||bt.indexOf('powered by muse')>-1){"
            + "var br=b.getBoundingClientRect();"
            + "if(br.height>0&&br.height<140)hide(b);}}"
            + "}"
            + "sweep();"
            + "try{new MutationObserver(sweep).observe(document.documentElement,"
            + "{childList:true,subtree:true});}catch(x){}"
            + "var n=0;var iv=setInterval(function(){sweep();if(++n>40)clearInterval(iv);},500);"
            + "})();";
        try { v.evaluateJavascript(js, null); } catch (Exception e) { }
    }


    private void showOfflineDialog() {
        if (!resumed || isFinishing()) return;
        final int lightTotal = pack.items(OfflinePack.MODE_LIGHT).size();
        final int lightDone = pack.completeCount(OfflinePack.MODE_LIGHT);
        final int fullTotal = pack.items(OfflinePack.MODE_FULL).size();
        final int fullDone = pack.completeCount(OfflinePack.MODE_FULL);
        long mb = pack.bytesOnDisk() / (1024 * 1024);
        boolean lightComplete = pack.isComplete(OfflinePack.MODE_LIGHT);
        boolean fullComplete = pack.isComplete(OfflinePack.MODE_FULL);
        String msg = "Choose your offline download.\n\n"
            + "LIGHT pack \u2014 about 100 MB (recommended):\n"
            + "\u2022 Full Qur'an text: Arabic + English + Yoruba + Hausa, all 114 surahs\n"
            + "\u2022 Recitation audio (64 kbps): Juz Amma + Al-Fatihah, Al-Kahf, "
            + "Ya-Sin, As-Sajdah, Ar-Rahman, Al-Waqi'ah, Ad-Dukhan, Al-Jumu'ah, "
            + "Al-Mulk, Al-Muzzammil\n"
            + "\u2022 Morning/evening adhkar audio\n"
            + "\u2022 Prayer times (Ilorin, 2 years), hadith, duas, calendar, all sections\n"
            + "Other surahs' audio downloads by itself the first time you play "
            + "it with data on, then stays saved.\n\n"
            + "FULL pack \u2014 about 1.9 GB:\n"
            + "Everything, including recitation audio for all 114 surahs and "
            + "all adhkar audio. Use Wi-Fi and keep the phone charging.\n\n"
            + "You can pause and resume; finished files are kept. "
            + "Long-press the \u2B07 Offline button to delete the pack.\n"
            + "On phone now: " + mb + " MB"
            + (fullComplete ? " \u2014 FULL pack complete."
               : lightComplete ? " \u2014 LIGHT pack complete."
               : " (light " + lightDone + "/" + lightTotal
                 + " files, full " + fullDone + "/" + fullTotal + " files).");
        AlertDialog.Builder b = new AlertDialog.Builder(this)
            .setTitle("Offline download")
            .setMessage(msg)
            .setPositiveButton(lightComplete ? "Light: update"
                    : (lightDone > 0 ? "Resume LIGHT (~100 MB)" : "Download LIGHT (~100 MB)"),
                new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    startPackDownload(OfflinePack.MODE_LIGHT); } })
            .setNeutralButton(fullComplete ? "Full: update"
                    : (fullDone > lightDone ? "Resume FULL (1.9 GB)" : "Download FULL (1.9 GB)"),
                new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                    startPackDownload(OfflinePack.MODE_FULL); } })
            .setNegativeButton("Close", null);
        b.show();
    }
    private void confirmDeletePack() {
        if (!resumed || isFinishing()) return;
        new AlertDialog.Builder(this)
            .setTitle("Delete offline pack?")
            .setMessage("This frees the downloaded space. You can download again anytime.")
            .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    pack.deleteAll();
                    Toast.makeText(MainActivity.this, "Offline pack deleted.",
                            Toast.LENGTH_LONG).show();
                } })
            .setNegativeButton("Keep", null)
            .show();
    }
    private void startPackDownload(final int mode) {
        if (!isOnline()) {
            Toast.makeText(this, "Turn on data or Wi-Fi to download the offline pack.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Downloading for offline use");
        pd.setMessage("Starting…");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.setButton(DialogInterface.BUTTON_NEGATIVE, "Pause",
            new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                stopService(new Intent(MainActivity.this, DownloadService.class));
                Toast.makeText(MainActivity.this, "Paused. Tap \u2B07 Offline to resume.",
                        Toast.LENGTH_LONG).show();
            } });
        pd.setButton(DialogInterface.BUTTON_POSITIVE, "Run in background",
                new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { d.dismiss(); } });
        pd.show();
        DownloadService.listener = new OfflinePack.Progress() {
            public void onProgress(int done, int total, long bytes, String cur) {
                runOnUiThread(new Runnable() { public void run() {
                    if (!pd.isShowing()) return;
                    pd.setProgress(total == 0 ? 0 : (int) (100L * done / total));
                    pd.setMessage(cur + "\n" + done + " of " + total + " files \u2022 "
                            + (bytes / (1024 * 1024)) + " MB downloaded");
                } });
            }
            public void onFinished(boolean complete, String message) {
                runOnUiThread(new Runnable() { public void run() {
                    if (pd.isShowing()) pd.dismiss();
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                } });
            }
        };
        Intent svc = new Intent(this, DownloadService.class);
        svc.putExtra("mode", mode);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
    }
    private boolean isOnline() {
        try {
            ConnectivityManager cm =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (Build.VERSION.SDK_INT >= 23) {
                Network net = cm.getActiveNetwork();
                if (net == null) return false;
                NetworkCapabilities cap = cm.getNetworkCapabilities(net);
                return cap != null && cap.hasCapability(
                        NetworkCapabilities.NET_CAPABILITY_INTERNET);
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) { return true; }
    }

    private boolean handle(String u) {
        String l = u.toLowerCase();
        if (l.contains("facebook.com") || l.contains("youtube.com") || l.contains("youtu.be")
                || l.contains("tiktok.com") || l.startsWith("mailto:")
                || l.startsWith("tel:") || l.startsWith("whatsapp:")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); return true; }
            catch (Exception e) { return false; }
        }
        return false;
    }

    /** JS -> native audio bridge (see AudioService). Returns true if
     *  the intent was delivered; the shim falls back to plain WebView
     *  playback only if native delivery is impossible. */
    public class AudioBridge {
        @JavascriptInterface
        public boolean play(String url, String title, int gen, boolean restart, int seekMs) {
            if (safeMode()) {
                CrashLog.breadcrumb(MainActivity.this, "bridge.play SAFE MODE (no service)");
                return false; // shim falls back to plain WebView audio
            }
            CrashLog.breadcrumb(MainActivity.this, "bridge.play gen=" + gen
                    + " active=" + AudioService.active
                    + " notifPerm=" + (Build.VERSION.SDK_INT < 33
                        || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                           == PackageManager.PERMISSION_GRANTED));
            if (Build.VERSION.SDK_INT >= 33 && !notifAsked
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                       != PackageManager.PERMISSION_GRANTED) {
                notifAsked = true;
                runOnUiThread(new Runnable() { public void run() {
                    try {
                        if (resumed) requestPermissions(
                            new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                    } catch (Exception ignored) {}
                } });
            }
            Intent i = new Intent(MainActivity.this, AudioService.class);
            i.setAction(AudioService.ACTION_PLAY);
            i.putExtra("url", url);
            i.putExtra("title", title);
            i.putExtra("gen", gen);
            i.putExtra("restart", restart);
            i.putExtra("seekMs", seekMs);
            // If the foreground service is already running (next adhkar
            // track while minimized), a plain startService is legal from
            // the background; startForegroundService is not (Android 12+).
            try {
                if (AudioService.active) startService(i);
                else if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                return true;
            } catch (Exception e) {
                try { startService(i); return true; }
                catch (Exception e2) { return false; }
            }
        }
        @JavascriptInterface
        public boolean pause() {
            if (!AudioService.active) return true;
            Intent i = new Intent(MainActivity.this, AudioService.class);
            i.setAction(AudioService.ACTION_PAUSE);
            try { startService(i); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface
        public boolean seek(int seekMs) {
            if (!AudioService.active) return true;
            Intent i = new Intent(MainActivity.this, AudioService.class);
            i.setAction(AudioService.ACTION_SEEK);
            i.putExtra("seekMs", seekMs);
            try { startService(i); return true; } catch (Exception e) { return false; }
        }
        @JavascriptInterface
        public void shimReady() { shimConfirmed = true; }
    }

    /**
     * Route the page's single <audio id="player"> element to the native
     * AudioService. Existing page listeners (ended/play/pause/error for
     * surah, adhkar repeats/next, ruqyah) keep working: native events are
     * re-dispatched on the element. Without this, Chromium pauses WebView
     * audio when the app is minimized.
     */
    private void installNativeAudioShim(WebView v) {
        // v1.8: retry until #player exists, confirm via shimReady(),
        // wrap every defineProperty separately (one failure must not
        // abort the whole shim and silently leave WebView playback,
        // which stops on minimize), and fall back to the element's
        // real src/currentSrc if the src accessor could not be defined.
        String js =
            "(function(){"
            + "if(!window.NativeAudio)return;"
            + "if(window.__iddNativeAudio){try{NativeAudio.shimReady();}catch(e){}return;}"
            + "var tries=0;"
            + "function install(){"
            + "var el=document.getElementById('player');"
            + "if(!el){if(++tries<40)setTimeout(install,250);return;}"
            + "if(window.__iddNativeAudio)return;"
            + "window.__iddNativeAudio=1;"
            + "var st={src:'',paused:true,ended:false,gen:0,base:0,startedAt:0,duration:NaN,pending:null,restart:false};"
            + "function titleFor(u){"
            + "if(/hisnmuslim/.test(u))return 'Adhkar — Islamic Daily Drive';"
            + "if(/verses\\.quran\\.com/.test(u))return 'Qur\\'an verse — Islamic Daily Drive';"
            + "if(/quran|alafasy/i.test(u))return 'Qur\\'an recitation — Islamic Daily Drive';"
            + "return 'Islamic Daily Drive audio';}"
            + "function fire(t){try{el.dispatchEvent(new Event(t));}catch(e){}}"
            + "function def(name,desc){try{Object.defineProperty(el,name,desc);}catch(e){}}"
            + "def('src',{configurable:true,"
            + "get:function(){return st.src;},"
            + "set:function(u){st.src=u||'';st.ended=false;st.base=0;st.duration=NaN;st.restart=true;}});"
            + "def('paused',{configurable:true,get:function(){return st.paused;}});"
            + "def('ended',{configurable:true,get:function(){return st.ended;}});"
            + "def('duration',{configurable:true,get:function(){return st.duration;}});"
            + "def('readyState',{configurable:true,get:function(){return st.paused?2:4;}});"
            + "def('currentTime',{configurable:true,"
            + "get:function(){return st.base+(st.paused?0:(Date.now()-st.startedAt)/1000);},"
            + "set:function(t){st.base=Math.max(0,t||0);st.startedAt=Date.now();"
            + "if(st.base===0)st.restart=true;"
            + "try{NativeAudio.seek(Math.round(st.base*1000));}catch(e){}}});"
            + "try{el.src='idd:probe';if(st.src!=='idd:probe')st.srcBroken=true;st.src='';st.restart=false;try{el.removeAttribute('src');}catch(e){}}catch(e){st.srcBroken=true;}"
            + "var nativePlay=null;"
            + "try{nativePlay=HTMLMediaElement.prototype.play;}catch(e){}"
            + "el.play=function(){"
            + "var src=st.srcBroken?(el.getAttribute('src')||el.currentSrc||st.src||''):(st.src||el.getAttribute('src')||el.currentSrc||'');"
            + "if(!src)return Promise.reject(new Error('no audio source'));"
            + "st.src=src;"
            + "st.gen++;var gen=st.gen;st.paused=false;st.ended=false;st.startedAt=Date.now();"
            + "var restart=st.restart;st.restart=false;"
            + "return new Promise(function(res,rej){"
            + "st.pending={gen:gen,res:res,rej:rej};"
            + "var ok=false;"
            + "try{ok=NativeAudio.play(src,titleFor(src),gen,restart,Math.round(st.base*1000));}catch(e){ok=false;}"
            + "if(!ok){"
            + "st.pending=null;"
            + "if(nativePlay){try{var p=nativePlay.call(el);if(p&&p.then)p.then(res,rej);else res();}catch(e){st.paused=true;rej(e);}}"
            + "else{st.paused=true;rej(new Error('native audio unavailable'));}"
            + "}});};"
            + "el.pause=function(){"
            + "if(!st.paused){try{st.base=el.currentTime;}catch(e){}}"
            + "var wasPlaying=!st.paused;"
            + "st.paused=true;"
            + "try{NativeAudio.pause();}catch(e){}"
            + "try{HTMLMediaElement.prototype.pause.call(el);}catch(e){}"
            + "if(wasPlaying)fire('pause');};"
            + "el.load=function(){};"
            + "window.__iddNativeAudioEvent=function(type,gen,dur){"
            + "if(dur&&dur>0)st.duration=dur;"
            + "if(type==='playing'){"
            + "st.paused=false;st.ended=false;st.startedAt=Date.now();"
            + "if(st.pending&&st.pending.gen===gen){st.pending.res();st.pending=null;}"
            + "fire('play');}"
            + "else if(type==='pause'){"
            + "if(!st.paused){try{st.base=el.currentTime;}catch(e){}st.paused=true;fire('pause');}"
            + "if(st.pending&&st.pending.gen===gen){st.pending.res();st.pending=null;}}"
            + "else if(type==='ended'){"
            + "st.paused=true;st.ended=true;st.base=0;st.restart=true;fire('ended');}"
            + "else if(type==='error'){"
            + "st.paused=true;"
            + "if(st.pending&&st.pending.gen===gen){st.pending.rej(new Error('audio error'));st.pending=null;}"
            + "fire('error');}"
            + "};"
            + "try{NativeAudio.shimReady();}catch(e){}"
            + "}"
            + "install();"
            + "})();";
        try { v.evaluateJavascript(js, null); } catch (Exception ignored) {}
    }

    protected void onResume() {
        super.onResume();
        resumed = true;
        if (webDead) { webDead = false; recreate(); return; }
        // Re-inject in case the page was reloaded/restored while away.
        // The shim guards against double-install.
        if (web != null) installNativeAudioShim(web);
    }

    protected void onPause() {
        resumed = false;
        CrashLog.breadcrumb(this, "MainActivity.onPause audioActive=" + AudioService.active);
        super.onPause();
    }
    protected void onStop() {
        CrashLog.breadcrumb(this, "MainActivity.onStop audioActive=" + AudioService.active);
        super.onStop();
    }
    protected void onDestroy() {
        if (AudioService.listener != null) AudioService.listener = null;
        super.onDestroy();
    }
    // Deliberately NO web.onPause()/onStop() here: pausing the WebView
    // would freeze page JS and break adhkar/ruqyah next-track handling
    // while native audio continues in AudioService.

    protected void onSaveInstanceState(Bundle b) {
        // v2.1: deliberately no web.saveState(b) — see onCreate note.
        super.onSaveInstanceState(b);
    }

    private void showCrashLog() {
        if (!resumed || isFinishing()) return;
        final String tail = CrashLog.readTail(this);
        new AlertDialog.Builder(this)
            .setTitle("Crash log (v2.1 diagnostic)")
            .setMessage(tail)
            .setPositiveButton("Share log", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int w) {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT,
                            "Islamic Daily Drive crash log");
                    i.putExtra(Intent.EXTRA_TEXT, tail);
                    try { startActivity(Intent.createChooser(i, "Share crash log")); }
                    catch (Exception ignored) {}
                } })
            .setNegativeButton("Close", null)
            .show();
    }

    private void toggleSafeMode() {
        boolean now = !safeMode();
        getSharedPreferences("idd", MODE_PRIVATE).edit()
                .putBoolean("safeMode", now).apply();
        CrashLog.breadcrumb(this, "safeMode=" + now);
        Toast.makeText(this, now
                ? "Safe mode ON: background service disabled. Close and reopen the app, then test minimize."
                : "Safe mode OFF: background audio service enabled. Close and reopen the app.",
                Toast.LENGTH_LONG).show();
    }
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
}
