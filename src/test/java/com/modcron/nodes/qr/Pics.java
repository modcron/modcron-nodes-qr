// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.oned.Code128Writer;
import com.google.zxing.oned.EAN13Writer;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Random;
import javax.imageio.ImageIO;

/** Pictures made for the tests: nothing here is read from a file or fetched. */
final class Pics {
  private Pics() {}

  /** A QR code of the text as a PNG, the largest whole multiple of its squares in size pixels. */
  static byte[] qrPng(String text, int size) {
    try {
      var code = QrMake.encode(text, ErrorCorrectionLevel.M);
      int total = code.getMatrix().getWidth() + 8;
      return QrMake.png(code.getMatrix(), 4, size, size / total, 0x000000, 0xffffff);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static BufferedImage decode(byte[] png) {
    try {
      return ImageIO.read(new ByteArrayInputStream(png));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static byte[] write(BufferedImage image, String format) {
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (!ImageIO.write(image, format, out)) throw new IllegalStateException("no writer " + format);
      return out.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static BufferedImage rgb(BufferedImage in) {
    BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.drawImage(in, 0, 0, null);
    g.dispose();
    return out;
  }

  /** The picture turned by degrees on a larger white page, smoothly. */
  static BufferedImage rotated(BufferedImage in, double degrees) {
    int side = (int) (Math.hypot(in.getWidth(), in.getHeight()) * 1.1);
    BufferedImage out = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, side, side);
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    AffineTransform t = new AffineTransform();
    t.translate(side / 2.0, side / 2.0);
    t.rotate(Math.toRadians(degrees));
    t.translate(-in.getWidth() / 2.0, -in.getHeight() / 2.0);
    g.drawImage(in, t, null);
    g.dispose();
    return out;
  }

  /** Grain as in a poor photo: every pixel's brightness moved by a random amount (sigma, of 255). */
  static BufferedImage grainy(BufferedImage in, double sigma, long seed) {
    BufferedImage out = rgb(in);
    Random r = new Random(seed);
    for (int y = 0; y < out.getHeight(); y++)
      for (int x = 0; x < out.getWidth(); x++) {
        int p = out.getRGB(x, y);
        int d = (int) Math.round(r.nextGaussian() * sigma);
        int rr = Math.clamp((p >> 16 & 255) + d, 0, 255);
        int gg = Math.clamp((p >> 8 & 255) + d, 0, 255);
        int bb = Math.clamp((p & 255) + d, 0, 255);
        out.setRGB(x, y, rr << 16 | gg << 8 | bb);
      }
    return out;
  }

  static BufferedImage inverted(BufferedImage in) {
    BufferedImage out = rgb(in);
    for (int y = 0; y < out.getHeight(); y++)
      for (int x = 0; x < out.getWidth(); x++) out.setRGB(x, y, ~out.getRGB(x, y) & 0xffffff);
    return out;
  }

  /** Transparent where the picture is white, as a QR code saved with no background is. */
  static BufferedImage transparentBackground(BufferedImage in) {
    BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
    for (int y = 0; y < in.getHeight(); y++)
      for (int x = 0; x < in.getWidth(); x++) {
        int p = in.getRGB(x, y) & 0xffffff;
        out.setRGB(x, y, p == 0xffffff ? 0x00ffffff : 0xff000000 | p);
      }
    return out;
  }

  /** Several pictures side by side on white, with a gap. */
  static BufferedImage sideBySide(BufferedImage a, BufferedImage b) {
    BufferedImage out =
        new BufferedImage(a.getWidth() + b.getWidth() + 40, Math.max(a.getHeight(), b.getHeight()) + 40, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, out.getWidth(), out.getHeight());
    g.drawImage(a, 10, 20, null);
    g.drawImage(b, a.getWidth() + 30, 20, null);
    g.dispose();
    return out;
  }

  /** A plain picture with nothing in it: a white page with a few grey bars. */
  static BufferedImage noCode(int w, int h) {
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, w, h);
    g.setColor(Color.GRAY);
    for (int y = 10; y < h; y += 40) g.fillRect(10, y, w - 20, 8);
    g.dispose();
    return out;
  }

  /** A bar code, as an image: upright, the bars 3 pixels wide and 80 high, with a white border. */
  static BufferedImage barcode(String text, BarcodeFormat format) {
    BitMatrix m =
        switch (format) {
          case CODE_128 -> new Code128Writer().encode(text, format, 0, 0, null);
          case EAN_13 -> new EAN13Writer().encode(text, format, 0, 0, null);
          default -> throw new IllegalArgumentException(format.name());
        };
    int bar = 3;
    int w = m.getWidth() * bar + 60;
    BufferedImage out = new BufferedImage(w, 140, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = out.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, w, 140);
    g.setColor(Color.BLACK);
    for (int x = 0; x < m.getWidth(); x++) if (m.get(x, 0)) g.fillRect(30 + x * bar, 30, bar, 80);
    g.dispose();
    return out;
  }

  /** Grey static, every pixel random: nothing to find, and a PNG that hardly packs. */
  static BufferedImage staticNoise(int w, int h, long seed) {
    BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
    Random r = new Random(seed);
    byte[] row = new byte[w];
    for (int y = 0; y < h; y++) {
      r.nextBytes(row);
      out.getRaster().setDataElements(0, y, w, 1, row);
    }
    return out;
  }

  static BufferedImage turnedQuarter(BufferedImage in) {
    return rotated(in, 90);
  }
}
