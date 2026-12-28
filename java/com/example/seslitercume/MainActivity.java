package com.example.seslitercume;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.*;
import android.widget.*;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import org.json.JSONArray;

public class MainActivity extends Activity {
    final String[] codes = {"tr", "az", "en", "ru", "de"};
    final String[] names = {"Türkcə", "Azərbaycanca", "İngiliscə", "Rusca", "Almanca"};
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    EditText link;
    Spinner lang;
    WebView web;
    TextToSpeech tts;
    int pending = 0;
    volatile int generation = 0;

    // Ekrandakı subtitri oxuyur və videonu səssiz saxlayır
    static final String JS = "(function(){if(window.st)return;window.st=1;var seen=[],last='',since=0;"
        + "setInterval(function(){var v=document.querySelector('video');if(v)v.muted=true;"
        + "var p=document.getElementById('movie_player');"
        + "if(p&&p.getOption&&!document.querySelector('.ytp-caption-segment')){p.loadModule('captions');"
        + "var l=p.getOption('captions','tracklist');var c=p.getOption('captions','track');"
        + "if(l&&l.length&&!(c&&c.languageCode))p.setOption('captions','track',l[0]);}"
        + "var a=[].map.call(document.querySelectorAll('.caption-visual-line'),function(e){return e.textContent.trim()});"
        + "if(!a.length)return;var end=a[a.length-1];if(end!==last){last=end;since=Date.now();}"
        + "a.forEach(function(t,i){if((i<a.length-1||Date.now()-since>1500)&&t&&seen.indexOf(t)<0){"
        + "seen.push(t);if(seen.length>30)seen.shift();App.line(t);}});},300);})();";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        link = new EditText(this);
        link.setHint("YouTube linkini bura yapışdırın");
        link.setSingleLine(true);
        lang = new Spinner(this);
        lang.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        Button go = new Button(this);
        go.setText("Dinlə");
        go.setOnClickListener(x -> start());
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(this, "App");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView w, String url) {
                if (url.contains("youtube.com")) w.evaluateJavascript(JS, null);
            }
        });
        root.addView(link);
        root.addView(lang);
        root.addView(go);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        tts = new TextToSpeech(this, status -> {});
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            public void onStart(String id) {}
            public void onDone(String id) { finished(id); }
            public void onError(String id) { finished(id); }
        });
        shared(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        shared(i);
    }

    void shared(Intent i) {
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        if (text != null) link.setText(text);
    }

    void start() {
        Matcher m = Pattern.compile("(?:v=|youtu\\.be/|shorts/|live/)([\\w-]{11})").matcher(link.getText().toString());
        if (!m.find()) { toast("Link düzgün deyil"); return; }
        Locale loc = new Locale(codes[lang.getSelectedItemPosition()]);
        if (tts.setLanguage(loc) < 0) { toast("Telefonda bu dil üçün səs yoxdur"); return; }
        generation++;
        tts.stop();
        pending = 0;
        web.loadUrl("https://m.youtube.com/watch?v=" + m.group(1));
    }

    @JavascriptInterface
    public void line(String text) {
        final int g = generation;
        runOnUiThread(() -> {
            final String code = codes[lang.getSelectedItemPosition()];
            worker.execute(() -> {
                try {
                    URL url = new URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
                        + code + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8"));
                    Scanner s = new Scanner(url.openStream(), "UTF-8").useDelimiter("\\A");
                    JSONArray parts = new JSONArray(s.next()).getJSONArray(0);
                    s.close();
                    StringBuilder out = new StringBuilder();
                    for (int k = 0; k < parts.length(); k++) out.append(parts.getJSONArray(k).getString(0));
                    runOnUiThread(() -> speak(out.toString(), g));
                } catch (Exception e) {
                    runOnUiThread(() -> toast("Tərcümə alınmadı"));
                }
            });
        });
    }

    void speak(String text, int g) {
        if (g != generation) return;
        pending++;
        tts.setSpeechRate(1.15f);
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, g + ":" + System.nanoTime());
        // Səs geridə qalırsa, videonu gözlədir
        if (pending > 2) web.evaluateJavascript("var v=document.querySelector('video');if(v){v.pause();window.held=1}", null);
    }

    void finished(String id) {
        runOnUiThread(() -> {
            if (!id.startsWith(generation + ":")) return;
            if (--pending <= 0) {
                pending = 0;
                web.evaluateJavascript("var v=document.querySelector('video');if(v&&window.held){v.play();window.held=0}", null);
            }
        });
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onDestroy() {
        tts.shutdown();
        worker.shutdownNow();
        web.destroy();
        super.onDestroy();
    }
}
