// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Client for Microsoft Edge's free neural text-to-speech ("Read Aloud")
 * service. Speaks the raw websocket protocol over a TLS socket: the
 * {@code Sec-MS-GEC} token from {@link QuantaniumTtsDrm}, a
 * {@code speech.config} frame, then an SSML frame; the answer streams MP3
 * audio in binary websocket frames until {@code turn.end}.
 *
 * <p>No third-party dependencies are used: TLS comes from the platform, JSON
 * from {@code org.json}, and RFC 6455 framing is implemented here.
 */
@NullMarked
public final class QuantaniumEdgeTtsClient {
  /** The public trusted-client token shipped with Microsoft Edge. */
  private static final String TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";
  private static final String WSS_HOST = "speech.platform.bing.com";
  private static final String WSS_PATH =
      "/consumer/speech/synthesize/readaloud/edge/v1?TrustedClientToken="
          + TRUSTED_CLIENT_TOKEN;
  private static final String VOICE_LIST_URL =
      "https://speech.platform.bing.com/consumer/speech/synthesize/readaloud/voices/list"
          + "?trustedclienttoken="
          + TRUSTED_CLIENT_TOKEN;
  private static final String ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold";
  private static final String USER_AGENT =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
          + "Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0";
  private static final String OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3";

  /** Hard cap for a single SSML request; longer text must be chunked upstream. */
  static final int MAX_REQUEST_CHARS = 3800;

  // Shared daemon workers prevent thread leaks across sequential Read Aloud chunks.
  private static final ExecutorService sSynthExecutor =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread thread = new Thread(r, "QuantaniumTtsSynth");
            thread.setDaemon(true);
            return thread;
          });
  private static final ExecutorService sCatalogExecutor =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread thread = new Thread(r, "QuantaniumTtsCatalog");
            thread.setDaemon(true);
            return thread;
          });

  private final Handler mMainHandler = new Handler(Looper.getMainLooper());
  private final SecureRandom mRandom = new SecureRandom();

  /** One catalog entry of the service's voice list. */
  public static final class VoiceInfo {
    public final String shortName;
    public final String fullName;
    public final String friendlyName;
    public final String gender;
    public final String locale;

    VoiceInfo(String shortName, String fullName, String friendlyName, String gender, String locale) {
      this.shortName = shortName;
      this.fullName = fullName;
      this.friendlyName = friendlyName;
      this.gender = gender;
      this.locale = locale;
    }
  }

  /** Progress callbacks; every method is invoked on the main thread. */
  public interface SynthListener {
    void onAudioChunk(byte[] mp3Bytes);

    void onDone();

    void onError(@Nullable String message);
  }

  public interface VoiceListListener {
    void onVoices(List<VoiceInfo> voices);

    void onError(@Nullable String message);
  }

  /**
   * Builds the SSML voice identity for a short name such as
   * {@code en-US-AriaNeural}: the service expects the long
   * {@code Microsoft Server Speech Text to Speech Voice (locale, name)} form.
   */
  public static String fullVoiceName(String shortName) {
    String[] parts = shortName.split("-");
    if (parts.length < 3) {
      return shortName;
    }
    String locale = parts[0] + "-" + parts[1];
    return String.format(
        Locale.US, "Microsoft Server Speech Text to Speech Voice (%s, %s)", locale, parts[2]);
  }

  /** Extracts the BCP-47 locale tag (e.g. {@code hi-IN}) from a short voice name. */
  static String voiceLocale(String shortName) {
    String[] parts = shortName.split("-");
    if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
      return parts[0] + "-" + parts[1];
    }
    return "en-US";
  }

  /** Escapes text for XML 1.0 and drops illegal control characters. */
  static String escapeXmlText(String text) {
    StringBuilder sb = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (ch < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') {
        continue;
      }
      if (ch == 0xFFFE || ch == 0xFFFF) {
        continue;
      }
      switch (ch) {
        case '&' -> sb.append("&amp;");
        case '<' -> sb.append("&lt;");
        case '>' -> sb.append("&gt;");
        case '"' -> sb.append("&quot;");
        case '\'' -> sb.append("&apos;");
        default -> sb.append(ch);
      }
    }
    return sb.toString();
  }

  /** Fetches the whole voice catalog in the background. */
  public void fetchVoices(VoiceListListener listener) {
    sCatalogExecutor.execute(
        () -> {
          try {
            HttpURLConnection connection =
                (HttpURLConnection) new URL(VOICE_LIST_URL).openConnection();
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Origin", ORIGIN);
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            int code = connection.getResponseCode();
            if (code != HttpsURLConnection.HTTP_OK) {
              postError(listener, "Voice list HTTP " + code);
              return;
            }
            String body = readAll(connection.getInputStream());
            List<VoiceInfo> voices = new ArrayList<>();
            JSONArray array = new JSONArray(body);
            for (int i = 0; i < array.length(); i++) {
              JSONObject entry = array.getJSONObject(i);
              voices.add(
                  new VoiceInfo(
                      entry.getString("ShortName"),
                      entry.getString("Name"),
                      entry.optString("FriendlyName", entry.getString("ShortName")),
                      entry.optString("Gender", ""),
                      entry.optString("Locale", "")));
            }
            List<VoiceInfo> frozen = List.copyOf(voices);
            mMainHandler.post(() -> listener.onVoices(frozen));
          } catch (IOException | JSONException | RuntimeException e) {
            postError(listener, e.getMessage());
          }
        });
  }

  /**
   * Synthesizes one chunk of plain text (at most {@link #MAX_REQUEST_CHARS}
   * characters) into MP3 audio, delivered through {@code listener}.
   */
  public void synthesize(String shortVoiceName, String text, SynthListener listener) {
    sSynthExecutor.execute(
        () -> {
          AtomicBoolean failed = new AtomicBoolean(false);
          try {
            synthesizeBlocking(
                fullVoiceName(shortVoiceName),
                voiceLocale(shortVoiceName),
                text,
                listener,
                failed);
            if (!failed.get()) {
              mMainHandler.post(listener::onDone);
            }
          } catch (Exception e) {
            postError(listener, e.getMessage());
          }
        });
  }

  private void synthesizeBlocking(
      String fullVoiceName,
      String locale,
      String text,
      SynthListener listener,
      AtomicBoolean failed)
      throws IOException, NoSuchAlgorithmException {
    String connectionId = UUID.randomUUID().toString().replace("-", "");
    String gec = QuantaniumTtsDrm.generateSecMsGec();
    String path =
        WSS_PATH
            + "&ConnectionId="
            + connectionId
            + "&Sec-MS-GEC="
            + gec
            + "&Sec-MS-GEC-Version="
            + QuantaniumTtsDrm.SEC_MS_GEC_VERSION;

    SSLContext context = SSLContext.getDefault();
    try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(WSS_HOST, 443)) {
      socket.setSoTimeout(30000);
      socket.setTcpNoDelay(true);
      socket.startHandshake();

      String key = base64(UUID.randomUUID().toString().replace("-", "").substring(0, 12));
      StringBuilder request = new StringBuilder();
      request.append("GET ").append(path).append(" HTTP/1.1\r\n");
      request.append("Host: ").append(WSS_HOST).append("\r\n");
      request.append("Upgrade: websocket\r\n");
      request.append("Connection: Upgrade\r\n");
      request.append("Sec-WebSocket-Key: ").append(key).append("\r\n");
      request.append("Sec-WebSocket-Version: 13\r\n");
      request.append("Pragma: no-cache\r\n");
      request.append("Cache-Control: no-cache\r\n");
      request.append("Origin: ").append(ORIGIN).append("\r\n");
      request.append("User-Agent: ").append(USER_AGENT).append("\r\n");
      request.append("Accept-Encoding: gzip, deflate\r\n");
      request.append("Accept-Language: en-US,en;q=0.9\r\n");
      request.append("Cookie: muid=").append(randomHex(16)).append("\r\n");
      request.append("Accept: */*\r\n");
      request.append("\r\n");
      socket.getOutputStream().write(request.toString().getBytes(StandardCharsets.US_ASCII));
      socket.getOutputStream().flush();

      WebSocketStream stream = new WebSocketStream(socket);
      String statusLine = stream.readHandshakeResponse();
      if (statusLine == null) {
        postError(listener, "TTS handshake rejected");
        failed.set(true);
        return;
      }

      String timestamp = edgeTimestamp();
      String config =
          "X-Timestamp:"
              + timestamp
              + "\r\nContent-Type:application/json; charset=utf-8\r\nPath:speech.config\r\n\r\n"
              + "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{"
              + "\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"true\"},"
              + "\"outputFormat\":\""
              + OUTPUT_FORMAT
              + "\"}}}}\r\n";
      stream.sendText(config);

      String escaped = escapeXmlText(text);
      String ssml =
          "X-RequestId:"
              + UUID.randomUUID().toString().replace("-", "")
              + "\r\nContent-Type:application/ssml+xml\r\nX-Timestamp:"
              + timestamp
              + "Z\r\nPath:ssml\r\n\r\n"
              + "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='"
              + escapeXmlText(locale)
              + "'>"
              + "<voice name='"
              + escapeXmlText(fullVoiceName)
              + "'><prosody pitch='+0Hz' rate='+0%' volume='+0%'>"
              + escaped
              + "</prosody></voice></speak>";
      stream.sendText(ssml);

      ByteArrayOutputStream audio = new ByteArrayOutputStream();
      while (true) {
        Frame frame = stream.readFrame();
        if (frame.opcode == WebSocketStream.OP_CLOSE) {
          postError(listener, describeCloseFrame(frame.payload));
          failed.set(true);
          return;
        }
        if (frame.opcode == WebSocketStream.OP_PING) {
          stream.sendPong(frame.payload);
          continue;
        }
        if (frame.opcode == WebSocketStream.OP_BINARY) {
          if (frame.payload.length < 2) {
            continue;
          }
          int headerLength = ((frame.payload[0] & 0xFF) << 8) | (frame.payload[1] & 0xFF);
          int availableHeaders = Math.min(headerLength, frame.payload.length - 2);
          String headers =
              new String(frame.payload, 2, availableHeaders, StandardCharsets.US_ASCII);
          if (headers.contains("Path:audio") && 2 + availableHeaders < frame.payload.length) {
            byte[] chunk =
                java.util.Arrays.copyOfRange(
                    frame.payload, 2 + availableHeaders, frame.payload.length);
            if (chunk.length > 0) {
              audio.write(chunk);
              byte[] snapshot = chunk.clone();
              mMainHandler.post(() -> listener.onAudioChunk(snapshot));
            }
          }
          continue;
        }
        String text_ = new String(frame.payload, StandardCharsets.UTF_8);
        if (text_.contains("Path:turn.end")) {
          break;
        }
      }
      if (audio.size() == 0) {
        postError(listener, "TTS returned no audio");
        failed.set(true);
      }
    }
  }

  private static String describeCloseFrame(byte[] payload) {
    if (payload.length < 2) {
      return "TTS stream closed by service";
    }
    int code = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
    String reason =
        payload.length > 2
            ? new String(payload, 2, payload.length - 2, StandardCharsets.UTF_8)
            : "";
    return reason.isEmpty()
        ? "TTS stream closed (" + code + ")"
        : "TTS stream closed (" + code + ": " + reason + ")";
  }

  private static String edgeTimestamp() {
    java.text.SimpleDateFormat format =
        new java.text.SimpleDateFormat(
            "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'", Locale.US);
    format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
    return format.format(new java.util.Date());
  }

  private static String readAll(InputStream input) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[16384];
    int read;
    while ((read = input.read(buffer)) != -1) {
      out.write(buffer, 0, read);
    }
    return out.toString("UTF-8");
  }

  private static String base64(String value) {
    return Base64.encodeToString(value.getBytes(StandardCharsets.US_ASCII), Base64.NO_WRAP);
  }

  private String randomHex(int bytes) {
    byte[] buffer = new byte[bytes];
    mRandom.nextBytes(buffer);
    StringBuilder sb = new StringBuilder(bytes * 2);
    for (byte b : buffer) {
      sb.append(String.format(Locale.US, "%02X", b));
    }
    return sb.toString();
  }

  private void postError(VoiceListListener listener, @Nullable String message) {
    mMainHandler.post(() -> listener.onError(message));
  }

  private void postError(SynthListener listener, @Nullable String message) {
    mMainHandler.post(() -> listener.onError(message));
  }

  /** Minimal RFC 6455 framing over an established TLS socket. */
  private static final class WebSocketStream {
    static final int OP_TEXT = 0x1;
    static final int OP_BINARY = 0x2;
    static final int OP_CLOSE = 0x8;
    static final int OP_PING = 0x9;
    static final int OP_PONG = 0xA;

    private final SSLSocket mSocket;
    private final SecureRandom mMaskRandom = new SecureRandom();

    WebSocketStream(SSLSocket socket) {
      mSocket = socket;
    }

    @Nullable
    String readHandshakeResponse() throws IOException {
      ByteArrayOutputStream head = new ByteArrayOutputStream();
      while (true) {
        int value = mSocket.getInputStream().read();
        if (value == -1) {
          return null;
        }
        head.write(value);
        byte[] bytes = head.toByteArray();
        int length = bytes.length;
        if (length >= 4
            && bytes[length - 4] == '\r'
            && bytes[length - 3] == '\n'
            && bytes[length - 2] == '\r'
            && bytes[length - 1] == '\n') {
          String response = new String(bytes, StandardCharsets.US_ASCII);
          if (response.startsWith("HTTP/1.1 101") || response.startsWith("HTTP/1.0 101")) {
            return response;
          }
          return null;
        }
        if (length > 16384) {
          return null;
        }
      }
    }

    void sendText(String text) throws IOException {
      byte[] payload = text.getBytes(StandardCharsets.UTF_8);
      byte[] header = new byte[] {(byte) (0x80 | OP_TEXT), 0};
      writeFrame(header, payload);
    }

    void sendPong(byte[] payload) throws IOException {
      byte[] header = new byte[] {(byte) (0x80 | OP_PONG), 0};
      writeFrame(header, payload);
    }

    private void writeFrame(byte[] header, byte[] payload) throws IOException {
      java.io.OutputStream out = mSocket.getOutputStream();
      byte[] mask = new byte[4];
      mMaskRandom.nextBytes(mask);
      int length = payload.length;
      if (length < 126) {
        out.write(new byte[] {header[0], (byte) (0x80 | length)});
      } else if (length < 65536) {
        out.write(new byte[] {header[0], (byte) (0x80 | 126)});
        out.write((length >> 8) & 0xFF);
        out.write(length & 0xFF);
      } else {
        out.write(new byte[] {header[0], (byte) (0x80 | 127)});
        for (int shift = 56; shift >= 0; shift -= 8) {
          out.write((int) (((long) length >>> shift) & 0xFF));
        }
      }
      out.write(mask);
      byte[] masked = new byte[length];
      for (int i = 0; i < length; i++) {
        masked[i] = (byte) (payload[i] ^ mask[i & 3]);
      }
      out.write(masked);
      out.flush();
    }

    Frame readFrame() throws IOException {
      InputStream in = mSocket.getInputStream();
      int b0 = require(in);
      int b1 = require(in);
      boolean fin = (b0 & 0x80) != 0;
      int opcode = b0 & 0x0F;
      boolean masked = (b1 & 0x80) != 0;
      long length = b1 & 0x7F;
      if (length == 126) {
        length = ((require(in) & 0xFF) << 8) | (require(in) & 0xFF);
      } else if (length == 127) {
        length = 0;
        for (int i = 0; i < 8; i++) {
          length = (length << 8) | (require(in) & 0xFF);
        }
      }
      byte[] maskKey = new byte[4];
      if (masked) {
        for (int i = 0; i < 4; i++) {
          maskKey[i] = (byte) require(in);
        }
      }
      if (length > 16 * 1024 * 1024) {
        throw new IOException("TTS frame exceeded 16 MiB cap");
      }
      byte[] payload = new byte[(int) length];
      int read = 0;
      while (read < payload.length) {
        int chunk = in.read(payload, read, payload.length - read);
        if (chunk == -1) {
          throw new IOException("TTS stream closed while reading frame");
        }
        read += chunk;
      }
      if (masked) {
        for (int i = 0; i < payload.length; i++) {
          payload[i] = (byte) (payload[i] ^ maskKey[i & 3]);
        }
      }
      if (!fin) {
        Frame next = readFrame();
        byte[] merged = new byte[payload.length + next.payload.length];
        System.arraycopy(payload, 0, merged, 0, payload.length);
        System.arraycopy(next.payload, 0, merged, payload.length, next.payload.length);
        return new Frame(opcode, merged);
      }
      return new Frame(opcode, payload);
    }

    private int require(InputStream in) throws IOException {
      int value = in.read();
      if (value == -1) {
        throw new IOException("TTS stream closed while reading header");
      }
      return value;
    }
  }

  private static final class Frame {
    final int opcode;
    final byte[] payload;

    Frame(int opcode, byte[] payload) {
      this.opcode = opcode;
      this.payload = payload;
    }
  }
}
