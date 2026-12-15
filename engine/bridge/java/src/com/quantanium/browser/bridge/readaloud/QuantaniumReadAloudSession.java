// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.chromium.base.ContextUtils;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Read Aloud playback engine: chunks the page text into sentences,
 * synthesizes each chunk through {@link QuantaniumEdgeTtsClient} (keeping one
 * chunk ready ahead of playback), caches the assembled MP3 parts in the app
 * cache directory and plays them back in order through a single
 * {@link MediaPlayer}.
 *
 * <p>All public methods are safe to call from the UI thread. State changes are
 * delivered to registered listeners on the main thread. The Quantanium
 * foreground service ({@link QuantaniumReadAloudService}) owns the lifetime
 * and surfaces the media notification.
 */
@NullMarked
public final class QuantaniumReadAloudSession {
  /** Playback lifecycle states surfaced to the UI. */
  public enum State {
    IDLE,
    PREPARING,
    PLAYING,
    PAUSED,
  }

  /** Target characters per synthesis chunk (stays under the service cap). */
  private static final int CHUNK_TARGET_CHARS = 1200;
  /** Maximum cached chunk files kept in the readaloud cache directory. */
  private static final int CACHE_FILE_LIMIT = 12;

  private static volatile QuantaniumReadAloudSession sInstance;

  private final Handler mMainHandler = new Handler(Looper.getMainLooper());
  private final QuantaniumEdgeTtsClient mTtsClient = new QuantaniumEdgeTtsClient();
  private final List<Runnable> mListeners = new CopyOnWriteArrayList<>();
  private final AtomicBoolean mSynthBusy = new AtomicBoolean(false);
  private final List<String> mChunks = new ArrayList<>();
  private final List<String> mChunkFiles = new ArrayList<>();
  private final AtomicBoolean mCancelled = new AtomicBoolean(false);

  private @Nullable MediaPlayer mPlayer;
  private @Nullable String mPageTitle;
  private State mState = State.IDLE;
  private int mCurrentChunk = 0;
  private int mSynthesizingIndex = -1;
  private long mSessionId = 0;
  private float mSpeed = 1.0f;

  public static QuantaniumReadAloudSession get() {
    if (sInstance == null) {
      synchronized (QuantaniumReadAloudSession.class) {
        if (sInstance == null) {
          sInstance = new QuantaniumReadAloudSession();
        }
      }
    }
    return sInstance;
  }

  private QuantaniumReadAloudSession() {}

  private static @Nullable Context appContext() {
    return ContextUtils.getApplicationContext();
  }

  /** Registers a state-change listener (invoked on the main thread). */
  public void addListener(Runnable listener) {
    mListeners.add(listener);
  }

  public void removeListener(Runnable listener) {
    mListeners.remove(listener);
  }

  /** @return The current playback state. */
  public State getState() {
    return mState;
  }

  /** @return The active playback speed multiplier (0.5 .. 2.0). */
  public float getSpeed() {
    return mSpeed;
  }

  /** @return 0..1000 synthesis/progress position within the current chunk list. */
  public int getProgressPerMille() {
    if (mChunks.isEmpty()) {
      return 0;
    }
    return Math.min(1000, (mCurrentChunk * 1000) / mChunks.size());
  }

  /** @return The page title the current playback belongs to, or "". */
  public String getPageTitle() {
    return mPageTitle == null ? "" : mPageTitle;
  }

  /** @return The current chunk text being spoken, for the notification. */
  public String getCurrentSnippet() {
    if (!mChunks.isEmpty() && mCurrentChunk >= 0 && mCurrentChunk < mChunks.size()) {
      String chunk = mChunks.get(mCurrentChunk);
      return chunk.length() > 120 ? chunk.substring(0, 120) + "…" : chunk;
    }
    return "";
  }

  /**
   * Starts (or restarts) playback of the given page text with the currently
   * selected voice.
   */
  public void start(Context context, String text, String title) {
    stopInternal(/* keepState= */ false);
    mSessionId++;
    mPageTitle = title == null ? "" : title;
    mChunks.clear();
    mChunkFiles.clear();
    mCurrentChunk = 0;
    mSynthesizingIndex = -1;
    mCancelled.set(false);
    mChunks.addAll(splitIntoChunks(text));
    if (mChunks.isEmpty()) {
      setState(State.IDLE);
      return;
    }
    setState(State.PREPARING);
    ensureNextChunk();
  }

  /** Pauses playback (no-op when idle). */
  public void pause() {
    MediaPlayer player = mPlayer;
    if (player != null && mState == State.PLAYING) {
      try {
        player.pause();
        setState(State.PAUSED);
      } catch (IllegalStateException ignored) {
        // Player transitioned concurrently.
      }
    }
  }

  /** Resumes playback (no-op when not paused). */
  public void resume() {
    MediaPlayer player = mPlayer;
    if (player != null && mState == State.PAUSED) {
      try {
        player.start();
        if (mSpeed != 1.0f) {
          applyPlaybackSpeed(player);
        }
        setState(State.PLAYING);
      } catch (IllegalStateException ignored) {
        // Player transitioned concurrently.
      }
    }
  }

  /** Toggles between playing and paused. */
  public void toggle() {
    if (mState == State.PLAYING) {
      pause();
    } else if (mState == State.PAUSED) {
      resume();
    }
  }

  /** Stops playback and discards the current page. */
  public void stop() {
    stopInternal(/* keepState= */ false);
  }

  /** Skips to the next chunk. */
  public void skipForward() {
    if (mCurrentChunk + 1 < mChunks.size()) {
      releasePlayer();
      mCurrentChunk++;
      playCurrentChunk();
    }
  }

  /** Skips to the previous chunk. */
  public void skipBackward() {
    if (mCurrentChunk > 0) {
      releasePlayer();
      mCurrentChunk--;
      playCurrentChunk();
    }
  }

  /** Sets the speech rate (0.5 .. 2.0). */
  public void setSpeed(float speed) {
    mSpeed = Math.max(0.5f, Math.min(2.0f, speed));
    MediaPlayer player = mPlayer;
    if (player != null && mState == State.PLAYING) {
      applyPlaybackSpeed(player);
    }
    if (mState != State.IDLE) {
      setState(mState);
    }
  }

  private void applyPlaybackSpeed(MediaPlayer player) {
    try {
      if (mSpeed != 1.0f || player.isPlaying()) {
        player.setPlaybackParams(player.getPlaybackParams().setSpeed(mSpeed));
      }
    } catch (IllegalStateException | IllegalArgumentException ignored) {
      // Some device audio HALs reject speed changes while transitioning.
    }
  }

  private void releasePlayer() {
    MediaPlayer player = mPlayer;
    mPlayer = null;
    if (player != null) {
      try {
        player.stop();
      } catch (IllegalStateException ignored) {
        // Player was already stopped.
      }
      player.release();
    }
  }

  private void stopInternal(boolean keepState) {
    mSessionId++;
    mCancelled.set(true);
    mSynthBusy.set(false);
    mSynthesizingIndex = -1;
    releasePlayer();
    clearCacheFiles();
    if (!keepState) {
      mChunks.clear();
      mChunkFiles.clear();
      mCurrentChunk = 0;
      mPageTitle = null;
      setState(State.IDLE);
    }
  }

  /** Called by the service when audio focus is lost. */
  public void onAudioFocusLost() {
    if (mState == State.PLAYING) {
      pause();
    }
  }

  private void setState(State state) {
    mState = state;
    mMainHandler.post(
        () -> {
          for (Runnable listener : mListeners) {
            listener.run();
          }
        });
  }

  /**
   * Synthesis pipeline: makes sure the current chunk and the next one are on
   * disk, then plays the current one.
   */
  private void ensureNextChunk() {
    int wanted = mCurrentChunk;
    if (!hasChunkFile(wanted)) {
      synthesizeChunk(wanted);
      return;
    }
    playCurrentChunk();
    if (wanted + 1 < mChunks.size() && !hasChunkFile(wanted + 1)) {
      synthesizeChunk(wanted + 1);
    }
  }

  private boolean hasChunkFile(int index) {
    if (index >= 0 && index < mChunkFiles.size()) {
      String path = mChunkFiles.get(index);
      if (!path.isEmpty()) {
        File file = new File(path);
        return file.exists() && file.length() > 0;
      }
    }
    return false;
  }

  private void synthesizeChunk(int index) {
    if (index < 0 || index >= mChunks.size() || mCancelled.get()) {
      return;
    }
    if (hasChunkFile(index)) {
      if (index == mCurrentChunk && mState == State.PREPARING) {
        playCurrentChunk();
      }
      return;
    }
    if (!mSynthBusy.compareAndSet(false, true)) {
      return;
    }
    Context context = appContext();
    if (context == null) {
      mSynthBusy.set(false);
      return;
    }
    mSynthesizingIndex = index;
    final long sessionId = mSessionId;
    final ByteArrayOutputStream audioBuffer = new ByteArrayOutputStream();

    QuantaniumVoiceStore store = QuantaniumVoiceStore.get(context);
    String voice = store.getSelectedVoice();
    if (voice.isEmpty()) {
      voice = QuantaniumVoiceStore.DEFAULT_FEMALE_VOICE;
    }
    String text = mChunks.get(index);
    mTtsClient.synthesize(
        voice,
        text,
        new QuantaniumEdgeTtsClient.SynthListener() {
          @Override
          public void onAudioChunk(byte[] mp3Bytes) {
            if (mCancelled.get() || sessionId != mSessionId) {
              return;
            }
            audioBuffer.write(mp3Bytes, 0, mp3Bytes.length);
          }

          @Override
          public void onDone() {
            if (sessionId == mSessionId) {
              mSynthesizingIndex = -1;
              mSynthBusy.set(false);
            }
            if (mCancelled.get() || sessionId != mSessionId) {
              return;
            }
            byte[] fullAudio = audioBuffer.toByteArray();
            if (fullAudio.length == 0 || !saveChunkAudio(sessionId, index, fullAudio)) {
              if (index == mCurrentChunk || mState == State.PREPARING) {
                notifySynthError("Could not save synthesized audio");
                stopInternal(false);
              }
              return;
            }
            if (index == mCurrentChunk && mState == State.PREPARING) {
              playCurrentChunk();
            } else if (!hasChunkFile(mCurrentChunk) && mState == State.PREPARING) {
              synthesizeChunk(mCurrentChunk);
              return;
            }
            int next = mCurrentChunk + 1;
            if (next < mChunks.size() && !hasChunkFile(next)) {
              synthesizeChunk(next);
            }
          }

          @Override
          public void onError(@Nullable String message) {
            if (sessionId == mSessionId) {
              mSynthesizingIndex = -1;
              mSynthBusy.set(false);
            }
            if (mCancelled.get() || sessionId != mSessionId) {
              return;
            }
            if (index == mCurrentChunk || mState == State.PREPARING) {
              notifySynthError(message);
              stopInternal(false);
            }
          }
        });
  }

  private void notifySynthError(@Nullable String message) {
    Context context = appContext();
    if (context == null) {
      return;
    }
    String text =
        (message == null || message.isEmpty())
            ? "Read Aloud could not connect to voice service"
            : "Read Aloud failed: " + message;
    mMainHandler.post(() -> Toast.makeText(context, text, Toast.LENGTH_LONG).show());
  }

  private boolean saveChunkAudio(long sessionId, int index, byte[] mp3Bytes) {
    Context context = appContext();
    if (context == null || mCancelled.get() || sessionId != mSessionId) {
      return false;
    }
    File dir = new File(context.getCacheDir(), "readaloud");
    if (!dir.exists() && !dir.mkdirs()) {
      return false;
    }
    trimCacheDirectory(dir);
    File target =
        new File(dir, String.format(Locale.US, "chunk-%d-%d.mp3", sessionId, index));
    try (FileOutputStream out = new FileOutputStream(target, /* append= */ false)) {
      out.write(mp3Bytes);
      out.flush();
    } catch (IOException ignored) {
      //noinspection ResultOfMethodCallIgnored
      target.delete();
      return false;
    }
    while (mChunkFiles.size() <= index) {
      mChunkFiles.add("");
    }
    mChunkFiles.set(index, target.getAbsolutePath());
    return true;
  }

  private void trimCacheDirectory(File dir) {
    File[] files = dir.listFiles();
    if (files == null || files.length < CACHE_FILE_LIMIT) {
      return;
    }
    String activePath =
        (mCurrentChunk >= 0 && mCurrentChunk < mChunkFiles.size())
            ? mChunkFiles.get(mCurrentChunk)
            : "";
    String nextPath =
        (mCurrentChunk + 1 >= 0 && mCurrentChunk + 1 < mChunkFiles.size())
            ? mChunkFiles.get(mCurrentChunk + 1)
            : "";
    java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
    int remaining = files.length;
    for (File file : files) {
      if (remaining < CACHE_FILE_LIMIT) {
        break;
      }
      String abs = file.getAbsolutePath();
      if (abs.equals(activePath) || abs.equals(nextPath)) {
        continue;
      }
      if (file.delete()) {
        remaining--;
      }
    }
  }

  private void clearCacheFiles() {
    for (String path : mChunkFiles) {
      if (!path.isEmpty()) {
        //noinspection ResultOfMethodCallIgnored
        new File(path).delete();
      }
    }
    mChunkFiles.clear();
    Context context = appContext();
    if (context != null) {
      File dir = new File(context.getCacheDir(), "readaloud");
      File[] files = dir.listFiles();
      if (files != null) {
        for (File file : files) {
          //noinspection ResultOfMethodCallIgnored
          file.delete();
        }
      }
    }
  }

  private void playCurrentChunk() {
    Context context = appContext();
    if (context == null || mCancelled.get()) {
      return;
    }
    if (!hasChunkFile(mCurrentChunk)) {
      setState(State.PREPARING);
      if (mSynthesizingIndex != mCurrentChunk) {
        synthesizeChunk(mCurrentChunk);
      }
      return;
    }
    releasePlayer();
    MediaPlayer player = new MediaPlayer();
    mPlayer = player;
    AudioAttributes attributes =
        new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();
    player.setAudioAttributes(attributes);
    try {
      player.setDataSource(mChunkFiles.get(mCurrentChunk));
      player.setOnCompletionListener(
          mp -> {
            if (mCancelled.get()) {
              return;
            }
            if (mCurrentChunk + 1 < mChunks.size()) {
              mCurrentChunk++;
              playCurrentChunk();
            } else {
              stopInternal(false);
            }
          });
      player.setOnErrorListener(
          (mp, what, extra) -> {
            notifySynthError("Audio playback error (" + what + ")");
            stopInternal(false);
            return true;
          });
      player.prepare();
      player.start();
      if (mSpeed != 1.0f) {
        applyPlaybackSpeed(player);
      }
      setState(State.PLAYING);
      if (mCurrentChunk + 1 < mChunks.size() && !hasChunkFile(mCurrentChunk + 1)) {
        synthesizeChunk(mCurrentChunk + 1);
      }
    } catch (IOException | IllegalStateException | IllegalArgumentException e) {
      player.release();
      mPlayer = null;
      notifySynthError(e.getMessage());
      stopInternal(false);
    }
  }

  /**
   * Splits raw page text into synthesis chunks on sentence boundaries,
   * keeping every chunk under the service request cap.
   */
  static List<String> splitIntoChunks(String text) {
    List<String> chunks = new ArrayList<>();
    if (text == null || text.trim().isEmpty()) {
      return chunks;
    }
    String[] paragraphs = text.split("\n+");
    StringBuilder current = new StringBuilder();
    for (String paragraph : paragraphs) {
      String trimmed = paragraph.trim();
      if (trimmed.isEmpty()) {
        continue;
      }
      for (String sentence : splitSentences(trimmed)) {
        if (current.length() > 0
            && current.length() + sentence.length() + 1 > CHUNK_TARGET_CHARS) {
          chunks.add(current.toString());
          current = new StringBuilder();
        }
        if (sentence.length() > QuantaniumEdgeTtsClient.MAX_REQUEST_CHARS) {
          if (current.length() > 0) {
            chunks.add(current.toString());
            current = new StringBuilder();
          }
          for (int start = 0; start < sentence.length(); start += CHUNK_TARGET_CHARS) {
            int end = Math.min(sentence.length(), start + CHUNK_TARGET_CHARS);
            chunks.add(sentence.substring(start, end));
          }
          continue;
        }
        if (current.length() > 0) {
          current.append(' ');
        }
        current.append(sentence);
      }
    }
    if (current.length() > 0) {
      chunks.add(current.toString());
    }
    return chunks;
  }

  private static List<String> splitSentences(String paragraph) {
    List<String> sentences = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    for (int i = 0; i < paragraph.length(); i++) {
      char value = paragraph.charAt(i);
      current.append(value);
      boolean boundary =
          (value == '.' || value == '!' || value == '?' || value == '।' || value == '。')
              && (i + 1 >= paragraph.length()
                  || Character.isWhitespace(paragraph.charAt(i + 1))
                  || paragraph.charAt(i + 1) == '"'
                  || paragraph.charAt(i + 1) == '\'');
      if (boundary && current.length() >= 24) {
        sentences.add(current.toString().trim());
        current = new StringBuilder();
      }
    }
    if (current.length() > 0) {
      sentences.add(current.toString().trim());
    }
    return sentences;
  }
}
