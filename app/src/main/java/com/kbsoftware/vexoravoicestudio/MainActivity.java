package com.kbsoftware.vexoravoicestudio;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.graphics.Color;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.GoogleAuthProvider;
import android.util.Base64;
import java.io.*;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import android.speech.tts.Voice;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.text.SimpleDateFormat;

public class MainActivity extends androidx.fragment.app.FragmentActivity {
    private android.widget.FrameLayout pageHost;
    private android.widget.ScrollView studioScroll;
    private final java.util.Map<String, View> studioSectionPages = new java.util.HashMap<>();
    private android.widget.LinearLayout studioContainer;
    private android.widget.LinearLayout bottomNavigation;
    private String activePage = "HOME";
    private final java.util.Map<String, View> pageViews = new java.util.HashMap<>();
    private static final int REQ_MIC = 71;
    private static final int REQ_EXPORT = 72;
    private static final int REQ_BATCH_EXPORT = 73;
    private static final int REQ_NOTIFICATIONS = 74;
    private boolean pendingRecordAfterNotificationPrompt = false;
    private boolean allowRecordWithoutNotificationForNextStart = false;
    private TextToSpeech tts;
    private EditText textInput;
    private SeekBar pitchBar, speedBar;
    private TextView status;
    private volatile boolean recording = false;
    private Button recordButton;
    private Button pauseRecordButton;
    private TextView recordingElapsed;
    private RecordingWaveformView recordingMeter;
    private volatile boolean recordingPaused = false;
    private android.content.BroadcastReceiver recordingReceiver;
    private File wavFile;
    private MediaPlayer player;
    private SeekBar playbackSeekBar;
    private TextView playbackTime;
    private PlaybackWaveformView playbackWaveform;
    private Button playbackToggleButton;
    private Handler playbackHandler;
    private Runnable playbackUpdater;
    private boolean userSeekingPlayback = false;
    private final ExecutorService waveformExecutor = Executors.newSingleThreadExecutor();
    private LinearLayout clipsContainer;
    private EditText clipSearchInput;
    private int clipSortMode = 0;
    private final java.util.Set<String> selectedClipPaths = new java.util.HashSet<>();
    private TextView clipStorageInfo;
    private TextView clipSelectionInfo;
    private File pendingExportFile;
    private List<File> pendingBatchExportFiles = new ArrayList<>();
    private SeekBar warmthBar, brightnessBar;
    private TextView permissionStatus;
    private Spinner voiceSpinner;
    private TextView voiceProfileStatus;
    private final List<Voice> availableOfflineVoices = new ArrayList<>();
    private boolean loadingVoiceProfiles = false;
    private Spinner engineModeSpinner;
    private static final String KEY_ALIAS = "VexoraCloudKeyV1";
    private SharedPreferences preferences;
    private FirebaseAuth firebaseAuth;
    private TextView accountBadge;
    private volatile boolean cloudGenerationInProgress = false;
    private static final long MAX_CLOUD_AUDIO_BYTES = 25L * 1024L * 1024L;
    private static final int SAMPLE_RATE = 44100;
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    private static final int ENCODING = AudioFormat.ENCODING_PCM_16BIT;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        playbackHandler = new Handler(Looper.getMainLooper());
        preferences = getSharedPreferences("vexora_voice_settings", MODE_PRIVATE);
        try {
            if (FirebaseApp.initializeApp(this) != null) firebaseAuth = FirebaseAuth.getInstance();
        } catch (Exception ignored) { firebaseAuth = null; }
        buildUi();
        if (firebaseAuth != null && firebaseAuth.getCurrentUser() != null &&
                firebaseAuth.getCurrentUser().isEmailVerified() &&
                preferences.getBoolean("biometric_unlock_enabled", false)) {
            if (bottomNavigation != null) bottomNavigation.setVisibility(View.GONE);
            showPage("AUTH");
            startBiometricUnlock(false);
        }
        registerRecordingReceiver();
        File musicDir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        if (musicDir != null) wavFile = null;
        recoverInterruptedRecordings();
        tts = new TextToSpeech(this, result -> {
            if (result == TextToSpeech.SUCCESS) {
                runOnUiThread(() -> populateVoiceProfiles());
                setStatus("Voice engine ready. Loading installed offline voices…");
            } else setStatus("Text-to-speech engine could not start.");
        });
    }

    private void recoverInterruptedRecordings() {
        File directory = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        if (directory == null || RecordingForegroundService.isActive) return;
        new Thread(() -> {
            File[] existingClips = directory.listFiles((dir, name) -> {
                String lower = name.toLowerCase(Locale.US);
                return lower.endsWith(".wav") || lower.endsWith(".mp3");
            });
            File newestExisting = null;
            if (existingClips != null) {
                for (File clip : existingClips) {
                    if (clip.isFile() && (newestExisting == null ||
                            clip.lastModified() > newestExisting.lastModified()))
                        newestExisting = clip;
                }
            }
            // Only remove WAV-finalization leftovers paired with their original PCM temp file.
            // Cloud TTS also uses .part files, so never sweep every partial in this directory.
            File[] partialFiles = directory.listFiles((dir, name) ->
                    name.toLowerCase(Locale.US).endsWith(".wav.part") &&
                    name.startsWith("VEXORA-"));
            if (partialFiles != null) {
                for (File partial : partialFiles) {
                    if (RecordingForegroundService.isActive) return;
                    String rawName = partial.getName().replaceFirst("(?i)\\.wav\\.part$", ".tmp");
                    File matchingRaw = new File(directory, rawName);
                    if (matchingRaw.isFile() && partial.isFile()) partial.delete();
                }
            }
            File[] pending = directory.listFiles((dir, name) ->
                    name.toLowerCase(Locale.US).endsWith(".tmp") &&
                    name.startsWith("VEXORA-"));
            if (pending == null || pending.length == 0) {
                final File latestExisting = newestExisting;
                runOnUiThread(() -> {
                    if (latestExisting != null) wavFile = latestExisting;
                    refreshClipLibrary();
                });
                return;
            }
            java.util.Arrays.sort(pending, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            File newestRecovered = null;
            int recoveredCount = 0;
            for (File raw : pending) {
                if (RecordingForegroundService.isActive) return;
                File recovered = null;
                try {
                    long safeLength = raw.length() & ~1L;
                    if (safeLength < 2L) {
                        // An empty temporary file contains no recoverable audio.
                        raw.delete();
                        continue;
                    }
                    if (safeLength != raw.length()) {
                        try (RandomAccessFile repair = new RandomAccessFile(raw, "rw")) {
                            repair.setLength(safeLength);
                            repair.getFD().sync();
                        }
                    }
                    String base = raw.getName().replaceFirst("(?i)\\.tmp$", "");
                    recovered = new File(directory, base + "-RECOVERED.wav");
                    if (recovered.exists()) {
                        recovered = new File(directory, base + "-RECOVERED-" +
                                new SimpleDateFormat("HHmmssSSS", Locale.US).format(new Date()) + ".wav");
                    }
                    finishWav(raw, recovered);
                    if (recovered.exists() && recovered.length() > 44L) {
                        recoveredCount++;
                        if (newestRecovered == null ||
                                recovered.lastModified() > newestRecovered.lastModified())
                            newestRecovered = recovered;
                    }
                } catch (Exception ignored) {
                    if (recovered != null && recovered.exists()) recovered.delete();
                    // Keep the original temporary file so a later recovery attempt remains possible.
                }
            }
            File latest = newestRecovered;
            if (latest == null || (newestExisting != null &&
                    newestExisting.lastModified() > latest.lastModified()))
                latest = newestExisting;
            final File latestClip = latest;
            final int total = recoveredCount;
            runOnUiThread(() -> {
                if (latestClip != null) wavFile = latestClip;
                if (total > 0) setStatus(total == 1
                        ? "Recovered an interrupted recording from the previous session."
                        : "Recovered " + total + " interrupted recordings from the previous session.");
                refreshClipLibrary();
            });
        }, "VexoraCrashRecovery").start();
    }

    private void registerRecordingReceiver() {
        recordingReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context context, Intent intent) {
                String state = intent.getStringExtra(RecordingForegroundService.EXTRA_STATE);
                String message = intent.getStringExtra(RecordingForegroundService.EXTRA_MESSAGE);
                long seconds = intent.getLongExtra(RecordingForegroundService.EXTRA_SECONDS, 0L);
                if (message != null) setStatus(message);
                if (recordingElapsed != null) {
                    String suffix = "  •  ";
                    if ("RECORDING".equals(state) || "METER".equals(state))
                        suffix += "RECORDING";
                    else if ("PAUSED".equals(state)) suffix += "HELD";
                    else if ("SAVED".equals(state)) suffix += "SAVED";
                    else if ("STOPPING".equals(state)) suffix += "SAVING";
                    else suffix += "STARTING";
                    recordingElapsed.setText(formatRecordingTime(seconds) + suffix);
                }
                if ("METER".equals(state) && recordingMeter != null)
                    recordingMeter.setLevel(intent.getIntExtra(RecordingForegroundService.EXTRA_LEVEL, 0));
                if ("PAUSED".equals(state)) {
                    recordingPaused = true;
                    if (recordingMeter != null) recordingMeter.setRecordingState(false, true);
                    if (pauseRecordButton != null) {
                        pauseRecordButton.setText("RESUME RECORDING");
                        pauseRecordButton.setEnabled(true);
                    }
                    if (recordingMeter != null) recordingMeter.setRecordingState(false, true);
                } else if ("RECORDING".equals(state)) {
                    recording = true;
                    recordingPaused = false;
                    if (recordingMeter != null) recordingMeter.setRecordingState(true, false);
                    if (recordButton != null) {
                        recordButton.setText("STOP & SAVE RECORDING");
                        recordButton.setEnabled(true);
                    }
                    if (pauseRecordButton != null) {
                        pauseRecordButton.setText("HOLD RECORDING");
                        pauseRecordButton.setEnabled(true);
                    }
                } else if ("PAUSING".equals(state) || "RESUMING".equals(state)) {
                    if (pauseRecordButton != null) pauseRecordButton.setEnabled(false);
                } else if ("STOPPING".equals(state)) {
                    recording = true;
                    if (recordButton != null) {
                        recordButton.setText("SAVING RECORDING…");
                        recordButton.setEnabled(false);
                    }
                    if (pauseRecordButton != null) pauseRecordButton.setEnabled(false);
                } else if ("SAVED".equals(state) || "ERROR".equals(state)) {
                    recording = false;
                    recordingPaused = false;
                    String path = intent.getStringExtra(RecordingForegroundService.EXTRA_PATH);
                    if (path != null) wavFile = new File(path);
                    if (recordButton != null) {
                        recordButton.setText("START RECORDING");
                        recordButton.setEnabled(true);
                    }
                    if (pauseRecordButton != null) {
                        pauseRecordButton.setText("HOLD RECORDING");
                        pauseRecordButton.setEnabled(false);
                    }
                    if (recordingMeter != null) recordingMeter.setRecordingState(true, false);
                    refreshClipLibrary();
                }
            }
        };
        android.content.IntentFilter filter =
                new android.content.IntentFilter(RecordingForegroundService.ACTION_UPDATE);
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(recordingReceiver, filter, android.content.Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(recordingReceiver, filter);
    }


    // Premium multi-destination application shell. The legacy audio controls are
    // intentionally hosted only inside the Studio destination, not the Home page.
    private void buildUi() {
        android.widget.LinearLayout shell = new android.widget.LinearLayout(this);
        shell.setOrientation(android.widget.LinearLayout.VERTICAL);
        shell.setBackgroundColor(Color.rgb(13, 14, 20));

        android.widget.FrameLayout top = new android.widget.FrameLayout(this);
        top.setPadding(dp(22), dp(13), dp(22), dp(8));
        android.widget.LinearLayout brand = new android.widget.LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.TextView mark = new android.widget.TextView(this);
        mark.setText("V");
        mark.setGravity(Gravity.CENTER);
        mark.setTextColor(Color.rgb(22, 20, 25));
        mark.setTextSize(19);
        mark.setTypeface(null, 1);
        mark.setBackground(roundedPanel(Color.rgb(222,190,211), Color.rgb(222,190,211), 13));
        brand.addView(mark, new android.widget.LinearLayout.LayoutParams(dp(40), dp(40)));
        android.widget.LinearLayout brandWords = new android.widget.LinearLayout(this);
        brandWords.setOrientation(android.widget.LinearLayout.VERTICAL);
        brandWords.setPadding(dp(12), 0, 0, 0);
        android.widget.TextView word = new android.widget.TextView(this);
        word.setText("V E X O R A");
        word.setTextColor(Color.rgb(226,196,214));
        word.setTextSize(10);
        word.setLetterSpacing(.22f);
        brandWords.addView(word);
        android.widget.TextView sub = new android.widget.TextView(this);
        sub.setText("VOICE STUDIO");
        sub.setTextColor(Color.WHITE);
        sub.setTextSize(17);
        sub.setTypeface(null, 1);
        brandWords.addView(sub);
        brand.addView(brandWords);
        top.addView(brand, new android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.START|Gravity.CENTER_VERTICAL));
        android.widget.TextView account = new android.widget.TextView(this);
        accountBadge = account;
        account.setText("GUEST  •  LOCAL");
        account.setTextColor(Color.rgb(195,177,191));
        account.setTextSize(9);
        account.setLetterSpacing(.07f);
        account.setPadding(dp(10),dp(8),dp(10),dp(8));
        account.setBackground(roundedPanel(Color.rgb(30,28,37),Color.rgb(77,62,76),30));
        top.addView(account,new android.widget.FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL));
        account.setContentDescription("Guest local account. Open account and settings.");
        account.setOnClickListener(v->{account.animate().alpha(0.65f).setDuration(90).withEndAction(()->{account.animate().alpha(1f).setDuration(140).start();showPage("SETTINGS");}).start();});
        boolean guestEnteredBefore=preferences.getBoolean("guest_entry_completed",false) ||
                (firebaseAuth != null && firebaseAuth.getCurrentUser() != null && firebaseAuth.getCurrentUser().isEmailVerified());
        if (firebaseAuth != null && firebaseAuth.getCurrentUser() != null && firebaseAuth.getCurrentUser().isEmailVerified()) {
            FirebaseUser user = firebaseAuth.getCurrentUser();
            account.setText("SIGNED IN  •  " + (user.getEmail() == null ? "ACCOUNT" : user.getEmail()));
        }
        if(!guestEnteredBefore)account.setVisibility(View.GONE);
        shell.addView(top,new android.widget.LinearLayout.LayoutParams(-1,-2));

        pageHost = new android.widget.FrameLayout(this);
        shell.addView(pageHost,new android.widget.LinearLayout.LayoutParams(-1,0,1f));
        studioContainer = new android.widget.LinearLayout(this);
        studioContainer.setOrientation(android.widget.LinearLayout.VERTICAL);
        studioContainer.setVisibility(View.GONE);
        pageHost.addView(studioContainer,new android.widget.FrameLayout.LayoutParams(-1,-1));
        buildLegacyStudioUi();

        android.widget.ScrollView homeScroll = new android.widget.ScrollView(this);
        android.widget.LinearLayout home = pageColumn();
        home.setPadding(dp(22),dp(12),dp(22),dp(28));
        homeScroll.addView(home);
        addEyebrow(home,"YOUR CREATIVE SPACE");
        android.widget.TextView headline = pageTitle("Your voice.\nYour signature.");
        home.addView(headline);
        android.widget.TextView intro = pageBody("A considered workspace for recording, shaping and creating audio.");
        intro.setPadding(0,dp(7),0,dp(18));
        home.addView(intro);
        android.widget.FrameLayout hero = new android.widget.FrameLayout(this);
        android.graphics.drawable.GradientDrawable heroBg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(67,48,66),Color.rgb(35,31,43),Color.rgb(22,28,34)});
        heroBg.setCornerRadius(dp(26));
        heroBg.setStroke(dp(1),Color.rgb(112,82,105));
        hero.setBackground(heroBg);
        hero.setPadding(dp(20),dp(20),dp(20),dp(20));
        android.widget.LinearLayout heroText = pageColumn();
        android.widget.TextView tag = pageEyebrow("VOICE WORKSPACE  /  01");
        heroText.addView(tag);
        android.widget.TextView heroTitle = pageTitle("Create something\nthat sounds like you.");
        heroTitle.setTextSize(25);
        heroTitle.setPadding(0,dp(10),0,dp(8));
        heroText.addView(heroTitle);
        android.widget.TextView heroDesc = pageBody("Record or import a clip, explore voice tools and manage your projects.");
        heroText.addView(heroDesc);
        SoundWaveArt waveArt = new SoundWaveArt(this);
        android.widget.LinearLayout.LayoutParams waveLp = new android.widget.LinearLayout.LayoutParams(-1, dp(54));
        waveLp.topMargin = dp(13);
        heroText.addView(waveArt, waveLp);
        android.widget.Button start = premiumButton("OPEN VOICE STUDIO");
        android.widget.LinearLayout.LayoutParams startLp=new android.widget.LinearLayout.LayoutParams(-1,dp(52));
        startLp.topMargin=dp(18);
        heroText.addView(start,startLp);
        start.setOnClickListener(v->showPage("STUDIO"));
        hero.addView(heroText,new android.widget.FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        android.widget.TextView orb = new android.widget.TextView(this);
        orb.setText("V");
        orb.setGravity(Gravity.CENTER);
        orb.setTextSize(43);
        orb.setTypeface(null,1);
        orb.setTextColor(Color.rgb(239,216,231));
        orb.setBackground(roundedPanel(Color.rgb(75,53,74),Color.rgb(167,124,154),100));
        android.widget.FrameLayout.LayoutParams orbLp=new android.widget.FrameLayout.LayoutParams(dp(78),dp(78),Gravity.END|Gravity.TOP);
        orbLp.topMargin=dp(6); orbLp.rightMargin=dp(2);
        hero.addView(orb,orbLp);
        android.animation.ObjectAnimator floatMotion = android.animation.ObjectAnimator.ofFloat(orb, "translationY", dp(-5), dp(7));
        floatMotion.setDuration(2600);
        floatMotion.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        floatMotion.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        floatMotion.start();
        android.animation.ObjectAnimator glowMotion = android.animation.ObjectAnimator.ofFloat(orb, "alpha", 0.82f, 1f);
        glowMotion.setDuration(2100);
        glowMotion.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        glowMotion.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        glowMotion.start();
        home.addView(hero,new android.widget.LinearLayout.LayoutParams(-1,-2));
        addPageGap(home,22);
        addEyebrow(home,"WORKSPACE");
        android.widget.LinearLayout cards = pageColumn();
        cards.addView(actionCard("01","Voice Studio","Recording and audio workspace","OPEN STUDIO",()->showPage("STUDIO")));
        cards.addView(actionCard("02","Voice Library","Voice profiles and model availability","EXPLORE LIBRARY",()->showPage("LIBRARY")));
        cards.addView(actionCard("03","Your Projects","Saved clips and export workspace","VIEW PROJECTS",()->showPage("PROJECTS")));
        cards.addView(actionCard("04","Account & Settings","Preferences, privacy and app controls","OPEN SETTINGS",()->showPage("SETTINGS")));
        home.addView(cards);
        android.widget.TextView statusNote=pageBody("ENGINE STATUS  •  Speech-to-speech conversion is experimental and not yet released. Current local recording and TTS tools are labelled separately.");
        statusNote.setTextSize(11);
        statusNote.setPadding(dp(3),dp(17),dp(3),0);
        home.addView(statusNote);
        pageHost.addView(homeScroll,new android.widget.FrameLayout.LayoutParams(-1,-1));
        pageViews.put("HOME",homeScroll);

        pageViews.put("STUDIO",studioContainer);
        pageViews.put("LIBRARY",buildLibraryPage());
        pageViews.put("PROJECTS",buildProjectsPage());
        pageViews.put("SETTINGS",buildSettingsPage());
        pageViews.put("AUTH",buildWelcomeLoginPage());

        bottomNavigation = new android.widget.LinearLayout(this);
        bottomNavigation.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        bottomNavigation.setGravity(Gravity.CENTER);
        bottomNavigation.setPadding(dp(7),dp(7),dp(7),dp(8));
        bottomNavigation.setBackground(roundedPanel(Color.rgb(24,23,31),Color.rgb(55,45,57),18));
        String[][] tabs={{"HOME","⌂"},{"STUDIO","◉"},{"LIBRARY","◇"},{"SETTINGS","⚙"}};
        for(String[] tab:tabs){
            android.widget.LinearLayout item=pageColumn();
            item.setGravity(Gravity.CENTER);
            android.widget.TextView glyph=new android.widget.TextView(this);
            glyph.setText(tab[1]); glyph.setTextSize(20); glyph.setGravity(Gravity.CENTER);
            glyph.setTextColor(Color.rgb(218,187,207));
            item.addView(glyph);
            android.widget.TextView label=new android.widget.TextView(this);
            label.setText(tab[0]); label.setTextSize(8); label.setLetterSpacing(.05f);
            label.setTextColor(Color.rgb(164,155,169));
            item.addView(label);
            item.setPadding(dp(5),dp(3),dp(5),dp(3));
            item.setOnClickListener(v->showPage(tab[0]));
            bottomNavigation.addView(item,new android.widget.LinearLayout.LayoutParams(0,-2,1f));
        }
        android.widget.LinearLayout.LayoutParams navLp=new android.widget.LinearLayout.LayoutParams(-1,-2);
        navLp.setMargins(dp(12),dp(5),dp(12),dp(8));
        shell.addView(bottomNavigation,navLp);
        if(!guestEnteredBefore)bottomNavigation.setVisibility(View.GONE);
        setContentView(shell);
        showPage(guestEnteredBefore?"HOME":"AUTH");
    }

    private final class PlaybackWaveformView extends View {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float progress=0f,phase=0f;private android.animation.ValueAnimator animator;
        PlaybackWaveformView(android.content.Context c){super(c);setBackground(roundedPanel(Color.rgb(25,24,33),Color.rgb(72,57,73),14));}
        void setProgress(float value){progress=Math.max(0f,Math.min(1f,value));invalidate();}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();animator=android.animation.ValueAnimator.ofFloat(0f,6.28318f);animator.setDuration(6500);animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);animator.addUpdateListener(a->{phase=(float)a.getAnimatedValue();invalidate();});animator.start();}
        @Override protected void onDetachedFromWindow(){if(animator!=null){animator.cancel();animator=null;}super.onDetachedFromWindow();}
        @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);int n=68;float pad=dp(12),gap=dp(2);float w=getWidth()-2*pad;float bw=(w-gap*(n-1))/n;float mid=getHeight()/2f;float h=getHeight()-dp(18);
            for(int i=0;i<n;i++){float shape=(float)(.13+.78*Math.abs(Math.sin(i*.31)*Math.cos(i*.083)));float pulse=(float)(.9+.1*Math.sin(phase+i*.19));float bar=Math.max(dp(3),h*shape*pulse);float x=pad+i*(bw+gap);paint.setColor(i/(float)n<=progress?Color.rgb(225,188,213):Color.rgb(91,77,94));paint.setAlpha(i/(float)n<=progress?240:160);c.drawRoundRect(x,mid-bar/2,x+bw,mid+bar/2,bw,bw,paint);}
        }
    }
    private final class RecordingWaveformView extends View {
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final float[] history=new float[64];
        private int cursor=0; private float level=0.08f; private float phase=0f;
        private boolean active=false, held=false; private android.animation.ValueAnimator animator;
        RecordingWaveformView(android.content.Context c){super(c);setBackground(roundedPanel(Color.rgb(25,24,33),Color.rgb(72,57,73),18));setPadding(dp(12),dp(8),dp(12),dp(8));}
        void setLevel(int value){level=Math.max(0.035f,Math.min(1f,value/100f));history[cursor++%history.length]=level;invalidate();}
        void setRecordingState(boolean recording,boolean paused){active=recording;held=paused;if(!recording){level=paused?0.035f:0.06f;}invalidate();}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();animator=android.animation.ValueAnimator.ofFloat(0f,1f);animator.setDuration(1600);animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);animator.addUpdateListener(a->{phase=(float)a.getAnimatedValue()*6.28318f;invalidate();});animator.start();}
        @Override protected void onDetachedFromWindow(){if(animator!=null){animator.cancel();animator=null;}super.onDetachedFromWindow();}
        @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);float w=getWidth()-getPaddingLeft()-getPaddingRight();float h=getHeight()-getPaddingTop()-getPaddingBottom();float mid=getPaddingTop()+h/2f;int n=48;float gap=dp(3);float bw=(w-gap*(n-1))/n;
            for(int i=0;i<n;i++){float hist=history[(cursor+i)%history.length];float wave=(float)(0.12+0.22*Math.abs(Math.sin(i*.47+phase)));float amp=active?Math.max(wave,level*(.48f+.52f*(float)Math.abs(Math.sin(i*.31+phase)))):(held?.08f:wave*.55f);float bar=Math.max(dp(3),h*Math.min(.88f,amp));float x=getPaddingLeft()+i*(bw+gap);paint.setColor(active?Color.rgb(229,190,215):Color.rgb(133,104,130));paint.setAlpha(held?95:Math.min(235,125+(int)(hist*100)));c.drawRoundRect(x,mid-bar/2,x+bw,mid+bar/2,bw,bw,paint);}
        }
    }
    private final class SoundWaveArt extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float phase=0f;
        private android.animation.ValueAnimator animator;
        SoundWaveArt(android.content.Context context){super(context);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();
            animator=android.animation.ValueAnimator.ofFloat(0f,(float)(Math.PI*2));
            animator.setDuration(5200);animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            animator.addUpdateListener(a->{phase=(float)a.getAnimatedValue();invalidate();});animator.start();
        }
        @Override protected void onDetachedFromWindow(){if(animator!=null){animator.cancel();animator=null;}super.onDetachedFromWindow();}
        @Override protected void onDraw(android.graphics.Canvas canvas){
            super.onDraw(canvas);int count=43;float gap=dp(3);float barW=Math.max(dp(2),(getWidth()-gap*(count-1))/count);
            float mid=getHeight()/2f;
            for(int i=0;i<count;i++){
                float envelope=(float)(0.22+0.78*Math.pow(Math.sin(Math.PI*(i+1)/(count+1)),0.7));
                float rhythm=(float)(0.45+0.55*Math.abs(Math.sin(i*0.49+phase*1.3)));
                float h=Math.max(dp(5),getHeight()*0.82f*envelope*rhythm);
                float left=i*(barW+gap);
                paint.setShader(new android.graphics.LinearGradient(left,mid-h/2,left,mid+h/2,Color.rgb(222,183,207),Color.rgb(145,105,137),android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRoundRect(left,mid-h/2,left+barW,mid+h/2,barW,barW,paint);
            }
            paint.setShader(null);
        }
    }
    private android.widget.LinearLayout pageColumn(){
        android.widget.LinearLayout l=new android.widget.LinearLayout(this);
        l.setOrientation(android.widget.LinearLayout.VERTICAL);
        return l;
    }
    private android.widget.TextView pageTitle(String value){
        android.widget.TextView t=new android.widget.TextView(this);t.setText(value);t.setTextColor(Color.rgb(249,245,248));t.setTextSize(29);t.setTypeface(null,1);return t;
    }
    private android.widget.TextView pageBody(String value){
        android.widget.TextView t=new android.widget.TextView(this);t.setText(value);t.setTextColor(Color.rgb(184,178,190));t.setTextSize(13);return t;
    }
    private android.widget.TextView pageEyebrow(String value){
        android.widget.TextView t=new android.widget.TextView(this);t.setText(value);t.setTextColor(Color.rgb(223,184,208));t.setTextSize(9);t.setLetterSpacing(.13f);t.setTypeface(null,1);return t;
    }
    private void addEyebrow(android.widget.LinearLayout l,String value){l.addView(pageEyebrow(value));}
    private void addPageGap(android.widget.LinearLayout l,int height){View v=new View(this);l.addView(v,new android.widget.LinearLayout.LayoutParams(1,dp(height)));}
    private android.widget.Button premiumButton(String label){
        android.widget.Button b=button(label);b.setTextSize(11);b.setBackground(roundedPanel(Color.rgb(91,64,86),Color.rgb(154,111,143),16));return b;
    }
    private android.widget.LinearLayout actionCard(String number,String title,String desc,String action,Runnable click){
        android.widget.LinearLayout card=pageColumn();card.setPadding(dp(15),dp(14),dp(15),dp(13));
        card.setBackground(roundedPanel(Color.rgb(27,26,35),Color.rgb(65,54,68),18));
        android.widget.TextView n=pageEyebrow(number+"  /  VEXORA");
        card.addView(n);
        android.widget.TextView h=pageTitle(title);h.setTextSize(18);h.setPadding(0,dp(5),0,dp(3));card.addView(h);
        card.addView(pageBody(desc));
        android.widget.TextView a=pageEyebrow(action+"   →");a.setPadding(0,dp(12),0,0);card.addView(a);
        card.setOnClickListener(v->{
            card.animate().scaleX(0.985f).scaleY(0.985f).setDuration(85).withEndAction(()->{
                card.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                click.run();
            }).start();
        });
        android.widget.LinearLayout.LayoutParams lp=new android.widget.LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);
        card.setElevation(dp(1));
        return card;
    }
    private View buildLibraryPage(){
        android.widget.ScrollView sc=new android.widget.ScrollView(this);android.widget.LinearLayout l=pageColumn();l.setPadding(dp(22),dp(18),dp(22),dp(24));sc.addView(l);
        addEyebrow(l,"VOICE LIBRARY");l.addView(pageTitle("Find your sound."));
        l.addView(pageBody("Manage installed voice profiles and future conversion models."));
        addPageGap(l,20);
        l.addView(actionCard("AVAILABLE NOW","System TTS voices","Installed voices provided by your Android device. These are text-to-speech voices, not speech conversion models.","MANAGE IN STUDIO",()->showPage("STUDIO")));
        l.addView(actionCard("EXPERIMENTAL","FACodec conversion engine","Research prototype only. Natural Urdu speech quality and device performance are not yet approved for release.","VIEW STUDIO STATUS",()->showPage("STUDIO")));
        return sc;
    }
    private View buildProjectsPage(){
        android.widget.ScrollView sc=new android.widget.ScrollView(this);android.widget.LinearLayout l=pageColumn();l.setPadding(dp(22),dp(18),dp(22),dp(24));sc.addView(l);
        addEyebrow(l,"PROJECT LIBRARY");l.addView(pageTitle("Your projects."));
        l.addView(pageBody("Recordings and exports are stored locally on this device."));
        addPageGap(l,18);
        l.addView(actionCard("LOCAL AUDIO","Saved voice clips","Open the audio workspace to search, play, rename, export or delete saved clips.","OPEN CLIP MANAGER",()->showPage("STUDIO")));
        l.addView(pageBody("Cloud sync and cross-device project access are not connected in this preview."));
        return sc;
    }
    private void showAuthProviderSetup(String provider, String detail) {
        new android.app.AlertDialog.Builder(this).setTitle(provider)
                .setMessage(detail)
                .setPositiveButton("OK", null).show();
    }

    private void signInWithEmail(String emailValue, String passwordValue) {
        String email = emailValue == null ? "" : emailValue.trim();
        if (firebaseAuth == null) {
            showAuthProviderSetup("Account setup required",
                    "Real sign-in is wired to Firebase Authentication, but this app build has no Firebase project configuration yet. Add app/google-services.json from the VEXORA Firebase project to activate it. Your password is not stored.");
            return;
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() ||
                passwordValue == null || passwordValue.isEmpty()) {
            showAuthProviderSetup("Check your details", "Enter a valid email address and password.");
            return;
        }
        setStatus("Signing in securely…");
        firebaseAuth.signInWithEmailAndPassword(email, passwordValue)
                .addOnCompleteListener(this, task -> {
                    if (!task.isSuccessful()) {
                        String message = task.getException() == null ? "Please check your details and try again."
                                : task.getException().getLocalizedMessage();
                        showAuthProviderSetup("Sign-in failed", message == null ? "Please try again." : message);
                        setStatus("Sign-in failed.");
                        return;
                    }
                    FirebaseUser user = firebaseAuth.getCurrentUser();
                    if (user != null && !user.isEmailVerified()) {
                        user.sendEmailVerification();
                        new android.app.AlertDialog.Builder(this)
                                .setTitle("Verify your email")
                                .setMessage("A verification link has been sent to " + user.getEmail() +
                                        ". Verify your email, then sign in again.")
                                .setPositiveButton("OK", (d, w) -> {
                                    firebaseAuth.signOut();
                                    showPage("AUTH");
                                }).show();
                        return;
                    }
                    enterSignedInWorkspace();
                });
    }

    private void showCreateAccountDialog() {
        if (firebaseAuth == null) {
            showAuthProviderSetup("Firebase setup required",
                    "Account registration is implemented, but it needs the VEXORA Firebase project configuration file app/google-services.json before it can create real accounts.");
            return;
        }
        LinearLayout fields = pageColumn();
        fields.setPadding(dp(8), dp(8), dp(8), dp(4));
        EditText email = new EditText(this);
        email.setSingleLine(true);
        email.setHint("Email address");
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        fields.addView(email, new LinearLayout.LayoutParams(-1, dp(52)));
        EditText password = new EditText(this);
        password.setSingleLine(true);
        password.setHint("Password (at least 8 characters)");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(password, new LinearLayout.LayoutParams(-1, dp(52)));
        EditText confirm = new EditText(this);
        confirm.setSingleLine(true);
        confirm.setHint("Confirm password");
        confirm.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fields.addView(confirm, new LinearLayout.LayoutParams(-1, dp(52)));
        new android.app.AlertDialog.Builder(this).setTitle("Create your VEXORA account")
                .setMessage("Your password is handled by Firebase Authentication and is never saved in app preferences.")
                .setView(fields).setNegativeButton("CANCEL", null)
                .setPositiveButton("CREATE ACCOUNT", (dialog, which) -> {
                    String address = email.getText().toString().trim();
                    String secret = password.getText().toString();
                    String repeated = confirm.getText().toString();
                    if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
                        showAuthProviderSetup("Invalid email", "Enter a valid email address."); return;
                    }
                    if (secret.length() < 8) {
                        showAuthProviderSetup("Password too short", "Use at least 8 characters."); return;
                    }
                    if (!secret.equals(repeated)) {
                        showAuthProviderSetup("Passwords do not match", "Enter the same password in both fields."); return;
                    }
                    setStatus("Creating your secure account…");
                    firebaseAuth.createUserWithEmailAndPassword(address, secret)
                            .addOnCompleteListener(this, task -> {
                                if (!task.isSuccessful()) {
                                    String error = task.getException() == null ? "Please try again."
                                            : task.getException().getLocalizedMessage();
                                    showAuthProviderSetup("Account creation failed", error == null ? "Please try again." : error);
                                    setStatus("Account creation failed.");
                                    return;
                                }
                                FirebaseUser user = firebaseAuth.getCurrentUser();
                                if (user != null) user.sendEmailVerification()
                                        .addOnCompleteListener(this, sent -> {
                                            firebaseAuth.signOut();
                                            new android.app.AlertDialog.Builder(this)
                                                    .setTitle("Verify your email")
                                                    .setMessage("Your account has been created. " +
                                                            (sent.isSuccessful() ? "A verification link was sent to " + address + "." :
                                                                    "The account exists, but the verification email could not be sent. Use Forgot Password or try again after checking your connection.") +
                                                            " Verify the address before signing in.")
                                                    .setPositiveButton("OK", (d, w) -> showPage("AUTH")).show();
                                        });
                            });
                }).show();
    }

    private void sendPasswordReset(String emailValue) {
        String email = emailValue == null ? "" : emailValue.trim();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showAuthProviderSetup("Password recovery", "Enter your account email in the email field first.");
            return;
        }
        if (firebaseAuth == null) {
            showAuthProviderSetup("Firebase setup required", "Password reset becomes active when the VEXORA Firebase project configuration is added.");
            return;
        }
        firebaseAuth.sendPasswordResetEmail(email).addOnCompleteListener(this, task ->
                showAuthProviderSetup(task.isSuccessful() ? "Check your inbox" : "Reset request failed",
                        task.isSuccessful() ? "If an account exists for " + email + ", Firebase has sent a password reset link."
                                : "Could not send the reset email. Check the address and connection, then try again."));
    }

    private void enterSignedInWorkspace() {
        preferences.edit().putBoolean("guest_entry_completed", true).apply();
        if (bottomNavigation != null) bottomNavigation.setVisibility(View.VISIBLE);
        if (accountBadge != null) {
            FirebaseUser user = firebaseAuth == null ? null : firebaseAuth.getCurrentUser();
            accountBadge.setText(user == null ? "ACCOUNT" : "SIGNED IN  •  " +
                    (user.getDisplayName() == null || user.getDisplayName().trim().isEmpty()
                            ? user.getEmail() : user.getDisplayName()));
            accountBadge.setVisibility(View.VISIBLE);
        }
        setStatus("Signed in securely.");
        showPage("HOME");
    }

    private void startGoogleSignIn() {
        if (firebaseAuth == null) {
            showAuthProviderSetup("Google sign-in setup required",
                    "Add the VEXORA Firebase app configuration and enable Google in Firebase Authentication before Google sign-in can connect.");
            return;
        }
        int clientIdResource = getResources().getIdentifier("default_web_client_id", "string", getPackageName());
        if (clientIdResource == 0) {
            showAuthProviderSetup("Google OAuth setup required",
                    "The Firebase configuration has no generated Web OAuth client ID. Configure the Google provider and OAuth client in Firebase Console, then rebuild.");
            return;
        }
        String serverClientId = getString(clientIdResource);
        if (serverClientId == null || serverClientId.trim().isEmpty()) {
            showAuthProviderSetup("Google OAuth setup required", "The Web OAuth client ID is missing from the Firebase configuration.");
            return;
        }
        setStatus("Connecting to Google securely…");
        GetGoogleIdOption googleOption = new GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(serverClientId)
                .setAutoSelectEnabled(false)
                .build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build();
        CredentialManager manager = CredentialManager.create(this);
        manager.getCredentialAsync(this, request, null, ContextCompat.getMainExecutor(this),
                new androidx.credentials.CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override public void onResult(GetCredentialResponse response) {
                        Credential credential = response.getCredential();
                        if (!(credential instanceof CustomCredential) ||
                                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
                            setStatus("Google did not return a supported sign-in credential.");
                            showAuthProviderSetup("Google sign-in incomplete", "Please choose a Google account and try again.");
                            return;
                        }
                        try {
                            GoogleIdTokenCredential googleCredential =
                                    GoogleIdTokenCredential.createFrom(((CustomCredential) credential).getData());
                            com.google.firebase.auth.AuthCredential firebaseCredential =
                                    GoogleAuthProvider.getCredential(googleCredential.getIdToken(), null);
                            firebaseAuth.signInWithCredential(firebaseCredential).addOnCompleteListener(MainActivity.this, task -> {
                                if (task.isSuccessful()) enterSignedInWorkspace();
                                else {
                                    String message = task.getException() == null ? "Google account sign-in failed."
                                            : task.getException().getLocalizedMessage();
                                    showAuthProviderSetup("Google sign-in failed", message == null ? "Please try again." : message);
                                    setStatus("Google sign-in failed.");
                                }
                            });
                        } catch (Exception e) {
                            showAuthProviderSetup("Google sign-in failed", "The Google credential could not be read. Please try again.");
                            setStatus("Google credential could not be read.");
                        }
                    }
                    @Override public void onError(GetCredentialException e) {
                        String message = e.getMessage();
                        showAuthProviderSetup("Google sign-in cancelled or unavailable",
                                message == null ? "No account was signed in. Please try again." : message);
                        setStatus("Google sign-in was not completed.");
                    }
                });
    }

    private void startBiometricUnlock(boolean enableAfterSuccess) {
        FirebaseUser user = firebaseAuth == null ? null : firebaseAuth.getCurrentUser();
        if (user == null || !user.isEmailVerified()) {
            showAuthProviderSetup("Sign in first", "Biometric unlock protects an existing verified VEXORA account. Sign in and verify your email first.");
            return;
        }
        final int authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG |
                BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        BiometricManager manager = BiometricManager.from(this);
        int availability = manager.canAuthenticate(authenticators);
        if (availability != BiometricManager.BIOMETRIC_SUCCESS) {
            showAuthProviderSetup("Biometrics unavailable",
                    "Set up a secure screen lock and an enrolled fingerprint or supported face unlock in Android settings, then try again.");
            return;
        }
        BiometricPrompt prompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        if (enableAfterSuccess) {
                            preferences.edit().putBoolean("biometric_unlock_enabled", true).apply();
                            setStatus("Biometric unlock enabled on this device.");
                        } else {
                            if (bottomNavigation != null) bottomNavigation.setVisibility(View.VISIBLE);
                            setStatus("VEXORA unlocked.");
                            showPage("HOME");
                        }
                    }
                    @Override public void onAuthenticationError(int errorCode, CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        setStatus("Biometric authentication was not completed.");
                    }
                    @Override public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        setStatus("Biometric did not match. Try again.");
                    }
                });
        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(enableAfterSuccess ? "Enable VEXORA biometric unlock" : "Unlock VEXORA Voice Studio")
                .setSubtitle("Confirm with your device biometrics or screen-lock credential")
                .setAllowedAuthenticators(authenticators)
                .build();
        prompt.authenticate(info);
    }

    private void signOutAccount() {
        if (firebaseAuth != null) firebaseAuth.signOut();
        // A device biometric gate must never remain enabled after the account it protected is signed out.
        preferences.edit()
                .putBoolean("guest_entry_completed", false)
                .putBoolean("biometric_unlock_enabled", false)
                .apply();
        if (bottomNavigation != null) bottomNavigation.setVisibility(View.GONE);
        showPage("AUTH");
        setStatus("Signed out. Device biometric unlock was disabled for this account.");
    }

    private View buildWelcomeLoginPage(){
        android.widget.FrameLayout root=new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.rgb(14,15,21));
        LoginWaveBackdrop backdrop=new LoginWaveBackdrop(this);
        root.addView(backdrop,new android.widget.FrameLayout.LayoutParams(-1,-1));
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page=pageColumn();
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(dp(25),dp(34),dp(25),dp(24));
        scroll.addView(page);
        TextView brand=pageEyebrow("V E X O R A   /   VOICE STUDIO");
        brand.setTextColor(Color.rgb(229,211,181));
        brand.setGravity(Gravity.CENTER);
        page.addView(brand);
        TextView title=pageTitle("Welcome Back");
        title.setGravity(Gravity.CENTER);
        title.setTextSize(30);
        title.setPadding(0,dp(18),0,dp(8));
        page.addView(title);
        TextView intro=pageBody("Sign in to continue to your voice workspace.");
        intro.setTextColor(Color.rgb(190,183,178));
        intro.setGravity(Gravity.CENTER);
        page.addView(intro);
        addPageGap(page,dp(25));
        LinearLayout card=pageColumn();
        card.setPadding(dp(20),dp(22),dp(20),dp(20));
        card.setBackground(roundedPanel(Color.rgb(247,242,232),Color.rgb(132,111,87),22));
        card.setElevation(dp(16));
        TextView emailLabel=new TextView(this);
        emailLabel.setText("EMAIL ADDRESS");
        emailLabel.setTextColor(Color.rgb(79,70,61));
        emailLabel.setTextSize(10);
        emailLabel.setTypeface(null,1);
        emailLabel.setLetterSpacing(.08f);
        card.addView(emailLabel);
        EditText email=new EditText(this);
        email.setSingleLine(true);
        email.setTextSize(14);
        email.setHint("you@example.com");
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setPadding(dp(14),0,dp(14),0);
        email.setBackground(roundedPanel(Color.rgb(239,234,224),Color.rgb(220,210,193),12));
        LinearLayout.LayoutParams fieldLp=new LinearLayout.LayoutParams(-1,dp(51));
        fieldLp.topMargin=dp(7);
        card.addView(email,fieldLp);
        addPageGap(card,dp(15));
        TextView passwordLabel=new TextView(this);
        passwordLabel.setText("PASSWORD");
        passwordLabel.setTextColor(Color.rgb(79,70,61));
        passwordLabel.setTextSize(10);
        passwordLabel.setTypeface(null,1);
        passwordLabel.setLetterSpacing(.08f);
        card.addView(passwordLabel);
        EditText password=new EditText(this);
        password.setSingleLine(true);
        password.setTextSize(14);
        password.setHint("Enter your password");
        password.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setPadding(dp(14),0,dp(14),0);
        password.setBackground(roundedPanel(Color.rgb(239,234,224),Color.rgb(220,210,193),12));
        LinearLayout.LayoutParams passLp=new LinearLayout.LayoutParams(-1,dp(51));
        passLp.topMargin=dp(7);
        password.setTextColor(Color.rgb(43,39,34));
        password.setHintTextColor(Color.rgb(132,121,106));
        password.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        card.addView(password,passLp);
        TextView togglePassword=new TextView(this);
        togglePassword.setText("SHOW PASSWORD");
        togglePassword.setTextColor(Color.rgb(137,102,63));
        togglePassword.setTextSize(10);
        togglePassword.setGravity(Gravity.END);
        togglePassword.setPadding(0,dp(9),0,dp(2));
        togglePassword.setOnClickListener(v -> {
            int cursor = password.getSelectionStart();
            boolean hidden = password.getTransformationMethod() instanceof android.text.method.PasswordTransformationMethod;
            password.setTransformationMethod(hidden ? android.text.method.HideReturnsTransformationMethod.getInstance() :
                    android.text.method.PasswordTransformationMethod.getInstance());
            togglePassword.setText(hidden ? "HIDE PASSWORD" : "SHOW PASSWORD");
            if (cursor >= 0) password.setSelection(Math.min(cursor, password.length()));
        });
        card.addView(togglePassword,new LinearLayout.LayoutParams(-1,-2));
        TextView forgot=new TextView(this);
        forgot.setText("Forgot password?");
        forgot.setTextColor(Color.rgb(137,102,63));
        forgot.setTextSize(11);
        forgot.setGravity(Gravity.END);
        forgot.setPadding(0,dp(12),0,dp(13));
        forgot.setOnClickListener(v -> sendPasswordReset(email.getText().toString()));
        card.addView(forgot);
        TextView login=new TextView(this);
        login.setText("LOG IN");
        login.setGravity(Gravity.CENTER);
        login.setTextColor(Color.WHITE);
        login.setTextSize(13);
        login.setTypeface(null,1);
        login.setLetterSpacing(.08f);
        login.setBackground(roundedPanel(Color.rgb(143,108,65),Color.rgb(143,108,65),13));
        login.setPadding(0,dp(16),0,dp(16));
        login.setOnClickListener(v -> signInWithEmail(email.getText().toString(), password.getText().toString()));
        card.addView(login,new LinearLayout.LayoutParams(-1,-2));
        TextView createAccount = new TextView(this);
        createAccount.setText("Create a new account");
        createAccount.setTextColor(Color.rgb(137,102,63));
        createAccount.setGravity(Gravity.CENTER);
        createAccount.setTextSize(12);
        createAccount.setPadding(0,dp(14),0,dp(4));
        createAccount.setOnClickListener(v -> showCreateAccountDialog());
        card.addView(createAccount,new LinearLayout.LayoutParams(-1,-2));
        addPageGap(card,dp(12));
        TextView biometric=new TextView(this);
        biometric.setText("⌗   USE DEVICE BIOMETRIC UNLOCK");
        biometric.setGravity(Gravity.CENTER);
        biometric.setTextColor(Color.rgb(82,71,56));
        biometric.setTextSize(11);
        biometric.setTypeface(null,1);
        biometric.setPadding(0,dp(14),0,dp(14));
        biometric.setBackground(roundedPanel(Color.rgb(243,238,227),Color.rgb(218,205,182),12));
        biometric.setOnClickListener(v -> startBiometricUnlock(false));
        card.addView(biometric,new LinearLayout.LayoutParams(-1,-2));
        addPageGap(card,dp(17));
        TextView or=new TextView(this);
        or.setText("OR CONTINUE WITH");
        or.setTextColor(Color.rgb(132,118,99));
        or.setTextSize(9);
        or.setGravity(Gravity.CENTER);
        card.addView(or);
        addPageGap(card,dp(12));
        TextView google=new TextView(this);
        google.setText("G     Continue with Google");
        google.setGravity(Gravity.CENTER);
        google.setTextColor(Color.rgb(54,46,38));
        google.setTextSize(12);
        google.setTypeface(null,1);
        google.setPadding(0,dp(14),0,dp(14));
        google.setBackground(roundedPanel(Color.WHITE,Color.rgb(218,205,182),12));
        google.setOnClickListener(v -> startGoogleSignIn());
        card.addView(google,new LinearLayout.LayoutParams(-1,-2));
        page.addView(card,new LinearLayout.LayoutParams(-1,-2));
        addPageGap(page,dp(19));
        TextView guest=new TextView(this);
        guest.setText("CONTINUE AS GUEST");
        guest.setGravity(Gravity.CENTER);
        guest.setTextColor(Color.WHITE);
        guest.setTextSize(12);
        guest.setTypeface(null,1);
        guest.setLetterSpacing(.07f);
        guest.setPadding(dp(16),dp(15),dp(16),dp(15));
        guest.setBackground(roundedPanel(Color.rgb(47,39,46),Color.rgb(132,104,75),14));
        guest.setOnClickListener(v->{preferences.edit().putBoolean("guest_entry_completed",true).apply();if(bottomNavigation!=null)bottomNavigation.setVisibility(View.VISIBLE);showPage("HOME");});
        page.addView(guest,new LinearLayout.LayoutParams(-1,-2));
        TextView privacy=pageBody("Guest mode stays on this device. No account is created and cloud sync is off.");
        privacy.setTextColor(Color.rgb(188,179,165));
        privacy.setGravity(Gravity.CENTER);
        privacy.setTextSize(10);
        privacy.setPadding(dp(8),dp(13),dp(8),0);
        page.addView(privacy);
        TextView footer=pageBody("DEVELOPED BY KB SOFTWARE GROUP");
        footer.setTextColor(Color.rgb(153,133,106));
        footer.setTextSize(9);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0,dp(22),0,0);
        page.addView(footer);
        root.addView(scroll,new android.widget.FrameLayout.LayoutParams(-1,-1));
        return root;
    }

    private final class LoginWaveBackdrop extends View {
        private final android.graphics.Paint wavePaint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float phase=0f;
        private android.animation.ValueAnimator animator;
        LoginWaveBackdrop(android.content.Context c){super(c);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();animator=android.animation.ValueAnimator.ofFloat(0f,1f);animator.setDuration(9000);animator.setRepeatCount(android.animation.ValueAnimator.INFINITE);animator.addUpdateListener(a->{phase=(float)a.getAnimatedValue()*6.28318f;invalidate();});animator.start();}
        @Override protected void onDetachedFromWindow(){if(animator!=null){animator.cancel();animator=null;}super.onDetachedFromWindow();}
        @Override protected void onDraw(android.graphics.Canvas canvas){super.onDraw(canvas);float w=getWidth(),h=getHeight();int[] colors={Color.rgb(17,18,25),Color.rgb(35,29,37),Color.rgb(75,54,67),Color.rgb(133,99,72)};for(int layer=0;layer<4;layer++){android.graphics.Path path=new android.graphics.Path();float base=h*(.09f+layer*.047f);path.moveTo(0,base);for(int x=0;x<=w;x+=dp(5)){float y=(float)(base+Math.sin(x/w*5.2+phase+layer*.72)*h*(.025+layer*.004)+Math.sin(x/w*2.1-phase*.55)*h*.012);path.lineTo(x,y);}path.lineTo(w,0);path.lineTo(0,0);path.close();wavePaint.setColor(colors[layer]);wavePaint.setAlpha(105-layer*13);canvas.drawPath(path,wavePaint);}}
    }
    private View buildSettingsPage(){
        android.widget.ScrollView sc=new android.widget.ScrollView(this);
        android.widget.LinearLayout l=pageColumn();
        l.setPadding(dp(22),dp(18),dp(22),dp(28));
        sc.addView(l);
        FirebaseUser signedUser = firebaseAuth == null ? null : firebaseAuth.getCurrentUser();
        addEyebrow(l,"PREFERENCES  /  YOUR WORKSPACE");
        l.addView(pageTitle("Account & settings."));
        l.addView(pageBody("Manage your local workspace, audio preferences and privacy."));
        addPageGap(l,18);

        android.widget.LinearLayout accountPanel=pageColumn();
        accountPanel.setPadding(dp(17),dp(17),dp(17),dp(17));
        accountPanel.setBackground(roundedPanel(Color.rgb(35,29,39),Color.rgb(112,83,104),22));
        android.widget.LinearLayout accountTop=new android.widget.LinearLayout(this);
        accountTop.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.TextView avatar=new android.widget.TextView(this);
        avatar.setText(signedUser == null ? "G" : "V");
        avatar.setTextColor(Color.rgb(31,25,34));
        avatar.setTextSize(23);
        avatar.setTypeface(null,1);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(roundedPanel(Color.rgb(224,192,211),Color.rgb(224,192,211),18));
        accountTop.addView(avatar,new android.widget.LinearLayout.LayoutParams(dp(48),dp(48)));
        android.widget.LinearLayout identity=pageColumn();
        identity.setPadding(dp(12),0,0,0);
        android.widget.TextView guestTitle=pageTitle(signedUser == null ? "Guest workspace" :
                (signedUser.getDisplayName() == null || signedUser.getDisplayName().trim().isEmpty() ? "VEXORA account" : signedUser.getDisplayName()));
        guestTitle.setTextSize(18);
        identity.addView(guestTitle);
        android.widget.TextView guestMeta=pageBody(signedUser == null ? "LOCAL DEVICE  •  NOT SIGNED IN" :
                (signedUser.getEmail() == null ? "VERIFIED ACCOUNT" : signedUser.getEmail()));
        guestMeta.setTextSize(9);
        guestMeta.setLetterSpacing(.07f);
        identity.addView(guestMeta);
        accountTop.addView(identity,new android.widget.LinearLayout.LayoutParams(0,-2,1f));
        accountPanel.addView(accountTop);
        addPageGap(accountPanel,14);
        android.widget.TextView localNote=pageBody("Your recordings and saved clips remain on this device. Signing in does not automatically upload audio or enable cloud sync.");
        accountPanel.addView(localNote);
        addPageGap(accountPanel,14);
        android.widget.TextView guestStatus=new android.widget.TextView(this);
        guestStatus.setText(signedUser == null ? "  ✓  GUEST MODE ACTIVE" : "  ✓  FIREBASE ACCOUNT SIGNED IN");
        guestStatus.setTextColor(Color.rgb(224,198,215));
        guestStatus.setTextSize(10);
        guestStatus.setTypeface(null,1);
        guestStatus.setPadding(dp(11),dp(9),dp(11),dp(9));
        guestStatus.setBackground(roundedPanel(Color.rgb(48,39,50),Color.rgb(103,78,98),18));
        accountPanel.addView(guestStatus,new android.widget.LinearLayout.LayoutParams(-2,-2));
        l.addView(accountPanel,new android.widget.LinearLayout.LayoutParams(-1,-2));

        addPageGap(l,20);
        addEyebrow(l,"ACCOUNT SERVICES");
        if (signedUser != null) {
            l.addView(actionCard("SIGNED IN", signedUser.getEmail() == null ? "VEXORA account" : signedUser.getEmail(), signedUser.isEmailVerified() ? "Email verified. Your Firebase account session is active." : "Email verification is pending. Verify your address to complete account setup.", "SIGN OUT", () -> signOutAccount()));
        } else {
            l.addView(actionCard("SECURE ACCESS","Google & email sign-in", firebaseAuth == null ? "Firebase project configuration is required before real account sign-in can activate." : "Email registration, sign-in, verification and password recovery are available.", firebaseAuth == null ? "SETUP REQUIRED" : "OPEN LOGIN", () -> showPage("AUTH")));
        }
        addPageGap(l,8);
        boolean biometricEnabled = preferences.getBoolean("biometric_unlock_enabled", false);
        l.addView(actionCard("DEVICE SECURITY","Biometric unlock",
                biometricEnabled ? "Biometric unlock is enabled on this device. It protects the next app launch after a verified account sign-in." :
                        "Use your device fingerprint or supported face authentication to unlock an already signed-in VEXORA account.",
                biometricEnabled ? "DISABLE BIOMETRICS" : "SET UP BIOMETRICS",
                () -> {
                    if (preferences.getBoolean("biometric_unlock_enabled", false)) {
                        preferences.edit().putBoolean("biometric_unlock_enabled", false).apply();
                        setStatus("Biometric unlock disabled.");
                        showPage("SETTINGS");
                    } else startBiometricUnlock(true);
                }));
        addPageGap(l,8);
        addEyebrow(l,"DEVICE & APP");
        l.addView(actionCard("AUDIO","Android voice settings","Manage installed system text-to-speech voices.","OPEN ANDROID SETTINGS",()->openTtsSettings()));
        l.addView(actionCard("PERMISSIONS","Microphone & app access","Review VEXORA microphone and Android app permissions.","APP PERMISSIONS",()->openAppPermissionSettings()));
        l.addView(actionCard("PRIVACY","Local-first audio","Recording and clips stay on this device unless you explicitly use a configured cloud provider.","PRIVACY DETAILS",()->new android.app.AlertDialog.Builder(this).setTitle("Privacy").setMessage("Local recordings remain on this device. Optional Azure text-to-speech sends text only after confirmation. No account sync is configured.").setPositiveButton("CLOSE",null).show()));
        android.widget.TextView footer=pageBody("VEXORA VOICE STUDIO  •  DEVELOPED BY KB SOFTWARE GROUP");
        footer.setTextSize(9);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0,dp(22),0,dp(5));
        l.addView(footer);
        return sc;
    }
    private void showPage(String page){
        if(pageHost==null)return;
        View next=pageViews.get(page);if(next==null)return;
        View current=pageViews.get(activePage);
        if(current!=null && current!=next)current.setVisibility(View.GONE);
        next.setVisibility(View.VISIBLE);
        next.setAlpha(0.72f);next.setTranslationY(dp(8));
        next.animate().alpha(1f).translationY(0).setDuration(240).start();
        activePage=page;
    }

    private void buildLegacyStudioUi() {
        ScrollView scroll = new ScrollView(this);
        studioScroll = scroll;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(28), dp(22), dp(24));
        root.setBackgroundColor(Color.rgb(16,16,24));
        scroll.addView(root);
        LinearLayout brandPanel = new LinearLayout(this);
        brandPanel.setGravity(Gravity.CENTER_VERTICAL);
        brandPanel.setOrientation(LinearLayout.HORIZONTAL);
        brandPanel.setPadding(dp(16), dp(16), dp(16), dp(16));
        brandPanel.setBackground(roundedPanel(Color.rgb(30,27,39), Color.rgb(105,78,101), 20));
        TextView brandMark = new TextView(this);
        brandMark.setText("V");
        brandMark.setGravity(Gravity.CENTER);
        brandMark.setTextColor(Color.rgb(24,20,29));
        brandMark.setTextSize(25);
        brandMark.setTypeface(null, 1);
        brandMark.setBackground(roundedPanel(Color.rgb(222,190,211), Color.rgb(222,190,211), 16));
        brandPanel.addView(brandMark, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);
        brandText.setPadding(dp(14), 0, 0, 0);
        TextView brand = new TextView(this);
        brand.setText("V E X O R A");
        brand.setTextColor(Color.rgb(232,205,222));
        brand.setTextSize(12);
        brand.setLetterSpacing(.18f);
        brandText.addView(brand);
        TextView title = new TextView(this);
        title.setText("VOICE STUDIO");
        title.setTextColor(Color.WHITE);
        title.setTextSize(23);
        title.setTypeface(null, 1);
        title.setPadding(0, dp(3), 0, dp(2));
        brandText.addView(title);
        TextView sub = new TextView(this);
        sub.setText("PERSONAL AUDIO WORKSPACE  •  v0.1.0");
        sub.setTextColor(Color.rgb(178,169,185));
        sub.setTextSize(9);
        sub.setLetterSpacing(.06f);
        brandText.addView(sub);
        brandPanel.addView(brandText, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(brandPanel, new LinearLayout.LayoutParams(-1, -2));
        addGap(root, 14);
        TextView studioEyebrow = pageEyebrow("STUDIO WORKFLOW  /  SELECT A TOOL");
        root.addView(studioEyebrow);
        android.widget.HorizontalScrollView studioNavScroll = new android.widget.HorizontalScrollView(this);
        studioNavScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout studioNav = new LinearLayout(this);
        studioNav.setOrientation(LinearLayout.HORIZONTAL);
        studioNav.setPadding(0,dp(8),0,dp(7));
        String[][] studioSections={{"TEXT TO VOICE","01  TEXT TO VOICE"},{"RECORD","02  MICROPHONE RECORDING"},{"CLIPS","03  VOICE CLIPS LIBRARY"},{"SETTINGS","04  PERMISSIONS & CALL SETTINGS"}};
        for(String[] entry:studioSections){
            TextView chip=new TextView(this);
            chip.setText(entry[0]);
            chip.setTextColor(Color.rgb(235,211,226));
            chip.setTextSize(9);
            chip.setTypeface(null,1);
            chip.setLetterSpacing(.04f);
            chip.setPadding(dp(13),dp(11),dp(13),dp(11));
            chip.setBackground(roundedPanel(Color.rgb(39,32,43),Color.rgb(91,69,88),22));
            LinearLayout.LayoutParams chipLp=new LinearLayout.LayoutParams(-2,-2);
            chipLp.rightMargin=dp(7);
            studioNav.addView(chip,chipLp);
            chip.setOnClickListener(v->scrollToStudioSection(entry[1]));
        }
        studioNavScroll.addView(studioNav);
        root.addView(studioNavScroll,new LinearLayout.LayoutParams(-1,-2));
        addGap(root, 9);
        section(root, "01  TEXT TO VOICE");
        textInput = new EditText(this);
        textInput.setHint("Yahan Urdu ya Roman Urdu text likhein…");
        textInput.setHintTextColor(Color.GRAY);
        textInput.setTextColor(Color.WHITE);
        textInput.setTextSize(16);
        textInput.setGravity(Gravity.TOP);
        textInput.setMinLines(4);
        textInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        textInput.setBackgroundColor(Color.rgb(34,34,47));
        root.addView(textInput, new LinearLayout.LayoutParams(-1, dp(130)));
        addGap(root, 10);
        TextView voiceLabel = new TextView(this);
        voiceLabel.setText("Installed offline voice profile");
        voiceLabel.setTextColor(Color.WHITE);
        voiceLabel.setTextSize(14);
        voiceLabel.setPadding(0, dp(12), 0, dp(5));
        root.addView(voiceLabel);
        voiceSpinner = new Spinner(this);
        root.addView(voiceSpinner, new LinearLayout.LayoutParams(-1, dp(52)));
        Button androidVoiceSettings = button("OPEN ANDROID TEXT-TO-SPEECH SETTINGS");
        root.addView(androidVoiceSettings);
        androidVoiceSettings.setOnClickListener(v -> openTtsSettings());
        Button refreshVoices = button("REFRESH INSTALLED VOICES");
        root.addView(refreshVoices);
        refreshVoices.setOnClickListener(v -> populateVoiceProfiles());
        voiceProfileStatus = new TextView(this);
        voiceProfileStatus.setText("Voice profile will load after the TTS engine starts.");
        voiceProfileStatus.setTextColor(Color.LTGRAY);
        voiceProfileStatus.setTextSize(12);
        root.addView(voiceProfileStatus);
        pitchBar = slider(root, "Voice pitch", 50, 0, 100);
        speedBar = slider(root, "Speaking speed", 50, 0, 100);
        bindPersistentSlider(pitchBar, "tts_pitch", 50);
        bindPersistentSlider(speedBar, "tts_speed", 50);
        TextView modeLabel = new TextView(this);
        modeLabel.setText("Voice generation mode");
        modeLabel.setTextColor(Color.WHITE);
        modeLabel.setTextSize(14);
        modeLabel.setPadding(0, dp(12), 0, dp(5));
        root.addView(modeLabel);
        engineModeSpinner = new Spinner(this);
        ArrayAdapter<String> modeAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{"Offline • on this phone", "Online AI • Azure (user-configured F0)"});
        modeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        engineModeSpinner.setAdapter(modeAdapter);
        engineModeSpinner.setSelection(preferences.getBoolean("cloud_tts_enabled", false) ? 1 : 0);
        engineModeSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                preferences.edit().putBoolean("cloud_tts_enabled", position == 1).apply();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        root.addView(engineModeSpinner, new LinearLayout.LayoutParams(-1, dp(52)));
        Button cloudSetup = button("CONFIGURE ONLINE AI (AZURE)");
        root.addView(cloudSetup);
        cloudSetup.setOnClickListener(v -> showCloudSetupDialog());
        Button disconnectCloud = button("DISCONNECT AZURE & DELETE SAVED KEY");
        root.addView(disconnectCloud);
        disconnectCloud.setOnClickListener(v -> confirmClearCloudConfiguration());
        Button speak = button("GENERATE & PLAY VOICE");
        root.addView(speak);
        speak.setOnClickListener(v -> speakText());
        addGap(root, 22);
        section(root, "02  MICROPHONE RECORDING");
        TextView note = new TextView(this);
        note.setText("Apni awaaz record karein, phir recording sun sakte hain. Is prototype mein recording abhi original voice hoti hai.");
        note.setTextColor(Color.LTGRAY);
        note.setTextSize(13);
        root.addView(note);
        recordingElapsed = new TextView(this);
        recordingElapsed.setText("00:00  •  READY");
        recordingElapsed.setTextColor(Color.rgb(232,205,222));
        recordingElapsed.setTextSize(22);
        recordingElapsed.setTypeface(null, 1);
        recordingElapsed.setGravity(Gravity.CENTER);
        recordingElapsed.setPadding(0, dp(14), 0, dp(8));
        root.addView(recordingElapsed, new LinearLayout.LayoutParams(-1, -2));
        recordingMeter = new RecordingWaveformView(this);
        LinearLayout.LayoutParams recordingWaveLp = new LinearLayout.LayoutParams(-1, dp(92));
        recordingWaveLp.topMargin = dp(8);
        recordingWaveLp.bottomMargin = dp(8);
        root.addView(recordingMeter, recordingWaveLp);
        addGap(root, 12);
        recordButton = button("START RECORDING");
        root.addView(recordButton);
        recordButton.setOnClickListener(v -> { if (!recording) startRecording(); else stopRecording(); });
        pauseRecordButton = button("HOLD RECORDING");
        pauseRecordButton.setEnabled(false);
        root.addView(pauseRecordButton);
        pauseRecordButton.setOnClickListener(v -> toggleRecordingPause());
        Button play = button("PLAY LAST RECORDING");
        root.addView(play);
        play.setOnClickListener(v -> playRecording());
        Button stopPlayback = button("STOP PLAYBACK");
        root.addView(stopPlayback);
        stopPlayback.setOnClickListener(v -> stopPlayback());
        playbackToggleButton = button("PAUSE PLAYBACK");
        playbackToggleButton.setEnabled(false);
        root.addView(playbackToggleButton);
        playbackToggleButton.setOnClickListener(v -> togglePlaybackPause());
        playbackTime = new TextView(this);
        playbackTime.setText("00:00 / 00:00");
        playbackTime.setTextColor(Color.LTGRAY);
        playbackTime.setTextSize(12);
        root.addView(playbackTime);
        playbackWaveform = new PlaybackWaveformView(this);
        LinearLayout.LayoutParams waveformLp = new LinearLayout.LayoutParams(-1, dp(58));
        waveformLp.topMargin = dp(8);
        waveformLp.bottomMargin = dp(3);
        root.addView(playbackWaveform, waveformLp);
        playbackWaveform.setOnTouchListener((view,event)->{
            if(event.getAction()==android.view.MotionEvent.ACTION_DOWN || event.getAction()==android.view.MotionEvent.ACTION_MOVE || event.getAction()==android.view.MotionEvent.ACTION_UP){
                float fraction=Math.max(0f,Math.min(1f,event.getX()/Math.max(1f,view.getWidth())));
                if(playbackSeekBar!=null)playbackSeekBar.setProgress((int)(fraction*1000));
                if(player!=null && event.getAction()==android.view.MotionEvent.ACTION_UP){try{player.seekTo((int)(player.getDuration()*fraction));}catch(Exception ignored){}}
                playbackWaveform.setProgress(fraction);
                return true;
            }
            return true;
        });
        playbackSeekBar = new SeekBar(this);
        playbackSeekBar.setMax(1000);
        root.addView(playbackSeekBar);
        playbackSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && player != null) {
                    try {
                        int duration = player.getDuration();
                        updatePlaybackTime((int) (duration * (progress / 1000f)), duration);
                        if(playbackWaveform!=null)playbackWaveform.setProgress(progress/1000f);
                    } catch (Exception ignored) {}
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { userSeekingPlayback = true; }
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (player != null) {
                    try {
                        int duration = player.getDuration();
                        player.seekTo((int) (duration * (seekBar.getProgress() / 1000f)));
                    } catch (Exception ignored) {}
                }
                userSeekingPlayback = false;
            }
        });
        Button export = button("EXPORT WAV FILE");
        root.addView(export);
        export.setOnClickListener(v -> exportRecording());
        addGap(root, 22);
        section(root, "03  VOICE CLIPS LIBRARY");
        TextView libraryNote = new TextView(this);
        libraryNote.setText("Saved recordings stay on this phone. Manage each clip below.");
        libraryNote.setTextColor(Color.LTGRAY);
        libraryNote.setTextSize(12);
        root.addView(libraryNote);
        section(root, "TONE SHAPING  •  EQ");
        warmthBar = slider(root, "Warmth  (left: less  •  right: more)", 50, 0, 100);
        brightnessBar = slider(root, "Brightness  (left: softer  •  right: brighter)", 50, 0, 100);
        bindPersistentSlider(warmthBar, "effect_warmth", 50);
        bindPersistentSlider(brightnessBar, "effect_brightness", 50);
        TextView toneLimitNote = new TextView(this);
        toneLimitNote.setText("These controls adjust tonal balance only. They do not convert a male voice into a female voice or change speaker identity.");
        toneLimitNote.setTextColor(Color.GRAY);
        toneLimitNote.setTextSize(11);
        toneLimitNote.setPadding(dp(2), dp(6), dp(2), dp(4));
        root.addView(toneLimitNote);
        addGap(root, 20);
        section(root, "04  PERMISSIONS & CALL SETTINGS");
        permissionStatus = new TextView(this);
        permissionStatus.setTextColor(Color.LTGRAY);
        permissionStatus.setTextSize(13);
        permissionStatus.setPadding(0, dp(8), 0, dp(8));
        root.addView(permissionStatus);
        Button micPermission = button("ENABLE MICROPHONE");
        root.addView(micPermission);
        micPermission.setOnClickListener(v -> requestMicPermission());
        Button appSettings = button("OPEN VEXORA APP PERMISSIONS");
        root.addView(appSettings);
        appSettings.setOnClickListener(v -> openAppPermissionSettings());
        Button batterySettings = button("OPEN BATTERY OPTIMIZATION SETTINGS");
        root.addView(batterySettings);
        batterySettings.setOnClickListener(v -> openBatteryOptimizationSettings());
        TextView callNote = new TextView(this);
        callNote.setText("Call compatibility: Android does not let an ordinary app grant permissions to WhatsApp/other apps or replace their call microphone. This panel can open VEXORA's own Android permission page. Other apps' permissions must be enabled by you in Android Settings.");
        callNote.setTextColor(Color.GRAY);
        callNote.setTextSize(12);
        callNote.setPadding(0, dp(8), 0, 0);
        root.addView(callNote);
        clipSearchInput = new EditText(this);
        clipSearchInput.setSingleLine(true);
        clipSearchInput.setTextSize(13);
        clipSearchInput.setTextColor(Color.WHITE);
        clipSearchInput.setHintTextColor(Color.GRAY);
        clipSearchInput.setHint("Search clips by name…");
        clipSearchInput.setPadding(dp(13), dp(8), dp(13), dp(8));
        clipSearchInput.setBackground(roundedPanel(Color.rgb(34,32,44), Color.rgb(75,62,78), 12));
        root.addView(clipSearchInput, new LinearLayout.LayoutParams(-1, dp(48)));
        clipSearchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                refreshClipLibrary();
            }
            @Override public void afterTextChanged(android.text.Editable value) {}
        });
        Button sortClips = button("SORT: NEWEST FIRST");
        root.addView(sortClips);
        sortClips.setOnClickListener(v -> {
            clipSortMode = (clipSortMode + 1) % 4;
            String[] labels = {"SORT: NEWEST FIRST", "SORT: OLDEST FIRST",
                    "SORT: NAME A–Z", "SORT: LARGEST FIRST"};
            sortClips.setText(labels[clipSortMode]);
            refreshClipLibrary();
        });
        clipSelectionInfo = new TextView(this);
        clipSelectionInfo.setText("0 CLIPS SELECTED");
        clipSelectionInfo.setTextColor(Color.rgb(220,177,204));
        clipSelectionInfo.setTextSize(11);
        clipSelectionInfo.setPadding(dp(2), dp(8), dp(2), dp(3));
        root.addView(clipSelectionInfo);
        LinearLayout selectionActions = new LinearLayout(this);
        selectionActions.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(selectionActions);
        addSmallAction(selectionActions, "SELECT VISIBLE", () -> selectVisibleClips());
        addSmallAction(selectionActions, "CLEAR SELECTION", () -> {
            selectedClipPaths.clear();
            refreshClipLibrary();
            setStatus("Clip selection cleared.");
        });
        Button exportSelected = button("EXPORT SELECTED AS ZIP");
        root.addView(exportSelected);
        exportSelected.setOnClickListener(v -> exportSelectedClips());
        Button deleteSelected = button("DELETE SELECTED CLIPS");
        root.addView(deleteSelected);
        deleteSelected.setOnClickListener(v -> deleteSelectedClips());
        Button refresh = button("REFRESH CLIPS");
        root.addView(refresh);
        refresh.setOnClickListener(v -> refreshClipLibrary());
        clipStorageInfo = new TextView(this);
        clipStorageInfo.setTextColor(Color.rgb(190,177,194));
        clipStorageInfo.setTextSize(11);
        clipStorageInfo.setPadding(dp(2), dp(5), dp(2), dp(5));
        root.addView(clipStorageInfo);
        clipsContainer = new LinearLayout(this);
        clipsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(clipsContainer);
        addGap(root, 18);
        status = new TextView(this);
        status.setText("Starting voice engine…");
        status.setTextColor(Color.rgb(215,167,200));
        status.setTextSize(13);
        root.addView(status);
        TextView footer = new TextView(this);
        footer.setText("\nVEXORA VOICE STUDIO  •  PRIVATE BUILD\nLive calls and external-app microphone routing are not enabled in this prototype.");
        footer.setTextColor(Color.GRAY);
        footer.setTextSize(11);
        root.addView(footer);
        splitStudioIntoPages(root);
        studioContainer.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
        refreshClipLibrary();
        updatePermissionStatus();
    }


    private void splitStudioIntoPages(LinearLayout root) {
        java.util.ArrayList<View> children=new java.util.ArrayList<>();
        for(int i=0;i<root.getChildCount();i++) children.add(root.getChildAt(i));
        if(children.size()<6)return;
        LinearLayout host=pageColumn();
        LinearLayout current=null;
        String active=null;
        for(int i=5;i<children.size();i++){
            View child=children.get(i);
            Object tag=child.getTag();
            if(tag instanceof String){
                String heading=(String)tag;
                if(heading.startsWith("01  "))active="TEXT TO VOICE";
                else if(heading.startsWith("02  "))active="RECORD";
                else if(heading.startsWith("03  "))active="CLIPS";
                else if(heading.startsWith("04  "))active="SETTINGS";
                if(active!=null && !studioSectionPages.containsKey(active)){
                    current=pageColumn(); current.setPadding(0,dp(5),0,dp(18));
                    studioSectionPages.put(active,current); host.addView(current,new LinearLayout.LayoutParams(-1,-2));
                }
            }
            if(current!=null)current.addView(child);
        }
        if(host.getChildCount()==0)return;
        for(View child:children)root.removeView(child);
        for(int i=0;i<5;i++)root.addView(children.get(i));
        root.addView(host,new LinearLayout.LayoutParams(-1,-2));
        for(int i=0;i<host.getChildCount();i++)host.getChildAt(i).setVisibility(i==0?View.VISIBLE:View.GONE);
    }
    private void scrollToStudioSection(String label) {
        if(studioScroll==null)return;
        View target=studioSectionPages.get(label); if(target==null)return;
        for(View page:studioSectionPages.values())page.setVisibility(page==target?View.VISIBLE:View.GONE);
        studioScroll.smoothScrollTo(0,0); target.setAlpha(0.78f); target.setTranslationY(dp(8));
        target.animate().alpha(1f).translationY(0).setDuration(260).start();
    }

    private void populateVoiceProfiles() {
        if (tts == null || voiceSpinner == null) return;
        Set<Voice> voices = tts.getVoices();
        availableOfflineVoices.clear();
        if (voices != null) {
            for (Voice voice : voices) {
                if (voice != null && !voice.isNetworkConnectionRequired()) {
                    availableOfflineVoices.add(voice);
                }
            }
        }
        java.util.Collections.sort(availableOfflineVoices, (a, b) -> {
            int aRank = voiceRank(a);
            int bRank = voiceRank(b);
            if (aRank != bRank) return Integer.compare(aRank, bRank);
            return a.getLocale().toLanguageTag().compareToIgnoreCase(b.getLocale().toLanguageTag());
        });
        List<String> labels = new ArrayList<>();
        for (Voice voice : availableOfflineVoices) {
            labels.add(voice.getName() + "  •  " + voice.getLocale().toLanguageTag());
        }
        if (labels.isEmpty()) {
            voiceSpinner.setAdapter(new ArrayAdapter<>(this,
                    android.R.layout.simple_spinner_dropdown_item,
                    new String[]{"No offline voices reported by this TTS engine"}));
            voiceSpinner.setEnabled(false);
            voiceProfileStatus.setText("Install offline voice data in Android Text-to-speech settings, then reopen VEXORA.");
            int fallback = tts.setLanguage(new Locale("ur", "PK"));
            if (fallback == TextToSpeech.LANG_MISSING_DATA || fallback == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US);
            }
            return;
        }
        voiceSpinner.setEnabled(true);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        loadingVoiceProfiles = true;
        voiceSpinner.setAdapter(adapter);
        String savedName = preferences.getString("tts_voice_name", "");
        int selected = -1;
        for (int i = 0; i < availableOfflineVoices.size(); i++) {
            if (availableOfflineVoices.get(i).getName().equals(savedName)) {
                selected = i;
                break;
            }
        }
        if (selected < 0) {
            for (int i = 0; i < availableOfflineVoices.size(); i++) {
                Locale locale = availableOfflineVoices.get(i).getLocale();
                if ("ur".equalsIgnoreCase(locale.getLanguage()) &&
                        ("PK".equalsIgnoreCase(locale.getCountry()) || locale.getCountry().isEmpty())) {
                    selected = i;
                    break;
                }
            }
        }
        if (selected < 0) selected = 0;
        voiceSpinner.setSelection(selected, false);
        applyVoiceProfile(selected, false);
        voiceSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!loadingVoiceProfiles) applyVoiceProfile(position, true);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        loadingVoiceProfiles = false;
    }

    private int voiceRank(Voice voice) {
        Locale locale = voice.getLocale();
        if ("ur".equalsIgnoreCase(locale.getLanguage()) && "PK".equalsIgnoreCase(locale.getCountry())) return 0;
        if ("ur".equalsIgnoreCase(locale.getLanguage())) return 1;
        if ("en".equalsIgnoreCase(locale.getLanguage()) && "PK".equalsIgnoreCase(locale.getCountry())) return 2;
        return 3;
    }

    private void applyVoiceProfile(int position, boolean save) {
        if (tts == null || position < 0 || position >= availableOfflineVoices.size()) return;
        Voice selected = availableOfflineVoices.get(position);
        int result = tts.setVoice(selected);
        if (result == TextToSpeech.SUCCESS) {
            if (save) preferences.edit().putString("tts_voice_name", selected.getName()).apply();
            if (voiceProfileStatus != null) {
                voiceProfileStatus.setText("Active: " + selected.getName() + "  •  " +
                        selected.getLocale().toLanguageTag() + "  •  Offline");
            }
            setStatus("Voice profile selected and saved on this phone.");
        } else if (voiceProfileStatus != null) {
            voiceProfileStatus.setText("This voice could not be activated. Choose another installed voice.");
        }
    }

    private void bindPersistentSlider(SeekBar bar, String key, int defaultValue) {
        int saved = preferences.getInt(key, defaultValue);
        bar.setProgress(Math.max(0, Math.min(100, saved)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) preferences.edit().putInt(key, progress).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private void openTtsSettings() {
        try {
            // Public Android TTS action; opens the system voice-data screen.
            startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
        } catch (Exception e) {
            try {
                // Some devices do not expose a dedicated TTS data screen.
                startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {
                setStatus("Android system settings are not available on this phone.");
            }
        }
    }

    private void requestMicPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            setStatus("Microphone permission is already enabled.");
            updatePermissionStatus();
        } else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    private void openAppPermissionSettings() {
        Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        startActivity(intent);
    }

    private void openBatteryOptimizationSettings() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("Background recording reliability")
            .setMessage("Some Android and Samsung battery settings can stop long background recordings. In the next screen, find VEXORA and choose an unrestricted or not-optimized option if your phone offers it. This is optional and does not guarantee uninterrupted recording.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("OPEN SETTINGS", (dialog, which) -> {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                } catch (Exception error) {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
                    catch (Exception ignored) { setStatus("Could not open Android battery settings."); }
                }
            }).show();
    }

    private void updatePermissionStatus() {
        if (permissionStatus == null) return;
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        String notification = Build.VERSION.SDK_INT < 33 ? "Not required" :
                (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        ? "Allowed" : "Not allowed");
        permissionStatus.setText("VEXORA microphone: " + (mic ? "Allowed" : "Not allowed") +
                "\nRecording notifications: " + notification +
                "\nVoice settings: Saved automatically on this phone.");
    }

    @Override protected void onResume() {
        super.onResume();
        updatePermissionStatus();
        if (RecordingForegroundService.isActive && RecordingForegroundService.stopping) {
            recording = true;
            recordingPaused = false;
            if (recordingMeter != null) recordingMeter.setRecordingState(true, false);
            if (recordButton != null) {
                recordButton.setText("SAVING RECORDING…");
                recordButton.setEnabled(false);
            }
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("HOLD RECORDING");
                pauseRecordButton.setEnabled(false);
            }
            if (recordingElapsed != null)
                recordingElapsed.setText(formatRecordingTime(RecordingForegroundService.elapsedSeconds) +
                        "  •  SAVING");
            setStatus("Finishing and saving your recording…");
        } else if (RecordingForegroundService.isActive && RecordingForegroundService.recordingActive) {
            recording = true;
            recordingPaused = RecordingForegroundService.paused;
            if (recordingMeter != null) recordingMeter.setRecordingState(!recordingPaused, recordingPaused);
            if (recordButton != null) {
                recordButton.setText("STOP & SAVE RECORDING");
                recordButton.setEnabled(true);
            }
            if (pauseRecordButton != null) {
                pauseRecordButton.setText(recordingPaused ? "RESUME RECORDING" : "HOLD RECORDING");
                pauseRecordButton.setEnabled(true);
            }
            if (recordingElapsed != null)
                recordingElapsed.setText(formatRecordingTime(RecordingForegroundService.elapsedSeconds) +
                        (recordingPaused ? "  •  HELD" : "  •  RECORDING"));
            setStatus(recordingPaused
                    ? "Recording is held in the background. Resume to continue the same clip."
                    : "Recording is active in the foreground service.");
        } else if (RecordingForegroundService.isActive) {
            // The service has started but AudioRecord is still initializing.
            // Keep the UI in a startup state so a recreated Activity cannot launch a duplicate session.
            recording = true;
            recordingPaused = false;
            if (recordButton != null) {
                recordButton.setText("STOP & SAVE RECORDING");
                recordButton.setEnabled(true);
            }
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("HOLD RECORDING");
                pauseRecordButton.setEnabled(false);
            }
            if (recordingElapsed != null)
                recordingElapsed.setText("00:00  •  STARTING");
            setStatus("Recording service is initializing the microphone…");
        } else {
            recording = false;
            recordingPaused = false;
            if (recordButton != null) {
                recordButton.setText("START RECORDING");
                recordButton.setEnabled(true);
            }
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("HOLD RECORDING");
                pauseRecordButton.setEnabled(false);
            }
        }
    }

    private SeekBar slider(LinearLayout root, String label, int initial, int min, int max) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setPadding(0, dp(12), 0, 0);
        root.addView(t);
        SeekBar s = new SeekBar(this);
        s.setMax(max-min);
        s.setProgress(initial-min);
        root.addView(s);
        return s;
    }
    private void section(LinearLayout root, String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTag(s);
        t.setTextColor(Color.rgb(224,190,213));
        t.setTextSize(11);
        t.setLetterSpacing(.10f);
        t.setTypeface(null, 1);
        t.setPadding(dp(2), dp(5), 0, dp(9));
        root.addView(t);
        View line = new View(this);
        line.setBackgroundColor(Color.rgb(75,61,79));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.bottomMargin = dp(10);
        root.addView(line, lp);
    }
    private android.graphics.drawable.GradientDrawable roundedPanel(int fill, int stroke, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), stroke);
        return d;
    }
    private Button button(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(12);
        b.setLetterSpacing(.035f);
        b.setTypeface(null, 1);
        b.setTextColor(Color.rgb(250,246,250));
        b.setAllCaps(false);
        b.setPadding(dp(14), dp(5), dp(14), dp(5));
        b.setBackground(roundedPanel(Color.rgb(66,48,69), Color.rgb(105,78,105), 14));
        b.setElevation(dp(1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(54));
        p.topMargin = dp(8);
        b.setLayoutParams(p);
        return b;
    }
    private void showAboutDialog() {
        String details = "VEXORA VOICE STUDIO\\nPersonal audio workspace\\n\\n"
                + "Developed by\\nKB SOFTWARE GROUP\\n\\n"
                + "Application: VEXORA VOICE STUDIO\\n"
                + "Version: 0.1.0 (Private Build)\\n"
                + "Package: " + getPackageName() + "\\n\\n"
                + "Designed for on-device recording, voice playback and clip management.\\n\\n"
                + "Online AI is optional and requires your own separately configured provider account. "
                + "No automatic paid fallback is enabled.\\n\\n"
                + "WhatsApp and cellular-call microphone replacement is not supported by standard Android app permissions.";
        new android.app.AlertDialog.Builder(this)
                .setTitle("VEXORA  •  ABOUT")
                .setMessage(details)
                .setPositiveButton("CLOSE", null)
                .show();
    }
    private void addGap(LinearLayout l, int h) {
        View v = new View(this);
        l.addView(v, new LinearLayout.LayoutParams(1, dp(h)));
    }
    private int dp(int x) { return (int)(x * getResources().getDisplayMetrics().density + .5f); }
    private void setStatus(String s) { if (status != null) status.setText(s); }

    private void speakText() {
        String text = textInput.getText().toString().trim();
        if (text.isEmpty()) { textInput.setError("Pehle text likhein"); return; }
        if (preferences.getBoolean("cloud_tts_enabled", false)) {
            new android.app.AlertDialog.Builder(this)
                .setTitle("Use Online AI for this text?")
                .setMessage("This sends your text to Microsoft Azure Speech and uses your configured resource quota. Continue only if you created an F0 Free resource. VEXORA cannot detect paid billing tiers.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CONTINUE", (dialog, which) -> generateAzureSpeech(text))
                .show();
            return;
        }
        if (tts == null) { setStatus("Voice engine is still starting."); return; }
        float pitch = 0.65f + (pitchBar.getProgress()/100f)*0.9f;
        float rate = 0.65f + (speedBar.getProgress()/100f)*0.75f;
        tts.setPitch(pitch);
        tts.setSpeechRate(rate);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "vexora_tts");
        setStatus("Speaking offline. Voice quality depends on installed Android TTS voice.");
    }

    private void confirmClearCloudConfiguration() {
        boolean configured = !preferences.getString("azure_key_enc", "").isEmpty() ||
                !preferences.getString("azure_region", "").isEmpty();
        if (!configured) {
            setStatus("No saved Azure configuration was found.");
            return;
        }
        new android.app.AlertDialog.Builder(this)
            .setTitle("Disconnect Azure AI?")
            .setMessage("This removes the encrypted Azure key and region saved on this phone and switches VEXORA back to offline mode. It does not cancel or change anything in your Microsoft account.")
            .setNegativeButton("KEEP CONFIGURATION", null)
            .setPositiveButton("DISCONNECT & DELETE", (dialog, which) -> {
                boolean encryptionKeyDeleted = true;
                try {
                    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
                    store.load(null);
                    if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS);
                } catch (Exception e) {
                    encryptionKeyDeleted = false;
                }
                preferences.edit()
                    .remove("azure_key_enc")
                    .remove("azure_region")
                    .putBoolean("cloud_tts_enabled", false)
                    .apply();
                if (engineModeSpinner != null) engineModeSpinner.setSelection(0);
                setStatus(encryptionKeyDeleted
                    ? "Azure settings and local encryption key deleted. Offline mode is active."
                    : "Azure disconnected and saved settings cleared, but Android could not remove the local encryption key.");
            })
            .show();
    }

    private void showCloudSetupDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(18), dp(8), dp(18), 0);
        EditText region = new EditText(this);
        region.setSingleLine(true);
        region.setHint("Azure resource region, e.g. eastus");
        region.setText(preferences.getString("azure_region", ""));
        form.addView(region);
        EditText key = new EditText(this);
        key.setSingleLine(true);
        key.setHint("Azure Speech resource key (stored encrypted)");
        key.setInputType(129);
        form.addView(key);
        TextView warning = new TextView(this);
        warning.setText("IMPORTANT: Create/configure a Microsoft Azure Speech F0 (Free) resource only. VEXORA cannot verify your billing tier. Do not enter an S0/paid resource key. Cloud text is sent to Microsoft for speech generation.");
        warning.setTextColor(Color.DKGRAY);
        warning.setTextSize(12);
        form.addView(warning);
        new android.app.AlertDialog.Builder(this)
            .setTitle("Online AI • Azure Speech")
            .setView(form)
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE CONFIG", (dialog, which) -> {
                String regionValue = region.getText().toString().trim().toLowerCase(Locale.US);
                String keyValue = key.getText().toString().trim();
                if (!regionValue.matches("[a-z0-9-]{2,40}") || keyValue.length() < 16) {
                    setStatus("Enter a valid Azure region and resource key.");
                    return;
                }
                try {
                    String encrypted = encryptCloudKey(keyValue);
                    preferences.edit().putString("azure_region", regionValue)
                        .putString("azure_key_enc", encrypted).putBoolean("cloud_tts_enabled", true).apply();
                    if (engineModeSpinner != null) engineModeSpinner.setSelection(1);
                    setStatus("Azure settings saved. Cloud generation only starts when you press Generate.");
                } catch (Exception e) {
                    setStatus("Could not securely store the key: " + e.getMessage());
                }
            }).show();
    }

    private SecretKey getOrCreateCloudKey() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry)store.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    private String encryptCloudKey(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateCloudKey());
        byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        byte[] combined = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, combined, 0, iv.length);
        System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
        return Base64.encodeToString(combined, Base64.NO_WRAP);
    }

    private String decryptCloudKey(String encoded) throws Exception {
        byte[] combined = Base64.decode(encoded, Base64.NO_WRAP);
        byte[] iv = java.util.Arrays.copyOfRange(combined, 0, 12);
        byte[] encrypted = java.util.Arrays.copyOfRange(combined, 12, combined.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateCloudKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }

    private void generateAzureSpeech(String text) {
        if (cloudGenerationInProgress) {
            setStatus("An online speech request is already running. Please wait for it to finish.");
            return;
        }
        String region = preferences.getString("azure_region", "");
        String encryptedKey = preferences.getString("azure_key_enc", "");
        if (region.isEmpty() || encryptedKey.isEmpty()) {
            setStatus("Online AI is not configured. Open Configure Online AI first.");
            showCloudSetupDialog();
            return;
        }
        final int selectedSpeed = speedBar.getProgress();
        final int selectedPitch = pitchBar.getProgress();
        cloudGenerationInProgress = true;
        setStatus("Connecting to Azure AI Speech…");
        new Thread(() -> {
            File output = null;
            File partial = null;
            HttpURLConnection connection = null;
            try {
                String key = decryptCloudKey(encryptedKey);
                String escaped = escapeXml(text);
                int ratePercent = Math.round((0.65f + (selectedSpeed / 100f) * 0.75f) * 100f);
                float pitchSemitones = (selectedPitch - 50) / 10.0f;
                String pitchValue = String.format(Locale.US, "%+.1fst", pitchSemitones);
                String ssml = "<speak version='1.0' xml:lang='ur-PK'><voice name='ur-PK-UzmaNeural'>" +
                        "<prosody rate='" + ratePercent + "%' pitch='" + pitchValue + "'>" +
                        escaped + "</prosody></voice></speak>";
                URL url = new URL("https://" + region + ".tts.speech.microsoft.com/cognitiveservices/v1");
                connection = (HttpURLConnection)url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(45000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Ocp-Apim-Subscription-Key", key);
                connection.setRequestProperty("Content-Type", "application/ssml+xml");
                connection.setRequestProperty("X-Microsoft-OutputFormat", "audio-24khz-48kbitrate-mono-mp3");
                connection.setRequestProperty("User-Agent", "VEXORA-VOICE-STUDIO");
                byte[] body = ssml.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(body); }
                int code = connection.getResponseCode();
                if (code != 200) {
                    String error = readError(connection);
                    throw new IOException("Azure response " + code + ": " + error);
                }
                String responseType = connection.getContentType();
                if (responseType != null && !responseType.toLowerCase(Locale.US).startsWith("audio/"))
                    throw new IOException("Azure returned an unexpected file type: " + responseType);
                long declaredLength = connection.getContentLengthLong();
                if (declaredLength > MAX_CLOUD_AUDIO_BYTES)
                    throw new IOException("Generated audio is larger than the 25 MB safety limit.");
                File dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
                if (dir == null) throw new IOException("App audio folder unavailable");
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
                output = new File(dir, "VEXORA-AI-" + stamp + ".mp3");
                partial = new File(dir, output.getName() + ".part");
                try (InputStream in = connection.getInputStream();
                     FileOutputStream out = new FileOutputStream(partial, false)) {
                    byte[] buffer = new byte[8192];
                    int n;
                    long totalBytes = 0L;
                    while ((n = in.read(buffer)) != -1) {
                        totalBytes += n;
                        if (totalBytes > MAX_CLOUD_AUDIO_BYTES)
                            throw new IOException("Generated audio exceeded the 25 MB safety limit.");
                        out.write(buffer, 0, n);
                    }
                    out.flush();
                    out.getFD().sync();
                }
                if (partial.length() == 0L)
                    throw new IOException("Azure returned an empty audio file.");
                if (!partial.renameTo(output))
                    throw new IOException("Could not safely save the generated audio clip.");
                File ready = output;
                runOnUiThread(() -> {
                    wavFile = ready;
                    refreshClipLibrary();
                    playRecording(ready);
                    setStatus("Online Urdu Pakistan female voice generated. Audio saved locally.");
                });
            } catch (Exception e) {
                if (partial != null && partial.exists()) partial.delete();
                if (output != null && output.exists()) output.delete();
                runOnUiThread(() -> setStatus("Online AI failed: " + e.getMessage() + ". Offline mode is still available."));
            } finally {
                if (connection != null) connection.disconnect();
                cloudGenerationInProgress = false;
            }
        }, "VexoraAzureTTS").start();
    }

    private String readError(HttpURLConnection connection) {
        try (InputStream in = connection.getErrorStream()) {
            if (in == null) return "No error details";
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) { return "Could not read error response"; }
    }

    private String escapeXml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    private void startRecording() {
        if (recording) {
            setStatus("A recording session is already active.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (allowRecordWithoutNotificationForNextStart) {
                allowRecordWithoutNotificationForNextStart = false;
            } else {
                new android.app.AlertDialog.Builder(this)
                    .setTitle("Recording notification")
                    .setMessage("Allow notifications so Android can show recording status and STOP & SAVE. If you decline, Android may hide the notification.")
                    .setNegativeButton("CONTINUE WITHOUT", (dialog, which) -> {
                        allowRecordWithoutNotificationForNextStart = true;
                        startRecording();
                    })
                    .setPositiveButton("ALLOW NOTIFICATIONS", (dialog, which) -> {
                        pendingRecordAfterNotificationPrompt = true;
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
                    })
                    .setOnCancelListener(dialog -> setStatus("Recording was not started. Tap START RECORDING when ready."))
                    .show();
                return;
            }
        }
        Intent service = new Intent(this, RecordingForegroundService.class);
        service.setAction(RecordingForegroundService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service);
            else startService(service);
            recording = true;
            recordingPaused = false;
            if (recordButton != null) {
                recordButton.setText("STOP & SAVE RECORDING");
                recordButton.setEnabled(true);
            }
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("HOLD RECORDING");
                // Wait for the service's RECORDING broadcast before accepting HOLD.
                if (RecordingForegroundService.recordingActive) {
                    pauseRecordButton.setEnabled(true);
                } else {
                    pauseRecordButton.setEnabled(false);
                }
            }
            if (recordingElapsed != null) recordingElapsed.setText("00:00  •  STARTING");
            if (recordingMeter != null) recordingMeter.setRecordingState(true, false);
            setStatus("Starting the foreground recording engine…");
        } catch (RuntimeException error) {
            recording = false;
            setStatus("Background recording could not start: " +
                    (error.getMessage() == null ? "Android service restriction" : error.getMessage()));
        }
    }

    private void toggleRecordingPause() {
        if (!recording) return;
        String action;
        if (!recordingPaused) {
            recordingPaused = true;
            action = RecordingForegroundService.ACTION_PAUSE;
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("PAUSING…");
                pauseRecordButton.setEnabled(false);
            }
            setStatus("Pausing microphone safely…");
        } else {
            action = RecordingForegroundService.ACTION_RESUME;
            if (pauseRecordButton != null) {
                pauseRecordButton.setText("RESUMING…");
                pauseRecordButton.setEnabled(false);
            }
            setStatus("Resuming the same recording session…");
        }
        Intent command = new Intent(this, RecordingForegroundService.class);
        command.setAction(action);
        try { startService(command); }
        catch (RuntimeException error) { setStatus("Recording control failed: " + error.getMessage()); }
    }

    private void stopRecording() {
        if (!recording) return;
        if (recordButton != null) {
            recordButton.setText("SAVING RECORDING…");
            recordButton.setEnabled(false);
        }
        if (pauseRecordButton != null) {
            pauseRecordButton.setText("HOLD RECORDING");
            pauseRecordButton.setEnabled(false);
        }
        Intent command = new Intent(this, RecordingForegroundService.class);
        command.setAction(RecordingForegroundService.ACTION_STOP);
        try { startService(command); }
        catch (RuntimeException error) { setStatus("Could not stop recording cleanly: " + error.getMessage()); }
    }

    private String formatRecordingTime(long totalSeconds) {
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }


    @Override protected void onDestroy() {
        waveformExecutor.shutdownNow();
        if (recordingReceiver != null) { try { unregisterReceiver(recordingReceiver); } catch (Exception ignored) {} recordingReceiver = null; }
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
            try { tts.shutdown(); } catch (Exception ignored) {}
            tts = null;
        }
        if (playbackHandler != null && playbackUpdater != null)
            playbackHandler.removeCallbacks(playbackUpdater);
        playbackUpdater = null;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        super.onDestroy();
    }
    private void finishWav(File raw, File wav) throws IOException {
        long length = raw.length();
        if ((length & 1L) != 0) throw new IOException("Captured PCM data ended mid-sample");
        if (length > 0x7fffffffL - 36) throw new IOException("Recording is too large for standard WAV");
        try (RandomAccessFile out = new RandomAccessFile(wav, "rw");
             FileInputStream in = new FileInputStream(raw)) {
            out.setLength(0);
            out.writeBytes("RIFF"); writeInt(out, (int) length + 36);
            out.writeBytes("WAVE"); out.writeBytes("fmt ");
            writeInt(out, 16); writeShort(out, 1); writeShort(out, 1);
            writeInt(out, SAMPLE_RATE); writeInt(out, SAMPLE_RATE * 2);
            writeShort(out, 2); writeShort(out, 16);
            out.writeBytes("data"); writeInt(out, (int) length);
            byte[] copy = new byte[8192];
            int n;
            while ((n = in.read(copy)) != -1) out.write(copy, 0, n);
        }
        raw.delete();
    }
    private void writeInt(RandomAccessFile o, int v) throws IOException {
        o.write(v & 255); o.write((v >> 8) & 255); o.write((v >> 16) & 255); o.write((v >> 24) & 255);
    }
    private void writeShort(RandomAccessFile o, int v) throws IOException {
        o.write(v & 255); o.write((v >> 8) & 255);
    }
    private void exportRecording() { exportRecording(wavFile); }
    private void exportRecording(File selectedFile) {
        if (recording) { setStatus("Pehle recording stop karein."); return; }
        if (selectedFile == null || !selectedFile.exists()) { setStatus("Export ke liye pehle recording banayein."); return; }
        pendingExportFile = selectedFile;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(selectedFile.getName().toLowerCase(Locale.US).endsWith(".mp3") ? "audio/mpeg" : "audio/wav");
        intent.putExtra(Intent.EXTRA_TITLE, selectedFile.getName());
        startActivityForResult(intent, REQ_EXPORT);
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            try (InputStream in = new FileInputStream(pendingExportFile);
                 OutputStream out = getContentResolver().openOutputStream(data.getData(), "w")) {
                if (out == null) throw new IOException("Could not open destination");
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                out.flush();
                setStatus("Audio exported successfully.");
                pendingExportFile = null;
            } catch (Exception e) {
                setStatus("Export failed: " + e.getMessage());
            }
        } else if (requestCode == REQ_BATCH_EXPORT && resultCode == RESULT_OK &&
                data != null && data.getData() != null) {
            final android.net.Uri destination = data.getData();
            final List<File> batch = new ArrayList<>(pendingBatchExportFiles);
            pendingBatchExportFiles.clear();
            setStatus("Preparing ZIP archive…");
            new Thread(() -> {
                int added = 0;
                try (OutputStream rawOut = getContentResolver().openOutputStream(destination, "w")) {
                    if (rawOut == null) throw new IOException("Could not open ZIP destination");
                    try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(rawOut)) {
                        zip.setLevel(java.util.zip.Deflater.DEFAULT_COMPRESSION);
                        byte[] buffer = new byte[8192];
                        for (File file : batch) {
                            if (!file.exists() || !file.isFile() || !file.canRead()) continue;
                            zip.putNextEntry(new java.util.zip.ZipEntry(file.getName()));
                            try (InputStream in = new FileInputStream(file)) {
                                int n;
                                while ((n = in.read(buffer)) != -1) zip.write(buffer, 0, n);
                            } finally {
                                zip.closeEntry();
                            }
                            added++;
                        }
                        if (added == 0) throw new IOException("None of the selected clips are still available.");
                    }
                } catch (Exception e) {
                    try {
                        android.provider.DocumentsContract.deleteDocument(getContentResolver(), destination);
                    } catch (Exception ignored) {}
                    final String message = e.getMessage() == null ? "Unknown export error" : e.getMessage();
                    runOnUiThread(() -> setStatus("ZIP export failed. Your original clips and selection were kept. " + message));
                    return;
                }
                final int exported = added;
                runOnUiThread(() -> {
                    selectedClipPaths.clear();
                    setStatus(exported + " audio clips exported into one ZIP archive.");
                    refreshClipLibrary();
                });
            }, "VexoraBatchExport").start();
        } else if (requestCode == REQ_BATCH_EXPORT) {
            pendingBatchExportFiles.clear();
            setStatus("ZIP export cancelled. Your clips were not changed.");
        }
    }
    private void stopPlayback() {
        if (playbackHandler != null && playbackUpdater != null)
            playbackHandler.removeCallbacks(playbackUpdater);
        playbackUpdater = null;
        if (player != null) {
            try { if (player.isPlaying()) player.stop(); } catch (Exception ignored) {}
            try { player.reset(); player.release(); } catch (Exception ignored) {}
            player = null;
        }
        resetPlaybackDisplay();
        if (playbackToggleButton != null) {
            playbackToggleButton.setText("PAUSE PLAYBACK");
            playbackToggleButton.setEnabled(false);
        }
        setStatus("Playback stopped.");
    }

    private void togglePlaybackPause() {
        if (player == null) return;
        try {
            if (player.isPlaying()) {
                player.pause();
                if (playbackToggleButton != null) playbackToggleButton.setText("RESUME PLAYBACK");
                setStatus("Playback paused.");
            } else {
                player.start();
                if (playbackToggleButton != null) playbackToggleButton.setText("PAUSE PLAYBACK");
                startPlaybackProgressUpdates();
                setStatus("Playback resumed.");
            }
        } catch (Exception e) {
            setStatus("Playback control unavailable: " + e.getMessage());
        }
    }

    private void resetPlaybackDisplay() {
        if (playbackSeekBar != null) playbackSeekBar.setProgress(0);
        if (playbackTime != null) playbackTime.setText("00:00 / 00:00");
    }

    private String formatPlaybackTime(int millis) {
        int seconds = Math.max(0, millis / 1000);
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void updatePlaybackTime(int position, int duration) {
        if (playbackTime != null)
            playbackTime.setText(formatPlaybackTime(position) + " / " + formatPlaybackTime(duration));
    }

    private void startPlaybackProgressUpdates() {
        if (playbackHandler == null) playbackHandler = new Handler(Looper.getMainLooper());
        if (playbackUpdater != null) playbackHandler.removeCallbacks(playbackUpdater);
        playbackUpdater = new Runnable() {
            @Override public void run() {
                if (player == null) return;
                boolean playing = false;
                try {
                    playing = player.isPlaying();
                    if (playing) {
                        int duration = player.getDuration();
                        int position = player.getCurrentPosition();
                        if (!userSeekingPlayback && playbackSeekBar != null && duration > 0) {
                            int progress=(int)(position*1000L/duration);
                            playbackSeekBar.setProgress(progress);
                            if(playbackWaveform!=null)playbackWaveform.setProgress(progress/1000f);
                        }
                        updatePlaybackTime(position, duration);
                    }
                } catch (Exception ignored) {}
                if (playing && player != null) playbackHandler.postDelayed(this, 250L);
                else playbackUpdater = null;
            }
        };
        playbackHandler.post(playbackUpdater);
    }

    private void playRecording() { playRecording(wavFile); }
    private void playRecording(File selectedFile) {
        if (selectedFile == null || !selectedFile.exists()) {
            setStatus("Abhi koi recording nahi hai.");
            return;
        }
        try {
            wavFile = selectedFile;
            if (playbackHandler != null && playbackUpdater != null)
                playbackHandler.removeCallbacks(playbackUpdater);
            playbackUpdater = null;
            if (player != null) {
                try { player.stop(); } catch (Exception ignored) {}
                try { player.release(); } catch (Exception ignored) {}
                player = null;
            }
            resetPlaybackDisplay();
            player = new MediaPlayer();
            player.setDataSource(selectedFile.getAbsolutePath());
            player.setOnPreparedListener(mp -> {
                int duration = mp.getDuration();
                updatePlaybackTime(0, duration);
                mp.start();
                if (playbackToggleButton != null) {
                    playbackToggleButton.setText("PAUSE PLAYBACK");
                    playbackToggleButton.setEnabled(true);
                }
                startPlaybackProgressUpdates();
                setStatus("Playing: " + selectedFile.getName());
            });
            player.setOnCompletionListener(mp -> {
                if (playbackHandler != null && playbackUpdater != null)
                    playbackHandler.removeCallbacks(playbackUpdater);
                playbackUpdater = null;
                if (playbackSeekBar != null) playbackSeekBar.setProgress(1000);
                updatePlaybackTime(mp.getDuration(), mp.getDuration());
                if (playbackToggleButton != null) {
                    playbackToggleButton.setText("PAUSE PLAYBACK");
                    playbackToggleButton.setEnabled(false);
                }
                setStatus("Playback complete.");
            });
            player.setOnErrorListener((mp, what, extra) -> {
                if (playbackHandler != null && playbackUpdater != null)
                    playbackHandler.removeCallbacks(playbackUpdater);
                playbackUpdater = null;
                setStatus("Playback failed. Please try another clip.");
                return true;
            });
            player.prepareAsync();
            setStatus("Preparing playback…");
        } catch (Exception e) {
            if (player != null) {
                try { player.release(); } catch (Exception ignored) {}
                player = null;
            }
            setStatus("Playback error: " + e.getMessage());
        }
    }

    private void refreshClipLibrary() {
        if (clipsContainer == null) return;
        updateClipSelectionInfo();
        clipsContainer.removeAllViews();
        File dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        File[] clips = dir == null ? null : dir.listFiles((d, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".wav") || lower.endsWith(".mp3");
        });
        long clipBytes = 0L;
        int clipCount = clips == null ? 0 : clips.length;
        if (clips != null) {
            Set<String> existingPaths = new java.util.HashSet<>();
            for (File item : clips) {
                clipBytes += item.length();
                existingPaths.add(item.getAbsolutePath());
            }
            selectedClipPaths.retainAll(existingPaths);
            updateClipSelectionInfo();
        }
        long freeBytes = dir == null ? 0L : dir.getFreeSpace();
        if (clipStorageInfo != null) {
            clipStorageInfo.setText(clipCount + " CLIPS  •  " + readableSize(clipBytes) +
                    " USED  •  " + (dir == null ? "Storage unavailable" : readableSize(freeBytes) + " FREE"));
            clipStorageInfo.setTextColor(freeBytes > 0L && freeBytes < 100L * 1024L * 1024L
                    ? Color.rgb(235,166,112) : Color.rgb(190,177,194));
        }
        if (clips == null || clips.length == 0) {
            TextView empty = new TextView(this);
            empty.setText("No saved clips yet. Record your first voice clip.");
            empty.setTextColor(Color.GRAY);
            empty.setPadding(0, dp(12), 0, dp(12));
            clipsContainer.addView(empty);
            return;
        }
        java.util.Arrays.sort(clips, (a, b) -> {
            switch (clipSortMode) {
                case 1: return Long.compare(a.lastModified(), b.lastModified());
                case 2: return a.getName().compareToIgnoreCase(b.getName());
                case 3: return Long.compare(b.length(), a.length());
                default: return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        String query = clipSearchInput == null ? "" :
                clipSearchInput.getText().toString().trim().toLowerCase(Locale.US);
        List<File> visibleClips = new ArrayList<>();
        for (File item : clips) {
            if (query.isEmpty() || item.getName().toLowerCase(Locale.US).contains(query))
                visibleClips.add(item);
        }
        if (visibleClips.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(query.isEmpty() ? "No saved clips yet." : "No clips match your search.");
            empty.setTextColor(Color.GRAY);
            empty.setPadding(0, dp(12), 0, dp(12));
            clipsContainer.addView(empty);
            return;
        }
        if (wavFile == null || !wavFile.exists()) wavFile = clips[0];
        for (File clip : visibleClips) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(13), dp(14), dp(13));
            card.setBackground(roundedPanel(Color.rgb(31,29,40), Color.rgb(75,62,78), 16));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.topMargin = dp(8);
            clipsContainer.addView(card, cp);
            android.widget.CheckBox selectClip = new android.widget.CheckBox(this);
            selectClip.setText("SELECT FOR BATCH ACTION");
            selectClip.setTextSize(10);
            selectClip.setTextColor(Color.rgb(190,177,194));
            selectClip.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(220,177,204)));
            selectClip.setChecked(selectedClipPaths.contains(clip.getAbsolutePath()));
            selectClip.setOnCheckedChangeListener((button, checked) -> {
                if (checked) selectedClipPaths.add(clip.getAbsolutePath());
                else selectedClipPaths.remove(clip.getAbsolutePath());
                updateClipSelectionInfo();
            });
            card.addView(selectClip);
            TextView name = new TextView(this);
            String displayName = clip.getName().replaceFirst("(?i)\\.(wav|mp3)$", "");
            name.setText(displayName);
            name.setTextColor(Color.WHITE);
            name.setTextSize(13);
            name.setTypeface(null, 1);
            card.addView(name);
            TextView info = new TextView(this);
            info.setText(readableSize(clip.length()) + "  •  " + new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault()).format(new Date(clip.lastModified())));
            info.setTextColor(Color.LTGRAY);
            info.setTextSize(11);
            info.setPadding(0, dp(3), 0, dp(5));
            card.addView(info);
            TextView durationInfo = new TextView(this);
            durationInfo.setText("DURATION  •  reading metadata…");
            durationInfo.setTextColor(Color.rgb(174,160,176));
            durationInfo.setTextSize(10);
            card.addView(durationInfo);
            loadClipDuration(clip, durationInfo);
            if (clip.getName().toLowerCase(Locale.US).endsWith(".wav")) {
                WaveformPreview waveform = new WaveformPreview(this);
                LinearLayout.LayoutParams waveParams = new LinearLayout.LayoutParams(-1, dp(54));
                waveParams.topMargin = dp(5);
                waveParams.bottomMargin = dp(7);
                card.addView(waveform, waveParams);
                loadWaveform(clip, waveform);
            } else {
                TextView waveformNote = new TextView(this);
                waveformNote.setText("MP3 AUDIO  •  waveform preview unavailable");
                waveformNote.setTextColor(Color.rgb(174,160,176));
                waveformNote.setTextSize(9);
                waveformNote.setPadding(0, dp(4), 0, dp(9));
                card.addView(waveformNote);
            }
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            card.addView(actions);
            addSmallAction(actions, "PLAY", () -> playRecording(clip));
            addSmallAction(actions, "STOP", () -> stopPlayback());
            if (clip.getName().toLowerCase(Locale.US).endsWith(".wav")) {
                addSmallAction(actions, "TRIM", () -> showTrimDialog(clip));
                addSmallAction(actions, "EFFECT", () -> applyVoiceEffects(clip));
            }
            addSmallAction(actions, "EXPORT", () -> exportRecording(clip));
            addSmallAction(actions, "RENAME", () -> renameClip(clip));
            addSmallAction(actions, "DELETE", () -> deleteClip(clip));
        }
    }

    private void loadClipDuration(File source, TextView target) {
        target.setTag(source.getAbsolutePath());
        waveformExecutor.execute(() -> {
            long durationMs = -1L;
            try {
                if (source.getName().toLowerCase(Locale.US).endsWith(".wav")) {
                    try (RandomAccessFile input = new RandomAccessFile(source, "r")) {
                        if (input.length() >= 44L) {
                            input.seek(40L);
                            long dataBytes = Integer.toUnsignedLong(
                                    (input.read() & 255) | ((input.read() & 255) << 8) |
                                    ((input.read() & 255) << 16) | ((input.read() & 255) << 24));
                            if (dataBytes > 0L) durationMs = dataBytes * 1000L / (SAMPLE_RATE * 2L);
                        }
                    }
                } else {
                    android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
                    try {
                        retriever.setDataSource(source.getAbsolutePath());
                        String value = retriever.extractMetadata(
                                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                        if (value != null) durationMs = Long.parseLong(value);
                    } finally {
                        retriever.release();
                    }
                }
            } catch (Exception ignored) {}
            final long result = durationMs;
            target.post(() -> {
                if (!source.getAbsolutePath().equals(target.getTag())) return;
                target.setText(result >= 0L
                        ? "DURATION  •  " + formatDuration(result)
                        : "DURATION  •  unavailable");
            });
        });
    }

    private String formatDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return hours > 0L
                ? String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
                : String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    private void loadWaveform(File source, WaveformPreview target) {
        target.setTag(source.getAbsolutePath());
        waveformExecutor.execute(() -> {
            int[] peaks = new int[72];
            try (RandomAccessFile input = new RandomAccessFile(source, "r")) {
                if (input.length() < 46L) throw new IOException("WAV is too short");
                input.seek(44L);
                long dataLength = input.length() - 44L;
                long samples = dataLength / 2L;
                if (samples < 1L) throw new IOException("WAV has no samples");
                byte[] buffer = new byte[8192];
                int peakIndex = 0;
                long bucketSize = Math.max(1L, (samples + peaks.length - 1L) / peaks.length);
                long bucketRead = 0L;
                int bucketPeak = 0;
                int n;
                while ((n = input.read(buffer)) != -1) {
                    int usable = n & ~1;
                    for (int i = 0; i < usable; i += 2) {
                        int sample = (short) ((buffer[i] & 255) | (buffer[i + 1] << 8));
                        int magnitude = Math.abs(sample == Short.MIN_VALUE ? 32767 : sample);
                        if (magnitude > bucketPeak) bucketPeak = magnitude;
                        bucketRead++;
                        if (bucketRead >= bucketSize && peakIndex < peaks.length) {
                            peaks[peakIndex++] = bucketPeak;
                            bucketPeak = 0;
                            bucketRead = 0L;
                        }
                    }
                }
                if (peakIndex < peaks.length && bucketRead > 0L) peaks[peakIndex] = bucketPeak;
            } catch (Exception ignored) {
                return;
            }
            int max = 1;
            for (int peak : peaks) if (peak > max) max = peak;
            for (int i = 0; i < peaks.length; i++)
                peaks[i] = Math.max(3, (int) (peaks[i] * 100f / max));
            target.post(() -> {
                if (source.getAbsolutePath().equals(target.getTag())) target.setPeaks(peaks);
            });
        });
    }

    private class WaveformPreview extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int[] peaks;
        WaveformPreview(android.content.Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }
        void setPeaks(int[] values) {
            peaks = values;
            invalidate();
        }
        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float center = getHeight() / 2f;
            float gap = dp(3);
            int count = peaks == null ? 72 : peaks.length;
            float barWidth = Math.max(dp(1), (getWidth() - gap * (count - 1)) / count);
            paint.setColor(Color.rgb(104,82,105));
            canvas.drawRoundRect(0, center - dp(1), getWidth(), center + dp(1), dp(2), dp(2), paint);
            for (int i = 0; i < count; i++) {
                float strength = peaks == null ? 8f : peaks[i] / 100f * (getHeight() * .88f);
                if (peaks == null) strength = dp(5) + (i % 5) * dp(2);
                float half = Math.max(dp(2), strength / 2f);
                float left = i * (barWidth + gap);
                paint.setColor(peaks == null
                        ? Color.rgb(72,62,76)
                        : Color.rgb(220,177,204));
                canvas.drawRoundRect(left, center - half, left + barWidth, center + half,
                        dp(2), dp(2), paint);
            }
        }
    }

    private void showTrimDialog(File source) {
        if (recording) { setStatus("Stop recording before trimming clips."); return; }
        long dataBytes = Math.max(0L, source.length() - 44L);
        double duration = dataBytes / (SAMPLE_RATE * 2.0);
        if (duration <= 0.0) { setStatus("This WAV clip has no audio to trim."); return; }
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(18), dp(8), dp(18), 0);
        EditText startField = new EditText(this);
        startField.setSingleLine(true);
        startField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        startField.setHint("Start seconds (0)");
        startField.setText("0");
        fields.addView(startField);
        EditText endField = new EditText(this);
        endField.setSingleLine(true);
        endField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER |
                android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        endField.setHint("End seconds (" + String.format(Locale.US, "%.2f", duration) + ")");
        endField.setText(String.format(Locale.US, "%.2f", duration));
        fields.addView(endField);
        TextView rangeTitle = new TextView(this);
        rangeTitle.setText("QUICK RANGE SELECT");
        rangeTitle.setTextColor(Color.rgb(220,177,204));
        rangeTitle.setTextSize(11);
        rangeTitle.setPadding(0, dp(14), 0, dp(3));
        fields.addView(rangeTitle);
        TextView startPreview = new TextView(this);
        startPreview.setText("START  •  0.00 s");
        startPreview.setTextColor(Color.WHITE);
        startPreview.setTextSize(12);
        fields.addView(startPreview);
        SeekBar startSeek = new SeekBar(this);
        startSeek.setMax(1000);
        fields.addView(startSeek);
        TextView endPreview = new TextView(this);
        endPreview.setText("END  •  " + String.format(Locale.US, "%.2f s", duration));
        endPreview.setTextColor(Color.WHITE);
        endPreview.setTextSize(12);
        fields.addView(endPreview);
        SeekBar endSeek = new SeekBar(this);
        endSeek.setMax(1000);
        endSeek.setProgress(1000);
        fields.addView(endSeek);
        startSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                double seconds = duration * value / 1000.0;
                startPreview.setText("START  •  " + String.format(Locale.US, "%.2f s", seconds));
                if (fromUser) startField.setText(String.format(Locale.US, "%.2f", seconds));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        endSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                double seconds = duration * value / 1000.0;
                endPreview.setText("END  •  " + String.format(Locale.US, "%.2f s", seconds));
                if (fromUser) endField.setText(String.format(Locale.US, "%.2f", seconds));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        startField.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) try {
                double value = Double.parseDouble(startField.getText().toString());
                startSeek.setProgress((int)Math.max(0, Math.min(1000, value * 1000 / duration)));
            } catch (Exception ignored) {}
        });
        endField.setOnFocusChangeListener((view, hasFocus) -> {
            if (!hasFocus) try {
                double value = Double.parseDouble(endField.getText().toString());
                endSeek.setProgress((int)Math.max(0, Math.min(1000, value * 1000 / duration)));
            } catch (Exception ignored) {}
        });
        new android.app.AlertDialog.Builder(this)
                .setTitle("Trim audio clip")
                .setMessage("Original clip remains unchanged. Duration: " +
                        String.format(Locale.US, "%.2f seconds", duration))
                .setView(fields)
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("CREATE TRIMMED CLIP", (dialog, which) -> {
                    try {
                        double start = Double.parseDouble(startField.getText().toString().trim());
                        double end = Double.parseDouble(endField.getText().toString().trim());
                        if (start < 0 || end > duration || end <= start) {
                            setStatus("Choose a valid start and end within the clip duration.");
                            return;
                        }
                        trimWavClip(source, start, end);
                    } catch (Exception e) {
                        setStatus("Enter valid trim times in seconds.");
                    }
                }).show();
    }

    private void trimWavClip(File source, double startSeconds, double endSeconds) {
        setStatus("Trimming audio locally…");
        new Thread(() -> {
            File output = new File(source.getParentFile(),
                    source.getName().replaceFirst("(?i)\\.wav$", "") + "-TRIM-" +
                    new SimpleDateFormat("HHmmssSSS", Locale.US).format(new Date()) + ".wav");
            try (RandomAccessFile in = new RandomAccessFile(source, "r");
                 RandomAccessFile out = new RandomAccessFile(output, "rw")) {
                if (in.length() < 46L) throw new IOException("WAV file is incomplete.");
                byte[] header = new byte[44];
                in.readFully(header);
                int format = (header[20] & 255) | ((header[21] & 255) << 8);
                int channels = (header[22] & 255) | ((header[23] & 255) << 8);
                long sampleRate = (header[24] & 255L) | ((header[25] & 255L) << 8) |
                        ((header[26] & 255L) << 16) | ((header[27] & 255L) << 24);
                int bits = (header[34] & 255) | ((header[35] & 255) << 8);
                long dataSize = (header[40] & 255L) | ((header[41] & 255L) << 8) |
                        ((header[42] & 255L) << 16) | ((header[43] & 255L) << 24);
                if (header[0] != 'R' || header[1] != 'I' || header[2] != 'F' || header[3] != 'F' ||
                        header[8] != 'W' || header[9] != 'A' || header[10] != 'V' || header[11] != 'E' ||
                        format != 1 || channels != 1 || sampleRate != SAMPLE_RATE || bits != 16)
                    throw new IOException("Only VEXORA mono PCM16 WAV clips can be trimmed.");
                if (dataSize < 2L || dataSize > in.length() - 44L)
                    throw new IOException("WAV audio data is incomplete.");
                long startOffset = 44L + Math.round(startSeconds * SAMPLE_RATE) * 2L;
                long endOffset = 44L + Math.round(endSeconds * SAMPLE_RATE) * 2L;
                startOffset = Math.max(44L, Math.min(44L + dataSize, startOffset));
                endOffset = Math.max(startOffset, Math.min(44L + dataSize, endOffset));
                long bytes = endOffset - startOffset;
                bytes -= bytes % 2L;
                if (bytes < 2L || bytes > 0xffffffffL - 36L)
                    throw new IOException("Selected trim range is too small or too large.");
                out.setLength(0);
                out.writeBytes("RIFF"); writeInt(out, (int) bytes + 36);
                out.writeBytes("WAVE"); out.writeBytes("fmt ");
                writeInt(out, 16); writeShort(out, 1); writeShort(out, 1);
                writeInt(out, SAMPLE_RATE); writeInt(out, SAMPLE_RATE * 2);
                writeShort(out, 2); writeShort(out, 16);
                out.writeBytes("data"); writeInt(out, (int) bytes);
                in.seek(startOffset);
                byte[] buffer = new byte[8192];
                long remaining = bytes;
                while (remaining > 0L) {
                    int count = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                    if (count < 0) throw new EOFException("Source clip ended unexpectedly.");
                    out.write(buffer, 0, count);
                    remaining -= count;
                }
                out.getFD().sync();
            } catch (Exception e) {
                output.delete();
                runOnUiThread(() -> setStatus("Trim failed: " +
                        (e.getMessage() == null ? "Unknown error" : e.getMessage())));
                return;
            }
            runOnUiThread(() -> {
                setStatus("Trimmed clip saved. Original recording is unchanged.");
                refreshClipLibrary();
            });
        }, "VexoraAudioTrim").start();
    }

    // Processes the app's own 44-byte-header mono PCM16 WAV recordings.
    // Original clip is never modified; effects are written to a separate WAV.
    private void applyVoiceEffects(File source) {
        if (recording) { setStatus("Stop recording before applying effects."); return; }
        if (source == null || !source.exists()) { setStatus("Selected clip is unavailable."); return; }
        final int warmth = warmthBar.getProgress() - 50;
        final int brightness = brightnessBar.getProgress() - 50;
        setStatus("Applying offline voice tone effects…");
        new Thread(() -> {
            File output = new File(source.getParentFile(),
                    source.getName().replaceFirst("(?i)\\.wav$", "") + "-FX-" +
                    new SimpleDateFormat("HHmmss", Locale.US).format(new Date()) + ".wav");
            try {
                processPcmWav(source, output, warmth / 100.0, brightness / 100.0);
                runOnUiThread(() -> {
                    setStatus("Effects saved as a new clip. Original recording is unchanged.");
                    refreshClipLibrary();
                });
            } catch (Exception e) {
                if (output.exists()) output.delete();
                runOnUiThread(() -> setStatus("Effects failed: " + e.getMessage()));
            }
        }, "VexoraAudioEffects").start();
    }

    private void processPcmWav(File source, File target, double warmth, double brightness) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(source, "r");
             RandomAccessFile out = new RandomAccessFile(target, "rw")) {
            if (in.length() < 44) throw new IOException("Invalid or incomplete WAV file");
            byte[] header = new byte[44];
            in.readFully(header);
            if (header[0] != 'R' || header[1] != 'I' || header[2] != 'F' || header[3] != 'F' ||
                header[8] != 'W' || header[9] != 'A' || header[10] != 'V' || header[11] != 'E')
                throw new IOException("Unsupported WAV header");
            int format = (header[20] & 255) | ((header[21] & 255) << 8);
            int channels = (header[22] & 255) | ((header[23] & 255) << 8);
            int bits = (header[34] & 255) | ((header[35] & 255) << 8);
            if (format != 1 || channels != 1 || bits != 16)
                throw new IOException("Only mono PCM 16-bit WAV is supported");
            long dataSize = ((header[40] & 255L) | ((header[41] & 255L) << 8) |
                    ((header[42] & 255L) << 16) | ((header[43] & 255L) << 24));
            if (dataSize > in.length() - 44 || dataSize < 2)
                throw new IOException("WAV audio data is incomplete");
            out.setLength(0);
            out.write(header);
            double low = 0.0;
            // A gentle one-pole low-pass split; controls alter tonal balance, not identity.
            final double smoothing = 0.075;
            byte[] block = new byte[8192];
            long remaining = dataSize;
            while (remaining >= 2) {
                int count = (int)Math.min(block.length, remaining);
                count -= count % 2;
                in.readFully(block, 0, count);
                for (int i = 0; i < count; i += 2) {
                    int sample = (short)((block[i] & 255) | (block[i + 1] << 8));
                    double x = sample / 32768.0;
                    low += smoothing * (x - low);
                    double high = x - low;
                    double y = x + warmth * low * 1.35 + brightness * high * 1.65;
                    if (y > 1.0) y = 1.0;
                    if (y < -1.0) y = -1.0;
                    int result = (int)Math.round(y * 32767.0);
                    block[i] = (byte)(result & 255);
                    block[i + 1] = (byte)((result >> 8) & 255);
                }
                out.write(block, 0, count);
                remaining -= count;
            }
            if (remaining != 0) throw new IOException("Incomplete PCM sample");
            out.seek(4); writeInt(out, (int)(36 + dataSize));
            out.seek(40); writeInt(out, (int)dataSize);
        }
    }

    private void addSmallAction(LinearLayout row, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(9); b.setTextColor(Color.WHITE); b.setAllCaps(false);
        b.setMinWidth(0); b.setPadding(dp(3), 0, dp(3), 0);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(67,49,69)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(42), 1f);
        p.setMargins(dp(2), 0, dp(2), 0);
        row.addView(b, p);
        b.setOnClickListener(v -> action.run());
    }
    private String readableSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024f);
        return String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }
    private void updateClipSelectionInfo() {
        if (clipSelectionInfo == null) return;
        int count = selectedClipPaths.size();
        clipSelectionInfo.setText(count + (count == 1 ? " CLIP SELECTED" : " CLIPS SELECTED"));
    }

    private void selectVisibleClips() {
        File dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        File[] clips = dir == null ? null : dir.listFiles((d, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".wav") || lower.endsWith(".mp3");
        });
        String query = clipSearchInput == null ? "" :
                clipSearchInput.getText().toString().trim().toLowerCase(Locale.US);
        int added = 0;
        if (clips != null) {
            for (File clip : clips) {
                if (query.isEmpty() || clip.getName().toLowerCase(Locale.US).contains(query)) {
                    if (selectedClipPaths.add(clip.getAbsolutePath())) added++;
                }
            }
        }
        refreshClipLibrary();
        setStatus(added + " visible clips added to selection.");
    }

    private void exportSelectedClips() {
        List<File> selected = new ArrayList<>();
        for (String path : selectedClipPaths) {
            File file = new File(path);
            if (file.isFile() && file.exists()) selected.add(file);
        }
        if (selected.isEmpty()) {
            setStatus("Select one or more clips before exporting.");
            return;
        }
        if (recording) {
            setStatus("Stop recording before exporting clips.");
            return;
        }
        pendingBatchExportFiles = selected;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, "VEXORA-VOICE-CLIPS-" +
                new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".zip");
        startActivityForResult(intent, REQ_BATCH_EXPORT);
    }

    private void deleteSelectedClips() {
        List<File> selected = new ArrayList<>();
        for (String path : new ArrayList<>(selectedClipPaths)) {
            File file = new File(path);
            if (file.exists() && file.isFile()) selected.add(file);
            else selectedClipPaths.remove(path);
        }
        if (selected.isEmpty()) {
            setStatus("Select one or more clips first.");
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Delete " + selected.size() + " selected clips?")
                .setMessage("This permanently deletes the selected recordings from this phone. This action cannot be undone.")
                .setNegativeButton("CANCEL", null)
                .setPositiveButton("DELETE", (dialog, which) -> {
                    if (player != null && wavFile != null && selected.contains(wavFile)) stopPlayback();
                    int deleted = 0;
                    for (File file : selected) {
                        if (file.delete()) {
                            deleted++;
                            selectedClipPaths.remove(file.getAbsolutePath());
                            if (wavFile != null && wavFile.equals(file)) wavFile = null;
                        }
                    }
                    setStatus(deleted + " of " + selected.size() + " selected clips deleted.");
                    refreshClipLibrary();
                }).show();
    }

    private void renameClip(File clip) {
        EditText input = new EditText(this);
        input.setText(clip.getName().replaceFirst("(?i)\\.(wav|mp3)$", ""));
        input.setSingleLine(true);
        new android.app.AlertDialog.Builder(this).setTitle("Rename voice clip").setView(input)
            .setNegativeButton("CANCEL", null).setPositiveButton("SAVE", (dialog, which) -> {
                String name = input.getText().toString().trim().replaceAll("[^a-zA-Z0-9 _-]", "");
                if (name.isEmpty()) { setStatus("Clip name cannot be empty."); return; }
                String extension = clip.getName().toLowerCase(Locale.US).endsWith(".mp3") ? ".mp3" : ".wav";
                File target = new File(clip.getParentFile(), name + extension);
                if (target.exists()) { setStatus("A clip with this name already exists."); return; }
                if (player != null && wavFile != null && wavFile.equals(clip)) stopPlayback();
                if (clip.renameTo(target)) {
                    boolean wasSelected = selectedClipPaths.remove(clip.getAbsolutePath());
                    if (wasSelected) selectedClipPaths.add(target.getAbsolutePath());
                    if (wavFile != null && wavFile.equals(clip)) wavFile = target;
                    setStatus("Clip renamed."); refreshClipLibrary();
                } else setStatus("Could not rename this clip.");
            }).show();
    }
    private void deleteClip(File clip) {
        new android.app.AlertDialog.Builder(this).setTitle("Delete voice clip?")
            .setMessage("This permanently deletes " + clip.getName() + " from this phone.")
            .setNegativeButton("CANCEL", null).setPositiveButton("DELETE", (dialog, which) -> {
                if (player != null && wavFile != null && wavFile.equals(clip)) stopPlayback();
                if (clip.delete()) {
                    selectedClipPaths.remove(clip.getAbsolutePath());
                    if (wavFile != null && wavFile.equals(clip)) wavFile = null;
                    setStatus("Clip deleted."); refreshClipLibrary();
                } else setStatus("Could not delete this clip.");
            }).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) startRecording();
            else setStatus("Microphone permission is required for recording.");
            updatePermissionStatus();
        } else if (requestCode == REQ_NOTIFICATIONS) {
            boolean granted = grantResults.length > 0 &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (pendingRecordAfterNotificationPrompt) {
                pendingRecordAfterNotificationPrompt = false;
                allowRecordWithoutNotificationForNextStart = !granted;
                startRecording();
            }
            setStatus(granted
                    ? "Recording notification permission allowed."
                    : "Notifications denied. Recording can still work, but Android may hide its notification.");
            updatePermissionStatus();
        }
    }
}