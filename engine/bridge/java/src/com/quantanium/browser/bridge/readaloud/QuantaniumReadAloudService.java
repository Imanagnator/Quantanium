// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.IBinder;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * Foreground media-playback service that keeps Read Aloud alive while the
 * browser is in the background and exposes the media notification (previous /
 * play-pause / next / stop) plus a platform {@link MediaSession} so the user's
 * playback controls, wired headset buttons and the notification all drive the
 * same {@link QuantaniumReadAloudSession}.
 *
 * <p>Only platform APIs are used — no androidx.media dependency is added.
 */
@NullMarked
public final class QuantaniumReadAloudService extends Service {
  private static final String CHANNEL_ID = "quantanium_read_aloud";
  private static final int NOTIFICATION_ID = 0x5171;

  static final String ACTION_TOGGLE = "com.quantanium.browser.readaloud.TOGGLE";
  static final String ACTION_STOP = "com.quantanium.browser.readaloud.STOP";
  static final String ACTION_NEXT = "com.quantanium.browser.readaloud.NEXT";
  static final String ACTION_PREVIOUS = "com.quantanium.browser.readaloud.PREVIOUS";

  private @Nullable MediaSession mMediaSession;
  private @Nullable AudioFocusRequest mAudioFocusRequest;
  private @Nullable Runnable mListener;
  private boolean mForegroundStarted;

  /** Starts the service so playback can continue in the background. */
  static void start(Context context) {
    Intent intent = new Intent(context, QuantaniumReadAloudService.class);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.startForegroundService(intent);
    } else {
      context.startService(intent);
    }
  }

  /** Stops the service when playback ends. */
  static void stop(Context context) {
    context.stopService(new Intent(context, QuantaniumReadAloudService.class));
  }

  @Override
  public void onCreate() {
    super.onCreate();
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    MediaSession mediaSession = new MediaSession(this, "QuantaniumReadAloud");
    mediaSession.setCallback(
        new MediaSession.Callback() {
          @Override
          public void onPlay() {
            session.resume();
          }

          @Override
          public void onPause() {
            session.pause();
          }

          @Override
          public void onSkipToNext() {
            session.skipForward();
          }

          @Override
          public void onSkipToPrevious() {
            session.skipBackward();
          }

          @Override
          public void onStop() {
            session.stop();
          }
        });
    mediaSession.setActive(true);
    mMediaSession = mediaSession;
    requestAudioFocus();
    updatePlaybackState();
    Runnable listener = this::onSessionChanged;
    mListener = listener;
    session.addListener(listener);
  }

  @Override
  public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    becomeForeground();
    if (intent != null && intent.getAction() != null) {
      switch (intent.getAction()) {
        case ACTION_TOGGLE -> session.toggle();
        case ACTION_STOP -> session.stop();
        case ACTION_NEXT -> session.skipForward();
        case ACTION_PREVIOUS -> session.skipBackward();
        default -> {}
      }
    }
    updatePlaybackState();
    if (session.getState() == QuantaniumReadAloudSession.State.IDLE) {
      stopForegroundCompat();
      stopSelf();
    }
    return START_NOT_STICKY;
  }

  @Override
  public void onDestroy() {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    Runnable listener = mListener;
    if (listener != null) {
      session.removeListener(listener);
      mListener = null;
    }
    abandonAudioFocus();
    if (mMediaSession != null) {
      mMediaSession.setActive(false);
      mMediaSession.release();
      mMediaSession = null;
    }
    super.onDestroy();
  }

  @Override
  public @Nullable IBinder onBind(@Nullable Intent intent) {
    return null;
  }

  private void onSessionChanged() {
    updatePlaybackState();
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    if (session.getState() == QuantaniumReadAloudSession.State.IDLE) {
      stopForegroundCompat();
      stopSelf();
    }
  }

  private void stopForegroundCompat() {
    if (!mForegroundStarted) {
      return;
    }
    mForegroundStarted = false;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE);
    } else {
      stopForeground(true);
    }
  }

  private void becomeForeground() {
    if (mForegroundStarted) {
      return;
    }
    NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        && manager.getNotificationChannel(CHANNEL_ID) == null) {
      NotificationChannel channel =
          new NotificationChannel(CHANNEL_ID, "Read aloud", NotificationManager.IMPORTANCE_LOW);
      channel.setDescription("Quantanium reading pages aloud");
      channel.setShowBadge(false);
      manager.createNotificationChannel(channel);
    }
    mForegroundStarted = true;
    Notification notification = buildNotification();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
          NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
    } else {
      startForeground(NOTIFICATION_ID, notification);
    }
  }

  private void updatePlaybackState() {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    if (mMediaSession != null) {
      long actions =
          PlaybackState.ACTION_PLAY
              | PlaybackState.ACTION_PAUSE
              | PlaybackState.ACTION_PLAY_PAUSE
              | PlaybackState.ACTION_STOP
              | PlaybackState.ACTION_SKIP_TO_NEXT
              | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
      int state;
      float speed = 0f;
      if (session.getState() == QuantaniumReadAloudSession.State.PLAYING) {
        state = PlaybackState.STATE_PLAYING;
        speed = session.getSpeed();
      } else if (session.getState() == QuantaniumReadAloudSession.State.PAUSED) {
        state = PlaybackState.STATE_PAUSED;
      } else {
        state = PlaybackState.STATE_STOPPED;
      }
      mMediaSession.setPlaybackState(
          new PlaybackState.Builder().setActions(actions).setState(state, 0, speed).build());
    }
    if (mForegroundStarted) {
      ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
          .notify(NOTIFICATION_ID, buildNotification());
    }
  }

  private Notification buildNotification() {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    boolean playing = session.getState() == QuantaniumReadAloudSession.State.PLAYING;
    boolean preparing = session.getState() == QuantaniumReadAloudSession.State.PREPARING;
    boolean idle = session.getState() == QuantaniumReadAloudSession.State.IDLE;
    String title = session.getPageTitle().isEmpty() ? "Quantanium" : session.getPageTitle();
    String text =
        preparing ? "Preparing voice…" : idle ? "Read aloud" : session.getCurrentSnippet();

    PendingIntent toggle =
        PendingIntent.getService(
            this,
            1,
            new Intent(this, QuantaniumReadAloudService.class).setAction(ACTION_TOGGLE),
            pendingFlags());
    PendingIntent stop =
        PendingIntent.getService(
            this,
            2,
            new Intent(this, QuantaniumReadAloudService.class).setAction(ACTION_STOP),
            pendingFlags());
    PendingIntent next =
        PendingIntent.getService(
            this,
            3,
            new Intent(this, QuantaniumReadAloudService.class).setAction(ACTION_NEXT),
            pendingFlags());
    PendingIntent previous =
        PendingIntent.getService(
            this,
            4,
            new Intent(this, QuantaniumReadAloudService.class).setAction(ACTION_PREVIOUS),
            pendingFlags());

    Notification.Builder builder =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);
    builder
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle(title)
        .setContentText(text)
        .setOnlyAlertOnce(true)
        .setOngoing(playing || preparing)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .addAction(new Notification.Action.Builder(null, "Prev", previous).build())
        .addAction(
            new Notification.Action.Builder(null, playing ? "Pause" : "Play", toggle).build())
        .addAction(new Notification.Action.Builder(null, "Next", next).build())
        .addAction(new Notification.Action.Builder(null, "Stop", stop).build());
    if (mMediaSession != null) {
      builder.setStyle(
          new Notification.MediaStyle().setMediaSession(mMediaSession.getSessionToken()));
    }
    return builder.build();
  }

  private int pendingFlags() {
    return PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
  }

  private void requestAudioFocus() {
    AudioManager manager = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      AudioFocusRequest request =
          new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
              .setAudioAttributes(
                  new AudioAttributes.Builder()
                      .setUsage(AudioAttributes.USAGE_MEDIA)
                      .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                      .build())
              .setOnAudioFocusChangeListener(this::onAudioFocusChanged)
              .build();
      mAudioFocusRequest = request;
      manager.requestAudioFocus(request);
    } else {
      manager.requestAudioFocus(
          this::onAudioFocusChanged, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }
  }

  private void abandonAudioFocus() {
    AudioManager manager = (AudioManager) getSystemService(AUDIO_SERVICE);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mAudioFocusRequest != null) {
      manager.abandonAudioFocusRequest(mAudioFocusRequest);
      mAudioFocusRequest = null;
    }
  }

  private void onAudioFocusChanged(int change) {
    if (change == AudioManager.AUDIOFOCUS_LOSS
        || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
      QuantaniumReadAloudSession.get().onAudioFocusLost();
    }
  }
}
