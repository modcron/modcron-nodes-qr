// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.google.zxing.LuminanceSource;

/**
 * A picture as one byte of brightness for each pixel (0 black, 255 white), read in place with no
 * copy. It can be turned a quarter turn, which ZXing does to find upright barcodes.
 */
final class GraySource extends LuminanceSource {
  private final byte[] data;

  GraySource(byte[] data, int width, int height) {
    super(width, height);
    this.data = data;
  }

  @Override
  public byte[] getRow(int y, byte[] row) {
    int w = getWidth();
    byte[] r = row == null || row.length < w ? new byte[w] : row;
    System.arraycopy(data, y * w, r, 0, w);
    return r;
  }

  @Override
  public byte[] getMatrix() {
    return data;
  }

  @Override
  public boolean isRotateSupported() {
    return true;
  }

  @Override
  public LuminanceSource rotateCounterClockwise() {
    int w = getWidth();
    int h = getHeight();
    byte[] turned = new byte[data.length];
    // the pixel at (x, y) goes to (y, w - 1 - x) in a picture h wide and w high
    for (int y = 0; y < h; y++) {
      int from = y * w;
      for (int x = 0; x < w; x++) turned[(w - 1 - x) * h + y] = data[from + x];
    }
    return new GraySource(turned, h, w);
  }

  @Override
  public LuminanceSource rotateCounterClockwise45() {
    throw new UnsupportedOperationException("Rotating by 45 degrees is not supported");
  }
}
