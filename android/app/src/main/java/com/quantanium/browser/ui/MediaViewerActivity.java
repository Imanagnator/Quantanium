package com.quantanium.browser.ui;

import android.app.PictureInPictureParams;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.databinding.ActivityMediaBinding;

import java.io.IOException;
import java.util.Locale;

/**
 * Built-in media player: local video (surface + MediaController, PiP) and audio
 * (custom controls, seek bar, playback speed). Plays content URIs opened from downloads.
 */
public class MediaViewerActivity extends AppCompatActivity implements
        android.widget.MediaController.MediaPlayerControl {

    private ActivityMediaBinding b;
    private MediaPlayer player;
    private android.widget.MediaController controller;
    private boolean isVideo;
    private boolean prepared;
    private boolean userPaused;
    private float speed = 1f;
    private String title;
    private String uri;
    private String mime;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            ui.postDelayed(this, 500);
        }
    };

    private static final float[] SPEEDS = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.Theme_Quantanium_Dark);
        super.onCreate(savedInstanceState);
        b = ActivityMediaBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        Intent in = getIntent();
        uri = in.getStringExtra("uri");
        title = in.getStringExtra("title");
        mime = in.getStringExtra("mime");
        if (uri == null || uri.isEmpty()) {
            fail();
            return;
        }
        isVideo = mime != null && mime.startsWith("video/");

        b.mediaTitle.setText(title == null ? "" : title);
        b.audioTitle.setText(title == null ? "" : title);

        if (isVideo) {
            b.videoContainer.setVisibility(View.VISIBLE);
            b.audioContainer.setVisibility(View.GONE);
            b.speedBtn.setText("1x");
            b.speedBtn.setOnClickListener(v -> showSpeedDialog());
            b.pipBtn.setOnClickListener(v -> enterPip());
            setupVideo();
        } else {
            b.videoContainer.setVisibility(View.GONE);
            b.audioContainer.setVisibility(View.VISIBLE);
            b.speedBtn.setVisibility(View.GONE);
            setupAudio();
        }
    }

    private void fail() {
        Toast.makeText(this, R.string.media_error, Toast.LENGTH_SHORT).show();
        finish();
    }

    private void setupVideo() {
        player = new MediaPlayer();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build());
        controller = new android.widget.MediaController(this);
        controller.setMediaPlayer(this);
        controller.setAnchorView(b.videoSurface);
        b.videoSurface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                player.setDisplay(holder);
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) { }
        });
        try {
            player.setDataSource(this, UriCompat.parse(uri));
        } catch (Exception e) {
            fail();
            return;
        }
        player.setOnPreparedListener(mp -> {
            prepared = true;
            mp.setOnVideoSizeChangedListener((mp1, w, h) -> {
                if (w > 0 && h > 0) controller.setAnchorView(b.videoSurface);
            });
            mp.start();
            controller.show(0);
        });
        player.setOnErrorListener((mp, what, extra) -> {
            fail();
            return true;
        });
        player.setOnCompletionListener(mp -> finish());
        player.prepareAsync();
        b.videoSurface.setOnClickListener(v -> {
            if (controller != null) controller.show(3000);
        });
        acquireFocus();
    }

    private void setupAudio() {
        player = new MediaPlayer();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
        try {
            player.setDataSource(this, UriCompat.parse(uri));
        } catch (Exception e) {
            fail();
            return;
        }
        player.setOnPreparedListener(mp -> {
            prepared = true;
            b.durText.setText(fmt(mp.getDuration()));
            mp.start();
            b.audioPlay.setImageResource(R.drawable.ic_pause);
            ui.post(progressTick);
        });
        player.setOnErrorListener((mp, what, extra) -> {
            fail();
            return true;
        });
        player.setOnCompletionListener(mp -> {
            b.audioPlay.setImageResource(R.drawable.ic_play);
            b.seek.setValue(0);
        });
        player.prepareAsync();
        b.audioPlay.setOnClickListener(v -> togglePlay());
        b.seek.addOnChangeListener((slider, value, fromUser) -> {
            if (fromUser && player != null && prepared) {
                player.seekTo((int) (value / 1000f * player.getDuration()));
            }
        });
        b.audioSpeed.setText("1x");
        b.audioSpeed.setOnClickListener(v -> showSpeedDialog());
        acquireFocus();
    }

    private void togglePlay() {
        if (player == null || !prepared) return;
        if (player.isPlaying()) {
            player.pause();
            b.audioPlay.setImageResource(R.drawable.ic_play);
            userPaused = true;
        } else {
            player.start();
            b.audioPlay.setImageResource(R.drawable.ic_pause);
            userPaused = false;
        }
    }

    private void showSpeedDialog() {
        if (player == null) return;
        String[] labels = new String[SPEEDS.length];
        int sel = 0;
        for (int i = 0; i < SPEEDS.length; i++) {
            labels[i] = SPEEDS[i] == (int) SPEEDS[i]
                    ? (int) SPEEDS[i] + "x" : SPEEDS[i] + "x";
            if (SPEEDS[i] == speed) sel = i;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.speed)
                .setSingleChoiceItems(labels, sel, (d, which) -> {
                    speed = SPEEDS[which];
                    applySpeed();
                    (isVideo ? b.speedBtn : b.audioSpeed)
                            .setText(SPEEDS[which] == (int) SPEEDS[which]
                                    ? (int) SPEEDS[which] + "x" : SPEEDS[which] + "x");
                    d.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applySpeed() {
        if (player != null && prepared) {
            try {
                player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
            } catch (Exception ignored) { }
        }
    }

    private void updateProgress() {
        if (!prepared || player == null || isVideo) return;
        int dur = player.getDuration();
        int pos = player.getCurrentPosition();
        if (dur > 0) {
            b.seek.setValue(Math.min(1000f, pos * 1000f / dur));
        }
        b.posText.setText(fmt(pos));
    }

    private String fmt(int ms) {
        int s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void acquireFocus() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) {
            am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
    }

    private void releaseFocus() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (am != null) am.abandonAudioFocus(null);
    }

    private void enterPip() {
        if (!isVideo || !App.isAtLeast(26)) return;
        try {
            PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9))
                    .build();
            enterPictureInPictureMode(params);
        } catch (Exception ignored) { }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (isVideo && player != null && prepared && player.isPlaying() && App.isAtLeast(26)) {
            enterPip();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (!isInPictureInPictureMode() && player != null && prepared && player.isPlaying()) {
            player.pause();
            if (!isVideo) b.audioPlay.setImageResource(R.drawable.ic_play);
            userPaused = true;
        }
        ui.removeCallbacks(progressTick);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (prepared && !userPaused && player != null && !player.isPlaying()) {
            player.start();
            if (!isVideo) b.audioPlay.setImageResource(R.drawable.ic_pause);
        }
        if (!isVideo) ui.post(progressTick);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(progressTick);
        releaseFocus();
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    // ---- MediaController.MediaPlayerControl (video) ----

    @Override
    public void start() {
        if (player != null) player.start();
    }

    @Override
    public void pause() {
        if (player != null) player.pause();
    }

    @Override
    public int getDuration() {
        return player != null && prepared ? player.getDuration() : 0;
    }

    @Override
    public int getCurrentPosition() {
        return player != null && prepared ? player.getCurrentPosition() : 0;
    }

    @Override
    public void seekTo(int pos) {
        if (player != null && prepared) player.seekTo(pos);
    }

    @Override
    public boolean isPlaying() {
        return player != null && prepared && player.isPlaying();
    }

    @Override
    public int getBufferPercentage() {
        return 100;
    }

    @Override
    public boolean canPause() {
        return true;
    }

    @Override
    public boolean canSeekBackward() {
        return true;
    }

    @Override
    public boolean canSeekForward() {
        return true;
    }

    @Override
    public int getAudioSessionId() {
        return player != null ? player.getAudioSessionId() : 0;
    }

    /** URI parsing kept in one spot for clarity. */
    private static final class UriCompat {
        static android.net.Uri parse(String s) {
            return android.net.Uri.parse(s);
        }
    }
}
