// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import java.util.Locale;

/** Sizes and counts in words, for the error output. */
final class Sizes {
  static final long KIB = 1024;
  static final long MIB = 1024 * KIB;

  private Sizes() {}

  /** 512 bytes, 64 KiB, 16 MiB: whole numbers without a fraction. */
  static String bytes(long n) {
    if (n < KIB) return n + (n == 1 ? " byte" : " bytes");
    if (n < MIB) return unit(n, KIB, "KiB");
    return unit(n, MIB, "MiB");
  }

  private static String unit(long n, long size, String name) {
    if (n % size == 0) return (n / size) + " " + name;
    return String.format(Locale.ROOT, "%.1f %s", n / (double) size, name);
  }

  /** 4,000,000 */
  static String count(long n) {
    return String.format(Locale.ROOT, "%,d", n);
  }
}
