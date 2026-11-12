package tv.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * The Jarvis overlay: listen (Android's SpeechRecognizer, Hindi first, then Indian English), send the words to
 * Claude, say the answer and do at most one whitelisted action. Opened by the card's OK. Audio is never stored
 * or sent: the recognizer turns it into text on the TV's own speech service, and only that text goes to Claude.
 */
public class VoiceActivity extends Activity {

    private static final int REQ_MIC = 7;
    private static final String HINDI = "hi-IN";
    private static final String ENGLISH = "en-IN";

    private final Handler main = new Handler(Looper.getMainLooper());
    private SphereView sphere;
    private TextView status, heard, answer, toggle;
    private SpeechRecognizer recognizer;
    private TextToSpeech tts;
    private boolean ttsReady;
    private Runnable afterSpeech;
    private String lang = HINDI;
    private boolean busy;
    private float dp;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String key = Config.apiKey(this);
        if (key.isEmpty()) {          // no key: Jarvis is Google Assistant
            openAssistant();
            finish();
            return;
        }
        dp = getResources().getDisplayMetrics().density;
        buildUi();
        tts = new TextToSpeech(this, ok -> {
            if (ok != TextToSpeech.SUCCESS) return;
            Locale hi = new Locale("hi", "IN");
            ttsReady = tts.isLanguageAvailable(hi) >= TextToSpeech.LANG_AVAILABLE
                    ? tts.setLanguage(hi) >= 0 : tts.setLanguage(new Locale("en", "IN")) >= 0
                    || tts.setLanguage(Locale.ENGLISH) >= 0;
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onDone(String id) { main.post(VoiceActivity.this::runAfterSpeech); }
            @Override public void onError(String id) { main.post(VoiceActivity.this::runAfterSpeech); }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (sphere == null) return;
        sphere.start();
        if (!Config.enabled(this)) {
            showOff();
        } else if (!busy) {
            begin();
        }
    }

    @Override
    protected void onPause() {
        if (sphere != null) sphere.stop();
        if (recognizer != null) recognizer.cancel();
        busy = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    // ---- flow -----------------------------------------------------------------------------------

    private void begin() {
        answer.setText("");
        heard.setText("");
        toggle.setText("Jarvis: On");
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.setText("Mic ki permission chahiye");
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            fail("Is TV par speech recognition nahi mili. Google app enable hona chahiye.");
            return;
        }
        lang = HINDI;
        listen();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_MIC) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) begin();
        else fail("Mic ki permission nahi mili, isliye sun nahi sakta.");
    }

    private void listen() {
        busy = true;
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(listener);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        status.setText("Boliye...");
        recognizer.startListening(i);
    }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle p) { status.setText("Sun raha hoon..."); }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float db) { sphere.setLevel(db); }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { status.setText("Samajh raha hoon..."); }
        @Override public void onEvent(int type, Bundle p) { }

        @Override
        public void onPartialResults(Bundle r) {
            String t = first(r);
            if (!t.isEmpty()) heard.setText("“" + t + "”");
        }

        @Override
        public void onResults(Bundle r) {
            String t = first(r);
            if (t.isEmpty()) {
                fail("Kuch sunai nahi diya. OK dabakar phir se boliye.");
                return;
            }
            heard.setText("“" + t + "”");
            think(t);
        }

        @Override
        public void onError(int error) {
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    fail("Kuch sunai nahi diya. OK dabakar phir se boliye.");
                    return;
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                    fail("Internet nahi mil raha. Wi-Fi check kijiye.");
                    return;
                case SpeechRecognizer.ERROR_AUDIO:
                    fail("Mic nahi mila. Remote connected hai, check kijiye.");
                    return;
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                    fail("Mic ki permission nahi hai.");
                    return;
                default:
                    if (HINDI.equals(lang)) {   // Hindi not offered here: try Indian English once
                        lang = ENGLISH;
                        recognizer.cancel();
                        main.postDelayed(VoiceActivity.this::listen, 200);
                    } else {
                        fail("Abhi sun nahi pa raha (error " + error + "). Phir se try kijiye.");
                    }
            }
        }
    };

    private void think(String transcript) {
        status.setText("Soch raha hoon...");
        String key = Config.apiKey(this);
        String context = Actions.context(this);
        new Thread(() -> {
            String text;
            String error = null;
            try {
                text = Brain.ask(key, context, transcript);
            } catch (Brain.BrainException e) {
                text = null;
                error = e.getMessage();
            }
            String t = text, err = error;
            main.post(() -> {
                if (isFinishing()) return;
                if (err != null) {
                    fail(err);
                    return;
                }
                act(Reply.parse(t));
            });
        }, "jarvis-brain").start();
    }

    private void act(Reply r) {
        busy = false;
        status.setText("OK = phir se poochho  ·  Back = band");
        answer.setText(r.say);
        boolean leaves = r.type == Reply.Type.OPEN_APP || r.type == Reply.Type.HOME || r.type == Reply.Type.SCREENSAVER;
        if (!leaves && r.type != Reply.Type.NONE) {          // volume, play/pause: at once
            String note = Actions.run(this, r);
            if (note != null) answer.setText(note);
        }
        if (leaves) {                                          // say it first, then leave
            afterSpeech = () -> {
                String note = Actions.run(this, r);
                if (note != null) answer.setText(note);
                else finish();
            };
            main.postDelayed(this::runAfterSpeech, 6000);       // if speech never ends, act anyway
        }
        speak(r.say);
    }

    private void runAfterSpeech() {
        Runnable r = afterSpeech;
        afterSpeech = null;
        if (r != null && !isFinishing()) r.run();
    }

    private void speak(String text) {
        if (TextUtils.isEmpty(text) || !ttsReady) {
            runAfterSpeech();
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis");
    }

    private void fail(String message) {
        busy = false;
        status.setText("OK = phir se  ·  Back = band");
        answer.setText(message);
        speak(message);
    }

    private void showOff() {
        busy = false;
        status.setText("Jarvis band hai");
        heard.setText("");
        answer.setText("Card par OK ab Jarvis kholta hai, par sunta nahi. Neeche se on kijiye ya Google Assistant kholiye.");
        toggle.setText("Jarvis: Off");
    }

    private void openAssistant() {
        Intent[] tries = {
                new Intent(Intent.ACTION_ASSIST),
                new Intent(Intent.ACTION_VOICE_COMMAND),
                new Intent(Intent.ACTION_MAIN).setPackage("com.google.android.katniss")
                        .addCategory(Intent.CATEGORY_LAUNCHER)};
        for (Intent i : tries) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException ignored) {
                // try the next
            }
        }
    }

    private static String first(Bundle r) {
        ArrayList<String> list = r == null ? null : r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return list == null || list.isEmpty() || list.get(0) == null ? "" : list.get(0).trim();
    }

    // ---- UI ---------------------------------------------------------------------------------------

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xEB070912);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView title = text("JARVIS", 14, 0x99FFFFFF, true);
        title.setLetterSpacing(0.35f);
        col.addView(title, lp(ViewGroup.LayoutParams.WRAP_CONTENT, 40));

        sphere = new SphereView(this);
        col.addView(sphere, new LinearLayout.LayoutParams(px(520), px(250)));

        status = text("", 16, 0x99FFFFFF, false);
        col.addView(status, lp(ViewGroup.LayoutParams.WRAP_CONTENT, 4));
        heard = text("", 30, Color.WHITE, true);
        heard.setGravity(Gravity.CENTER);
        heard.setMaxLines(2);
        heard.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(heard, lp(px(820), 14));
        answer = text("", 22, 0xFFB9C8FF, false);
        answer.setGravity(Gravity.CENTER);
        answer.setMaxLines(4);
        col.addView(answer, lp(px(820), 14));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        TextView again = button("Phir se poochho");
        again.setOnClickListener(v -> {
            if (!Config.enabled(this)) return;
            if (tts != null) tts.stop();
            afterSpeech = null;
            begin();
        });
        buttons.addView(again);
        toggle = button("Jarvis: On");
        toggle.setOnClickListener(v -> {
            boolean on = !Config.enabled(this);
            Config.setEnabled(this, on);
            if (on) begin(); else {
                if (recognizer != null) recognizer.cancel();
                showOff();
            }
        });
        buttons.addView(toggle, margin(16));
        TextView assistant = button("Google Assistant");
        assistant.setOnClickListener(v -> {
            openAssistant();
            finish();
        });
        buttons.addView(assistant, margin(16));
        col.addView(buttons, lp(ViewGroup.LayoutParams.MATCH_PARENT, 30));

        setContentView(root);
        again.requestFocus();
    }

    private TextView text(String s, int sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(Typeface.create("sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private TextView button(String s) {
        TextView b = text(s, 16, Color.WHITE, true);
        b.setTextColor(getColorStateList(R.color.button_text));
        b.setBackgroundResource(R.drawable.button_bg);
        b.setPadding(px(22), px(10), px(22), px(10));
        b.setFocusable(true);
        b.setClickable(true);
        return b;
    }

    private LinearLayout.LayoutParams lp(int width, int topDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(topDp);
        l.gravity = Gravity.CENTER_HORIZONTAL;
        return l;
    }

    private LinearLayout.LayoutParams margin(int leftDp) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        l.leftMargin = px(leftDp);
        return l;
    }

    private int px(float v) {
        return Math.round(v * dp);
    }
}
