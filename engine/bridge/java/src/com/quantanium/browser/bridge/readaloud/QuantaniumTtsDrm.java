// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * DRM token generator for Microsoft Edge's online neural text-to-speech service
 * ("Read Aloud" endpoint).
 *
 * <p>The service authenticates free clients with a {@code Sec-MS-GEC} token: a
 * v2 digest over the current Windows-file-time clock rounded down to a
 * five-minute window, concatenated with the public trusted-client token. The
 * algorithm (a custom SHA-256 init/schedule plus a CS64 checksum) was
 * transcribed 1:1 from the reference client implementation and verified to
 * produce byte-identical tokens for many probe timestamps.
 *
 * <p>Everything here is deterministic 32-bit integer math on Java {@code int}
 * (whose overflow wraps modulo 2^32 exactly like the reference's masked
 * arithmetic), so the class is unit-testable on any JVM.
 */
@org.chromium.build.annotations.NullMarked
public final class QuantaniumTtsDrm {
  private static final String TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4";
  /** Version string the service expects alongside the token (Chromium 143). */
  public static final String SEC_MS_GEC_VERSION = "2-143.0.3650.75";

  private static final double WIN_EPOCH = 11644473600.0;

  private static final int[] SHA256_ROUND_CONSTANTS = {
    0x428A2F98,
    0x71374491,
    0xB5C0FBCF,
    0xE9B5DBA5,
    0x3956C25B,
    0x59F111F1,
    0x923F82A4,
    0xAB1C5ED5,
    0xD807AA98,
    0x12835B01,
    0x243185BE,
    0x550C7DC3,
    0x72BE5D74,
    0x80DEB1FE,
    0x9BDC06A7,
    0xC19BF174,
    0xE49B69C1,
    0xEFBE4786,
    0x0FC19DC6,
    0x240CA1CC,
    0x2DE92C6F,
    0x4A7484AA,
    0x5CB0A9DC,
    0x76F988DA,
    0x983E5152,
    0xA831C66D,
    0xB00327C8,
    0xBF597FC7,
    0xC6E00BF3,
    0xD5A79147,
    0x06CA6351,
    0x14292967,
    0x27B70A85,
    0x2E1B2138,
    0x4D2C6DFC,
    0x53380D13,
    0x650A7354,
    0x766A0ABB,
    0x81C2C92E,
    0x92722C85,
    0xA2BFE8A1,
    0xA81A664B,
    0xC24B8B70,
    0xC76C51A3,
    0xD192E819,
    0xD6990624,
    0xF40E3585,
    0x106AA070,
    0x19A4C116,
    0x1E376C08,
    0x2748774C,
    0x34B0BCB5,
    0x391C0CB3,
    0x4ED8AA4A,
    0x5B9CCA4F,
    0x682E6FF3,
    0x748F82EE,
    0x78A5636F,
    0x84C87814,
    0x8CC70208,
    0x90BEFFFA,
    0xA4506CEB,
    0xBEF9A3F7,
    0xC67178F2
  };

  private static final int SHA256_ADJUSTMENT = 0xC9DC06A7;
  private static final int SHA256_SIGMA0_ADJUSTMENT = 0x059C0B80;
  private static final int SHA256_SIGMA1_ADJUSTMENT = 0x000B92C0;

  private static final int[] SHA256_INITIAL = {
    0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A, 0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19
  };

  private static final int[] SHA256_STATE = {
    0xFD9FBEA2, 0x91243CE7, 0xBE499094, 0xCD2E1E0A, 0x6C006F49, 0x04BD35AB, 0xFEB0A7E4, 0x03EFFBD2
  };

  private static final int[] SHA256_SCHEDULE = {
    0xEB24BF9E, 0x1558691F, 0xA0C09EE2, 0x0CFA32BA, 0xA622EE8C, 0xD1DD9491, 0xC0DD25A0, 0xF9E70AB6,
    0xF0C31573, 0x7058CE4E, 0x7188E606, 0x00E5AB33, 0xD258B060, 0x72766564
  };

  private static final int[] CS64_COEFFICIENTS = {
    0xE82E91B1, 0xB32700D0, 0x44DE24C6, 0x88DFF51D, 0x3BEB65BC, 0x29514038, 0xC89C5933, 0xB328CBDF,
    0x8D1EC211, 0xD405B4D5, 0x314EF5D5, 0x26E55F3C, 0xE92491B1, 0x607801C6, 0xF0A5B9D5, 0x82B2C1FB,
    0x06064CF3, 0xFA51A3DA, 0xDA79FA60, 0x207CC464, 0xBED20560, 0x3C3C74F3, 0x89F9C9F8, 0xD2D14B61,
    0x35FA38C6, 0xBB04A2C1, 0xCB49E3C6, 0xC5626167
  };

  private static final int CS64_FACTOR = 0x82893933;
  private static final int CS64_ADJUSTMENT0 = 0xF2F90B1A;
  private static final int CS64_ADJUSTMENT1 = 0x0B1A0000;

  private QuantaniumTtsDrm() {}

  /** @return The current {@code Sec-MS-GEC} v2 token. */
  public static String generateSecMsGec() {
    return generateSecMsGec(System.currentTimeMillis() / 1000.0);
  }

  /**
   * @param unixTimestamp Seconds since the Unix epoch (fractional part allowed).
   * @return The {@code Sec-MS-GEC} v2 token in the form {@code "<16 hex>-<64 hex>"}.
   */
  public static String generateSecMsGec(double unixTimestamp) {
    double ticks = unixTimestamp + WIN_EPOCH;
    ticks -= ticks % 300;
    ticks *= 1e9 / 100; // Windows file time in 100 ns units.
    String toHash = String.format(Locale.US, "%d%s", (long) ticks, TRUSTED_CLIENT_TOKEN);
    byte[] data = toHash.getBytes(StandardCharsets.US_ASCII);
    byte[] digest = sha256Digest(data);
    int[] cs = cs64Digest(data, digest);
    // The reference packs the two CS64 words little-endian, so the hex
    // string shows each word's bytes reversed.
    return String.format(
        Locale.US,
        "%08X%08X-%s",
        Integer.reverseBytes(cs[0]),
        Integer.reverseBytes(cs[1]),
        hex(digest));
  }

  private static String hex(byte[] bytes) {
    StringBuilder sb = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) {
      sb.append(Character.forDigit((b >> 4) & 0xF, 16));
      sb.append(Character.forDigit(b & 0xF, 16));
    }
    return sb.toString().toUpperCase(Locale.US);
  }

  /** SHA-256 with the service's custom initial state, schedule and padding. */
  private static byte[] sha256Digest(byte[] data) {
    if (data.length < 7) {
      throw new IllegalArgumentException("Token salt must contain at least seven bytes");
    }
    int length = 57 + data.length;
    int zeroCount = ((55 - length) % 64 + 64) % 64;
    byte[] padded = new byte[(data.length - 7) + 1 + zeroCount + 8];
    int offset = 0;
    System.arraycopy(data, 7, padded, offset, data.length - 7);
    offset += data.length - 7;
    padded[offset++] = (byte) 0x80;
    offset += zeroCount; // Zero-initialised already.
    long bitLength = (long) length * 8;
    for (int shift = 56; shift >= 0; shift -= 8) {
      padded[offset++] = (byte) (bitLength >>> shift);
    }
    int[] state = sha256Init(Arrays.copyOfRange(data, 0, 7));
    for (int block = 0; block < padded.length; block += 64) {
      int[] words = new int[64];
      for (int i = 0; i < 16; i++) {
        int base = block + i * 4;
        words[i] =
            ((padded[base] & 0xFF) << 24)
                | ((padded[base + 1] & 0xFF) << 16)
                | ((padded[base + 2] & 0xFF) << 8)
                | (padded[base + 3] & 0xFF);
      }
      expandSchedule(words, 16);
      int[] working = sha256Rounds(state, words, 0);
      for (int i = 0; i < 8; i++) {
        state[i] += working[i];
      }
    }
    byte[] out = new byte[32];
    for (int i = 0; i < 8; i++) {
      out[i * 4] = (byte) (state[i] >>> 24);
      out[i * 4 + 1] = (byte) (state[i] >>> 16);
      out[i * 4 + 2] = (byte) (state[i] >>> 8);
      out[i * 4 + 3] = (byte) state[i];
    }
    return out;
  }

  private static void expandSchedule(int[] words, int firstWord) {
    for (int index = firstWord; index < 64; index++) {
      int x = words[index - 2];
      int y = words[index - 15];
      int s1 = (x >>> 17) ^ (x << 15) ^ (x >>> 19) ^ (x << 13) ^ (x >>> 10);
      int s0 = (y >>> 7) ^ (y << 25) ^ (y >>> 18) ^ (y << 14) ^ (y >>> 3);
      words[index] = s1 + words[index - 7] + s0 + words[index - 16];
    }
  }

  private static int sigma0(int value) {
    return (value >>> 7) ^ (value << 25) ^ (value >>> 18) ^ (value << 14) ^ (value >>> 3);
  }

  private static int sigma1(int value) {
    return (value >>> 17) ^ (value << 15) ^ (value >>> 19) ^ (value << 13) ^ (value >>> 10);
  }

  private static int[] sha256Init(byte[] data) {
    int[] words = new int[64];
    words[14] = ((data[0] & 0xFF) << 16) | ((data[1] & 0xFF) << 8) | (data[2] & 0xFF);
    words[15] =
        ((data[3] & 0xFF) << 24)
            | ((data[4] & 0xFF) << 16)
            | ((data[5] & 0xFF) << 8)
            | (data[6] & 0xFF);
    for (int index = 16; index < 30; index++) {
      int value = SHA256_SCHEDULE[index - 16];
      if (index - 2 >= 14) {
        value +=
            (index == 16)
                ? (sigma1(words[index - 2]) ^ SHA256_SIGMA1_ADJUSTMENT)
                : sigma1(words[index - 2]);
      }
      if (index - 7 >= 14) {
        value += words[index - 7];
      }
      if (index - 15 >= 14) {
        value +=
            (index == 29)
                ? (sigma0(words[index - 15]) ^ SHA256_SIGMA0_ADJUSTMENT)
                : sigma0(words[index - 15]);
      }
      words[index] = value;
    }
    words[30] =
        sigma1(words[28]) + words[23] + sigma0(words[15]) + words[14] + SHA256_ADJUSTMENT
            - SHA256_ROUND_CONSTANTS[14];
    expandSchedule(words, 31);
    int[] working = sha256Rounds(SHA256_STATE, words, 14);
    int[] out = new int[8];
    for (int i = 0; i < 8; i++) {
      out[i] = SHA256_INITIAL[i] + working[i];
    }
    return out;
  }

  private static int[] sha256Rounds(int[] initialState, int[] words, int firstRound) {
    int a = initialState[0];
    int b = initialState[1];
    int c = initialState[2];
    int d = initialState[3];
    int e = initialState[4];
    int f = initialState[5];
    int g = initialState[6];
    int h = initialState[7];
    int aligned = Math.min(64, ((firstRound + 7) / 8) * 8);
    for (int index = firstRound; index < aligned; index++) {
      // Resuming at round 14 uses the reference's block constants, where
      // round constant 14 is replaced by the adjustment value.
      int constant =
          (index == 14 && firstRound == 14)
              ? SHA256_ADJUSTMENT
              : SHA256_ROUND_CONSTANTS[index];
      int t1 =
          h
              + (Integer.rotateRight(e, 6) ^ Integer.rotateRight(e, 11) ^ Integer.rotateRight(e, 25))
              + (g ^ (e & (f ^ g)))
              + constant
              + words[index];
      int t2 =
          (Integer.rotateRight(a, 2) ^ Integer.rotateRight(a, 13) ^ Integer.rotateRight(a, 22))
              + ((a & b) | (c & (a | b)));
      // The reference assignment tuple is the standard SHA-256 rotation:
      // (a, b, c, d, e, f, g, h) = (t1 + t2, a, b, c, d + t1, e, f, g).
      int newA = t1 + t2;
      int newE = d + t1;
      int ob = a;
      int oc = b;
      int od = c;
      int oe = e;
      int of = f;
      int og = g;
      a = newA;
      b = ob;
      c = oc;
      d = od;
      e = newE;
      f = oe;
      g = of;
      h = og;
    }
    for (int index = aligned; index < 64; index += 8) {
      // Eight rounds return the working-register names to their original
      // order; rotate their roles in the expressions instead of moving eight
      // values after every round. Java int arithmetic wraps mod 2^32, which
      // matches the reference's masked sums exactly.
      int t1 =
          h
              + (Integer.rotateRight(e, 6) ^ Integer.rotateRight(e, 11) ^ Integer.rotateRight(e, 25))
              + (g ^ (e & (f ^ g)))
              + SHA256_ROUND_CONSTANTS[index]
              + words[index];
      d += t1;
      h =
          t1
              + (Integer.rotateRight(a, 2) ^ Integer.rotateRight(a, 13) ^ Integer.rotateRight(a, 22))
              + ((a & b) | (c & (a | b)));
      t1 =
          g
              + (Integer.rotateRight(d, 6) ^ Integer.rotateRight(d, 11) ^ Integer.rotateRight(d, 25))
              + (f ^ (d & (e ^ f)))
              + SHA256_ROUND_CONSTANTS[index + 1]
              + words[index + 1];
      c += t1;
      g =
          t1
              + (Integer.rotateRight(h, 2) ^ Integer.rotateRight(h, 13) ^ Integer.rotateRight(h, 22))
              + ((h & a) | (b & (h | a)));
      t1 =
          f
              + (Integer.rotateRight(c, 6) ^ Integer.rotateRight(c, 11) ^ Integer.rotateRight(c, 25))
              + (e ^ (c & (d ^ e)))
              + SHA256_ROUND_CONSTANTS[index + 2]
              + words[index + 2];
      b += t1;
      f =
          t1
              + (Integer.rotateRight(g, 2) ^ Integer.rotateRight(g, 13) ^ Integer.rotateRight(g, 22))
              + ((g & h) | (a & (g | h)));
      t1 =
          e
              + (Integer.rotateRight(b, 6) ^ Integer.rotateRight(b, 11) ^ Integer.rotateRight(b, 25))
              + (d ^ (b & (c ^ d)))
              + SHA256_ROUND_CONSTANTS[index + 3]
              + words[index + 3];
      a += t1;
      e =
          t1
              + (Integer.rotateRight(f, 2) ^ Integer.rotateRight(f, 13) ^ Integer.rotateRight(f, 22))
              + ((f & g) | (h & (f | g)));
      t1 =
          d
              + (Integer.rotateRight(a, 6) ^ Integer.rotateRight(a, 11) ^ Integer.rotateRight(a, 25))
              + (c ^ (a & (b ^ c)))
              + SHA256_ROUND_CONSTANTS[index + 4]
              + words[index + 4];
      h += t1;
      d =
          t1
              + (Integer.rotateRight(e, 2) ^ Integer.rotateRight(e, 13) ^ Integer.rotateRight(e, 22))
              + ((e & f) | (g & (e | f)));
      t1 =
          c
              + (Integer.rotateRight(h, 6) ^ Integer.rotateRight(h, 11) ^ Integer.rotateRight(h, 25))
              + (b ^ (h & (a ^ b)))
              + SHA256_ROUND_CONSTANTS[index + 5]
              + words[index + 5];
      g += t1;
      c =
          t1
              + (Integer.rotateRight(d, 2) ^ Integer.rotateRight(d, 13) ^ Integer.rotateRight(d, 22))
              + ((d & e) | (f & (d | e)));
      t1 =
          b
              + (Integer.rotateRight(g, 6) ^ Integer.rotateRight(g, 11) ^ Integer.rotateRight(g, 25))
              + (a ^ (g & (h ^ a)))
              + SHA256_ROUND_CONSTANTS[index + 6]
              + words[index + 6];
      f += t1;
      b =
          t1
              + (Integer.rotateRight(c, 2) ^ Integer.rotateRight(c, 13) ^ Integer.rotateRight(c, 22))
              + ((c & d) | (e & (c | d)));
      t1 =
          a
              + (Integer.rotateRight(f, 6) ^ Integer.rotateRight(f, 11) ^ Integer.rotateRight(f, 25))
              + (h ^ (f & (g ^ h)))
              + SHA256_ROUND_CONSTANTS[index + 7]
              + words[index + 7];
      e += t1;
      a =
          t1
              + (Integer.rotateRight(b, 2) ^ Integer.rotateRight(b, 13) ^ Integer.rotateRight(b, 22))
              + ((b & c) | (d & (b | c)));
    }
    return new int[] {a, b, c, d, e, f, g, h};
  }

  private static int[] cs64Digest(byte[] data, byte[] digest) {
    int keyA =
        (digest[0] & 0xFF)
            | ((digest[1] & 0xFF) << 8)
            | ((digest[2] & 0xFF) << 16)
            | ((digest[3] & 0xFF) << 24);
    int keyB =
        (digest[4] & 0xFF)
            | ((digest[5] & 0xFF) << 8)
            | ((digest[6] & 0xFF) << 16)
            | ((digest[7] & 0xFF) << 24);
    keyA |= 1;
    keyB |= 1;
    int factorA = keyA * CS64_FACTOR;
    int factorB = keyB * CS64_FACTOR;
    int pairCount = CS64_COEFFICIENTS.length / 2;
    int maxTerms = pairCount + data.length / 2 + 4;
    int[] terms = new int[maxTerms];
    int[] offsets = new int[maxTerms];
    for (int pair = 0; pair < pairCount; pair++) {
      terms[pair] = CS64_COEFFICIENTS[pair * 2] * (pair % 2 == 0 ? factorA : factorB);
      offsets[pair] = CS64_COEFFICIENTS[pair * 2 + 1];
    }
    byte[] padded = new byte[1 + data.length + ((-(data.length + 1)) % 4 + 4) % 4];
    padded[0] = 0;
    System.arraycopy(data, 0, padded, 1, data.length);
    int wordCount = padded.length / 4;
    for (int index = 0; index < wordCount; index++) {
      int base = index * 4;
      int word =
          (padded[base] & 0xFF)
              | ((padded[base + 1] & 0xFF) << 8)
              | ((padded[base + 2] & 0xFF) << 16)
              | ((padded[base + 3] & 0xFF) << 24);
      int slot = pairCount + index;
      terms[slot] = word * (index % 2 == 0 ? keyA : keyB);
      offsets[slot] = rol16(word) * (index % 2 == 0 ? 0xEF0569FB : 0xC31713DB);
      if (index == 0) {
        terms[slot] += CS64_ADJUSTMENT0 * factorA;
        offsets[slot] += CS64_ADJUSTMENT1;
      }
    }
    int termCount = pairCount + wordCount;
    if (termCount % 2 != 0) {
      terms[termCount] = 0;
      offsets[termCount] = 0;
      termCount++;
    }
    int swapAcc = 0;
    int swapLast = 0;
    int state = 0;
    int acc = 0;
    for (int index = 0; index < termCount; index += 2) {
      int x = terms[index];
      int y = terms[index + 1];
      int t = rol16(offsets[index] + x);
      int q = t * 0x76F50F34;
      swapAcc += rol16(q) * 0xC3EFEA97 + q;
      t = rol16(offsets[index + 1] + y);
      q = t * 0x1881CE3C;
      swapLast = rol16(q) * 0x35BD1EC9 + q;
      swapAcc += swapLast;

      state = state * keyA + x;
      state = rol16(state) * 0xCF98B111;
      state = rol16(state) * 0x87085B9F;
      state = rol16(state) * 0x12CEB96D;
      state = rol16(state) * 0x257E1D83;
      acc += state;
      t = state * keyB + y;
      t = rol16(t) * 0xA27416F5;
      t = rol16(t) * 0xD38396FF;
      state = rol16(rol16(t) * 0x7C932B89) * 0xBFA49F69;
      acc += state;
    }
    return new int[] {swapLast ^ state, swapAcc ^ acc};
  }

  private static int rol16(int value) {
    return (value << 16) | (value >>> 16);
  }
}
