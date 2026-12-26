package com.kbsoftware.vexoravoicestudio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.IBinder;
import android.os.StatFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class RecordingForegroundService extends Service {
    public static final String ACTION_START = "com.kbsoftware.vexoravoicestudio.START_RECORDING";
    public static final String ACTION_PAUSE = "com.kbsoftware.vexoravoicestudio.PAUSE_RECORDING";
    public static final String ACTION_RESUME = "com.kbsoftware.vexoravoicestudio.RESUME_RECORDING";
    public static final String ACTION_STOP = "com.kbsoftware.vexoravoicestudio.STOP_RECORDING";
    public static final String ACTION_UPDATE = "com.kbsoftware.vexoravoicestudio.RECORDING_UPDATE";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_SECONDS = "seconds";
    public static final String EXTRA_LEVEL = "level";
    public static final String EXTRA_PATH = "path";

    public static volatile boolean isActive = false;
    public static volatile boolean recordingActive = false;
    public static volatile boolean paused = false;
    public static volatile boolean stopping = false;
    public static volatile long elapsedSeconds = 0L;
    private static final String CHANNEL_ID = "vexora_recording";
    private static final int NOTIFICATION_ID = 4107;
    private static final int SAMPLE_RATE = 44100;
    private static final int CHANNEL = AudioFormat.CHANNEL_IN_MONO;
    private static final int ENCODING = AudioFormat.ENCODING_PCM_16BIT;
    private static final long MIN_START_STORAGE_BYTES = 20L * 1024L * 1024L;
    private static final long MIN_CONTINUE_STORAGE_BYTES = 10L * 1024L * 1024L;

    private volatile boolean stopRequested;
    private volatile boolean pauseRequested;
    private volatile boolean pauseApplied;
    private final Object pauseLock = new Object();
    private Thread captureThread;
    private AudioRecord activeRecorder;
    private File rawFile;
    private File wavFile;

    @Override public void onCreate() {
        super.onCreate();
        isActive = true;
        createNotificationChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            requestStop();
            updateNotification("Finishing and saving your recording…");
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action)) {
            if (recordingActive && !stopping) {
                pauseRequested = true;
                broadcast("PAUSING", "Pausing microphone safely…", 0, null);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            if (recordingActive && !stopping && pauseApplied) {
                pauseRequested = false;
                pauseApplied = false;
                paused = false;
                synchronized (pauseLock) { pauseLock.notifyAll(); }
                broadcast("RESUMING", "Resuming the same recording session…", 0, null);
            }
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(action)) {
            if (captureThread != null && captureThread.isAlive()) {
                broadcast("ERROR", "A recording session is already active.", 0, null);
                return START_NOT_STICKY;
            }
            stopRequested = false;
            stopping = false;
            elapsedSeconds = 0L;
            pauseRequested = false;
            pauseApplied = false;
            paused = false;
            try {
                startAsForeground();
                startCapture();
            } catch (RuntimeException startError) {
                recordingActive = false;
                stopping = false;
                paused = false;
                stopForegroundCompat();
                broadcast("ERROR", "Android could not start microphone recording: " +
                        (startError.getMessage() == null ? "permission or foreground-service restriction" :
                                startError.getMessage()), 0, null);
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        return START_NOT_STICKY;
    }

    private void startAsForeground() {
        Notification notification = buildNotification("Preparing microphone…");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private long availableStorageBytes(File directory) throws IOException {
        if (directory == null || !directory.isDirectory())
            throw new IOException("Phone storage is unavailable.");
        try {
            return new StatFs(directory.getAbsolutePath()).getAvailableBytes();
        } catch (RuntimeException error) {
            throw new IOException("Could not check available phone storage.", error);
        }
    }

    private void startCapture() {
        captureThread = new Thread(() -> {
            AudioRecord recorder = null;
            boolean started = false;
            try {
                File directory = getExternalFilesDir(android.os.Environment.DIRECTORY_MUSIC);
                if (directory == null || (!directory.exists() && !directory.mkdirs()))
                    throw new IOException("Phone storage is unavailable.");
                if (availableStorageBytes(directory) < MIN_START_STORAGE_BYTES)
                    throw new IOException("Not enough free storage. At least 20 MB is needed to start recording.");
                int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING);
                if (min <= 0) throw new IOException("Microphone audio format is unsupported.");
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
                wavFile = new File(directory, "VEXORA-" + stamp + ".wav");
                rawFile = new File(directory, "VEXORA-" + stamp + ".tmp");
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                        CHANNEL, ENCODING, Math.max(min * 2, SAMPLE_RATE / 5));
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED)
                    throw new IOException("Microphone unavailable or busy.");
                activeRecorder = recorder;
                recorder.startRecording();
                if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                    throw new IOException("Android did not start microphone capture.");
                started = true;
                recordingActive = true;
                broadcast("RECORDING", "Recording… use HOLD to pause without ending this clip.", 0, null);
                updateNotification("Recording is active in the background.");
                byte[] buffer = new byte[Math.max(min, 4096)];
                long lastMeterUpdate = 0L;
                long lastDiskSync = System.nanoTime();
                long lastStorageCheck = lastDiskSync;
                try (FileOutputStream rawOut = new FileOutputStream(rawFile, false)) {
                    while (!stopRequested) {
                        if (pauseRequested) {
                            // A held clip is a natural checkpoint: flush every captured sample to storage.
                            rawOut.flush();
                            rawOut.getFD().sync();
                            if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING)
                                recorder.stop();
                            pauseApplied = true;
                            paused = true;
                            broadcast("PAUSED", "Recording held. Resume to continue this same clip.",
                                    rawFile.length() / (SAMPLE_RATE * 2L), null);
                            updateNotification("Recording is on hold.");
                            synchronized (pauseLock) {
                                while (!stopRequested && pauseRequested) pauseLock.wait(250L);
                            }
                            if (stopRequested) break;
                            if (availableStorageBytes(directory) < MIN_CONTINUE_STORAGE_BYTES)
                                throw new IOException("Phone storage is almost full. Recording stopped to protect the captured audio.");
                            recorder.startRecording();
                            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                                throw new IOException("Microphone could not resume.");
                            pauseApplied = false;
                            paused = false;
                            broadcast("RECORDING", "Recording resumed in the same session.",
                                    rawFile.length() / (SAMPLE_RATE * 2L), null);
                            updateNotification("Recording is active in the background.");
                            continue;
                        }
                        int count = recorder.read(buffer, 0, buffer.length, AudioRecord.READ_NON_BLOCKING);
                        if (count > 0) {
                            rawOut.write(buffer, 0, count);
                            elapsedSeconds = rawFile.length() / (SAMPLE_RATE * 2L);
                            long now = System.nanoTime();
                            // Periodic durable checkpoints limit data loss if Android kills the process.
                            if (now - lastStorageCheck >= 5_000_000_000L) {
                                lastStorageCheck = now;
                                if (availableStorageBytes(directory) < MIN_CONTINUE_STORAGE_BYTES)
                                    throw new IOException("Phone storage is almost full. Recording stopped to protect the captured audio.");
                            }
                            if (now - lastDiskSync >= 5_000_000_000L) {
                                rawOut.flush();
                                rawOut.getFD().sync();
                                lastDiskSync = now;
                            }
                            if (now - lastMeterUpdate >= 180_000_000L) {
                                lastMeterUpdate = now;
                                int samples = count / 2;
                                double sum = 0.0;
                                for (int i = 0; i < samples; i++) {
                                    int lo = buffer[i * 2] & 255;
                                    int hi = buffer[i * 2 + 1];
                                    double sample = (short)((hi << 8) | lo) / 32768.0;
                                    sum += sample * sample;
                                }
                                int level = samples == 0 ? 0 :
                                        Math.min(100, (int)(Math.sqrt(sum / samples) * 240.0));
                                broadcast("METER", null,
                                        rawFile.length() / (SAMPLE_RATE * 2L), level);
                            }
                        } else if (count == 0) {
                            try { Thread.sleep(8L); }
                            catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IOException("Recording worker was interrupted.");
                            }
                        } else if (count == AudioRecord.ERROR_DEAD_OBJECT) {
                            throw new IOException("Microphone was interrupted by Android.");
                        } else {
                            throw new IOException("Microphone read failed: " + count);
                        }
                    }
                    rawOut.flush();
                    rawOut.getFD().sync();
                }
                if (rawFile.length() < 2L) throw new IOException("No audio was captured.");
                finishWav(rawFile, wavFile);
                broadcast("SAVED", "Recording saved locally. Original audio is unchanged.",
                        Math.max(0L, (wavFile.length() - 44L) / (SAMPLE_RATE * 2L)),
                        wavFile.getAbsolutePath());
            } catch (Exception error) {
                boolean recovered = false;
                try {
                    if (rawFile != null && rawFile.exists() && rawFile.length() >= 2L) {
                        File recoveredFile = new File(rawFile.getParentFile(),
                                rawFile.getName().replaceFirst("(?i)\\.tmp$", "-RECOVERED.wav"));
                        finishWav(rawFile, recoveredFile);
                        recovered = recoveredFile.exists() && recoveredFile.length() > 44L;
                        if (recovered) broadcast("SAVED",
                                "Recording stopped safely. Captured audio was recovered. " + error.getMessage(),
                                Math.max(0L, (recoveredFile.length() - 44L) / (SAMPLE_RATE * 2L)),
                                recoveredFile.getAbsolutePath());
                    }
                } catch (Exception ignored) { }
                if (!recovered) {
                    broadcast("ERROR", "Recording error: " +
                            (error.getMessage() == null ? "Unknown microphone error." : error.getMessage()),
                            0, null);
                }
            } finally {
                recordingActive = false;
                stopping = false;
                pauseRequested = false;
                pauseApplied = false;
                paused = false;
                synchronized (pauseLock) { pauseLock.notifyAll(); }
                activeRecorder = null;
                if (recorder != null) {
                    if (started) try { recorder.stop(); } catch (Exception ignored) { }
                    try { recorder.release(); } catch (Exception ignored) { }
                }
                stopForegroundCompat();
                stopSelf();
            }
        }, "VexoraServiceRecorder");
        captureThread.start();
    }

    private void requestStop() {
        stopRequested = true;
        stopping = true;
        pauseRequested = false;
        synchronized (pauseLock) { pauseLock.notifyAll(); }
        broadcast("STOPPING", "Stopping microphone and saving your clip…", 0, null);
    }

    private void broadcast(String state, String message, long seconds, Object levelOrPath) {
        Intent update = new Intent(ACTION_UPDATE);
        update.setPackage(getPackageName());
        update.putExtra(EXTRA_STATE, state);
        if (message != null) update.putExtra(EXTRA_MESSAGE, message);
        update.putExtra(EXTRA_SECONDS, seconds);
        if (levelOrPath instanceof Integer) update.putExtra(EXTRA_LEVEL, (Integer) levelOrPath);
        if (levelOrPath instanceof String) update.putExtra(EXTRA_PATH, (String) levelOrPath);
        sendBroadcast(update);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "VEXORA recording", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows when VEXORA is recording audio.");
            channel.setSound(null, null);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String message) {
        Intent stopIntent = new Intent(this, RecordingForegroundService.class);
        stopIntent.setAction(ACTION_STOP);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent stopPending = PendingIntent.getService(this, 4108, stopIntent, pendingFlags);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(this, 4109, openIntent, pendingFlags);
        Intent holdIntent = new Intent(this, RecordingForegroundService.class);
        holdIntent.setAction(paused ? ACTION_RESUME : ACTION_PAUSE);
        PendingIntent holdPending = PendingIntent.getService(this, 4110, holdIntent, pendingFlags);
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("VEXORA VOICE STUDIO")
                .setContentText(message)
                .setContentIntent(openPending)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (recordingActive && !stopping) {
            builder.addAction(paused ? android.R.drawable.ic_media_play :
                    android.R.drawable.ic_media_pause,
                    paused ? "RESUME" : "HOLD", holdPending);
        }
        builder.addAction(android.R.drawable.ic_menu_save, "STOP & SAVE", stopPending);
        return builder.build();
    }

    private void updateNotification(String message) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(message));
    }

    private void finishWav(File raw, File wav) throws IOException {
        long length = raw.length() & ~1L;
        if (length < 2L) throw new IOException("No audio data was captured.");
        if (length > 0x7fffffffL - 36) throw new IOException("Recording is too large for standard WAV.");

        // Build beside the destination, then publish only a fully written and verified WAV.
        // If the phone loses power during finalization, the original PCM .tmp remains recoverable.
        File partial = new File(wav.getParentFile(), wav.getName() + ".part");
        try {
            try (RandomAccessFile out = new RandomAccessFile(partial, "rw");
                 FileInputStream in = new FileInputStream(raw)) {
                out.setLength(0);
                out.writeBytes("RIFF"); writeInt(out, (int) length + 36);
                out.writeBytes("WAVE"); out.writeBytes("fmt ");
                writeInt(out, 16); writeShort(out, 1); writeShort(out, 1);
                writeInt(out, SAMPLE_RATE); writeInt(out, SAMPLE_RATE * 2);
                writeShort(out, 2); writeShort(out, 16);
                out.writeBytes("data"); writeInt(out, (int) length);
                byte[] buffer = new byte[8192];
                long remaining = length;
                while (remaining > 0L) {
                    int count = in.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                    if (count < 0) throw new IOException("Temporary recording ended unexpectedly.");
                    out.write(buffer, 0, count);
                    remaining -= count;
                }
                out.getFD().sync();
            }

            if (partial.length() != length + 44L)
                throw new IOException("Final WAV size verification failed.");
            try (RandomAccessFile verify = new RandomAccessFile(partial, "r")) {
                byte[] signature = new byte[12];
                verify.readFully(signature);
                if (signature[0] != 'R' || signature[1] != 'I' ||
                        signature[2] != 'F' || signature[3] != 'F' ||
                        signature[8] != 'W' || signature[9] != 'A' ||
                        signature[10] != 'V' || signature[11] != 'E')
                    throw new IOException("Final WAV header verification failed.");
            }
            if (wav.exists() && !wav.delete())
                throw new IOException("Could not replace an earlier incomplete WAV.");
            if (!partial.renameTo(wav))
                throw new IOException("Could not safely publish the completed WAV file.");
        } catch (IOException error) {
            if (partial.exists()) partial.delete();
            throw error;
        }
        if (!raw.delete()) raw.deleteOnExit();
    }

    private void writeInt(RandomAccessFile out, int value) throws IOException {
        out.write(value & 255); out.write((value >> 8) & 255);
        out.write((value >> 16) & 255); out.write((value >> 24) & 255);
    }
    private void writeShort(RandomAccessFile out, int value) throws IOException {
        out.write(value & 255); out.write((value >> 8) & 255);
    }

    private void stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        isActive = false;
        if (recordingActive) requestStop();
        stopForegroundCompat();
        super.onDestroy();
    }
}
