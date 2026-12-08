package lk.vezel.console;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.util.Log;

import java.io.IOException;

/** Plays one bundled cue at a time without owning a media session. */
final class DriveAudio {
    enum Cue {
        WARNING("speed-warning.mp3", AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, AudioAttributes.CONTENT_TYPE_SPEECH, .84f),
        STARTUP("startup-announcement.wav", AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SPEECH, .86f),
        WELCOME("welcome.wav", AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC, .80f),
        GOODBYE("goodbye.wav", AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_MUSIC, .80f);

        final String asset;
        final AudioAttributes attributes;
        final float gain;
        Cue(String asset, int usage, int kind, float gain) {
            this.asset = "audio/" + asset;
            attributes = new AudioAttributes.Builder().setUsage(usage).setContentType(kind).build();
            this.gain = gain;
        }
    }

    private final Context context;
    private final AudioManager audio;
    private MediaPlayer player;
    private AudioFocusRequest request;
    private boolean legacyFocus;
    private Cue playing;
    private Runnable ended;
    private final AudioManager.OnAudioFocusChangeListener focus = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) stop();
    };

    DriveAudio(Context context) {
        this.context = context;
        audio = context.getSystemService(AudioManager.class);
    }

    void setStartupVolume() {
        if (audio == null) return;
        try {
            if (audio.isVolumeFixed()) return;
            int min = Build.VERSION.SDK_INT >= 28 ? audio.getStreamMinVolume(AudioManager.STREAM_MUSIC) : 0;
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, StartupSequence.volumeIndex(min, max), 0);
        } catch (RuntimeException unavailable) {
            Log.w("VezelAudio", "Android media volume could not be set at startup", unavailable);
        }
    }

    void play(Cue cue) { play(cue, null); }

    /** onEnded also runs on focus denial, playback failure or an explicit stop. */
    void play(Cue cue, Runnable onEnded) {
        stop();
        ended = onEnded;
        if (audio == null) { stop(); return; }
        try (AssetFileDescriptor cueFile = context.getAssets().openFd(cue.asset)) {
            MediaPlayer next = new MediaPlayer();
            player = next;
            playing = cue;
            next.setAudioAttributes(cue.attributes);
            next.setDataSource(cueFile.getFileDescriptor(), cueFile.getStartOffset(), cueFile.getLength());
            next.setVolume(cue.gain, cue.gain);
            next.setOnCompletionListener(p -> { if (p == player) stop(); });
            next.setOnErrorListener((p, what, extra) -> {
                if (p == player) {
                    if (cue == Cue.STARTUP) Log.w("VezelAudio", "Startup announcement playback error " + what + ":" + extra);
                    stop();
                }
                return true;
            });
            next.setOnPreparedListener(p -> {
                if (p != player) return;
                try {
                    if (takeFocus(cue)) {
                        p.start();
                        if (cue == Cue.STARTUP) Log.i("VezelAudio", "Playing startup announcement");
                    } else {
                        if (cue == Cue.STARTUP) Log.w("VezelAudio", "Android audio focus denied for startup announcement");
                        stop();
                    }
                } catch (RuntimeException unavailable) { playbackFailed(cue, unavailable); }
            });
            next.prepareAsync();
        } catch (IOException | RuntimeException unavailable) { playbackFailed(cue, unavailable); }
    }

    private void playbackFailed(Cue cue, Exception failure) {
        if (cue == Cue.STARTUP) Log.w("VezelAudio", "Could not play the startup announcement", failure);
        stop();
    }

    void stopStartup() { if (playing == Cue.STARTUP) stop(); }
    void stopWarning() { if (playing == Cue.WARNING) stop(); }
    void stopGreeting() { if (playing != Cue.WARNING) stop(); }

    boolean musicActive() {
        try { return audio != null && audio.isMusicActive(); }
        catch (RuntimeException unavailable) { return true; } // Never take focus on an unknown route.
    }

    @SuppressWarnings("deprecation")
    private boolean takeFocus(Cue cue) {
        if (Build.VERSION.SDK_INT >= 26) {
            request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(cue.attributes).setOnAudioFocusChangeListener(focus).build();
            if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return true;
            request = null;
            return false;
        }
        legacyFocus = audio.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        return legacyFocus;
    }

    @SuppressWarnings("deprecation")
    void stop() {
        if (player != null) {
            MediaPlayer last = player;
            player = null;
            try { last.release(); } catch (RuntimeException ignored) { /* The audio backend may have shut down. */ }
        }
        playing = null;
        try {
            if (Build.VERSION.SDK_INT >= 26 && request != null) audio.abandonAudioFocusRequest(request);
            else if (legacyFocus) audio.abandonAudioFocus(focus);
        } catch (RuntimeException ignored) { /* Some head units do not implement Android audio focus. */ }
        request = null;
        legacyFocus = false;
        Runnable after = ended;
        ended = null;
        if (after != null) after.run();
    }
}
