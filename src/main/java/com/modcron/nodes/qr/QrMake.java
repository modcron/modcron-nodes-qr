// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.encoder.ByteMatrix;
import com.google.zxing.qrcode.encoder.Encoder;
import com.google.zxing.qrcode.encoder.QRCode;
import com.modcron.node.DraftView;
import com.modcron.node.Field;
import com.modcron.node.FieldKind;
import com.modcron.node.MemoryLease;
import com.modcron.node.Message;
import com.modcron.node.NodeError;
import com.modcron.node.NodeHost;
import com.modcron.node.NodeType;
import com.modcron.node.Outputs;
import com.modcron.node.Overloaded;
import com.modcron.node.Path;
import com.modcron.node.Problem;
import com.modcron.node.ProcessNode;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import tools.jackson.databind.node.ObjectNode;

@NodeType(
    id = "qr-make",
    name = "QR Make",
    category = "qr",
    icon = "qrcode",
    simulateSafe = true,
    description =
        "Makes a QR code from text and attaches it to the message as a picture, PNG or SVG. The"
            + " text is the Text field, in which {{path}} takes a value from the message (the"
            + " default {{payload.text}} is the message's text). Size is the picture's width and"
            + " height in pixels (at most 4,096); a PNG is drawn in whole pixels for each square of"
            + " the code, so the code is the largest whole multiple that fits and is centred, and the"
            + " rest is the background colour; a SVG is drawn to scale at any size. Margin is the"
            + " quiet border, in squares (4 is what scanners expect). Error correction L, M, Q or H"
            + " lets a scanner read the code with about 7, 15, 25 or 30 percent of it damaged, and"
            + " a higher level makes a denser code. Colours are two hex values, such as #000000;"
            + " dark on light is read best. The picture is attached under File name (qr.png or"
            + " qr.svg by default) and a short description of it is written at Result path (name,"
            + " format, width, height, bytes, squares, error correction). Goes to the error output in"
            + " words, with the message unchanged: no text; text over 4,000 characters or more than the"
            + " code can hold at that error correction level (the words give the most it holds); a"
            + " PNG size too small for the code, with the size it needs; no working memory for the"
            + " picture (the server says who is using it). It changes nothing outside the message, so"
            + " it is safe to simulate, and a simulated run does all the work.")
public class QrMake implements ProcessNode<QrMake.Config> {
  /** The largest picture side, in pixels. */
  static final int MAX_SIZE = 4096;

  /** The most characters of text. A code holds at most 2,953 bytes, so this is never the limit. */
  static final int MAX_TEXT = 4000;

  static final int MAX_MARGIN = 32;
  static final int DEFAULT_SIZE = 300;
  static final int DEFAULT_MARGIN = 4;
  static final Pattern HEX = Pattern.compile("#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})");

  public record Config(
      @Field(
              label = "Text",
              kind = FieldKind.MULTILINE,
              templates = true,
              defaultValue = "\"{{payload.text}}\"",
              help =
                  "What the code says. {{path}} takes a value from the Modcron message, such as"
                      + " {{payload.url}}; text is used as it is, anything else as JSON. At most 4,000"
                      + " characters, and a code holds less at a higher error correction level"
                      + " (about 2,900 bytes at L).")
          String text,
      @Field(
              label = "Format",
              kind = FieldKind.SELECT,
              options = {"png", "svg"},
              defaultValue = "\"png\"",
              help =
                  "png is a picture of pixels, read by everything. svg is a drawing that stays sharp"
                      + " at any size.")
          String format,
      @Field(
              label = "Size",
              kind = FieldKind.NUMBER,
              defaultValue = "300",
              help =
                  "Width and height of the picture in pixels, 1 to 4,096. A PNG needs at least one"
                      + " pixel for each square of the code and its margin (a short text makes a code of"
                      + " 21 to 33 squares); the error says how many it needs.")
          Integer size,
      @Field(
              label = "Margin",
              kind = FieldKind.NUMBER,
              defaultValue = "4",
              help =
                  "The quiet border around the code, in squares, 0 to 32. Scanners expect 4; less"
                      + " can make a code hard to read.")
          Integer margin,
      @Field(
              label = "Error correction",
              kind = FieldKind.SELECT,
              options = {"L", "M", "Q", "H"},
              defaultValue = "\"M\"",
              help =
                  "How much of the code may be damaged or covered and still be read: L about 7"
                      + " percent, M 15, Q 25, H 30. A higher level makes a denser code.")
          String errorCorrection,
      @Field(
              label = "Dark colour",
              kind = FieldKind.TEXT,
              defaultValue = "\"#000000\"",
              help = "The colour of the squares, as a hex value such as #000000 or #0af.")
          String foreground,
      @Field(
              label = "Light colour",
              kind = FieldKind.TEXT,
              defaultValue = "\"#ffffff\"",
              help =
                  "The background colour, as a hex value such as #ffffff. Most scanners read dark"
                      + " squares on a light background only.")
          String background,
      @Field(
              label = "File name",
              kind = FieldKind.TEXT,
              templates = true,
              help =
                  "The attachment's name. Empty: qr.png or qr.svg. {{path}} takes a value from the"
                      + " Modcron message.")
          String fileName,
      @Field(
              label = "Result path",
              kind = FieldKind.PATH,
              defaultValue = "\"payload.qr\"",
              help =
                  "Where a short description of the picture is written (name, format, width, height,"
                      + " bytes, squares, error correction). Only payload, tags and priority can be"
                      + " written.")
          String resultPath) {}

  @Override
  public Outputs onMessage(Message in, NodeHost<Config> host) throws NodeError {
    Config c = host.config();
    String format = (c.format() == null ? "png" : c.format()).toLowerCase(Locale.ROOT);
    if (!format.equals("png") && !format.equals("svg"))
      throw new NodeError("Format must be png or svg, not '" + c.format() + "'.");
    int size = c.size() == null ? DEFAULT_SIZE : c.size();
    int margin = c.margin() == null ? DEFAULT_MARGIN : c.margin();
    if (size < 1 || size > MAX_SIZE)
      throw new NodeError(
          "Size is " + size + " pixels: it must be from 1 to " + Sizes.count(MAX_SIZE) + ".");
    if (margin < 0 || margin > MAX_MARGIN)
      throw new NodeError("Margin is " + margin + " squares: it must be from 0 to " + MAX_MARGIN + ".");
    ErrorCorrectionLevel level = level(c.errorCorrection());
    int dark = colour("Dark colour", c.foreground(), "#000000");
    int light = colour("Light colour", c.background(), "#ffffff");

    String text = render(c.text() == null ? "{{payload.text}}" : c.text(), in, "Text");
    if (text.isEmpty()) throw new NodeError("There is no text to make a code from: Text is empty.");
    if (text.length() > MAX_TEXT)
      throw new NodeError(
          "Text is "
              + Sizes.count(text.length())
              + " characters: a QR code is made from at most "
              + Sizes.count(MAX_TEXT)
              + ".");

    QRCode code = encode(text, level);
    ByteMatrix modules = code.getMatrix();
    int squares = modules.getWidth();
    int total = squares + 2 * margin;
    boolean svg = format.equals("svg");
    int scale = size / total;
    if (!svg && scale < 1)
      throw new NodeError(
          "A PNG of "
              + size
              + " pixels is too small for this code: it has "
              + squares
              + " squares and a margin of "
              + margin
              + " on each side, which needs at least "
              + total
              + " pixels. Raise Size, lower Margin, shorten the text or lower the error correction"
              + " level, or use svg.");

    String name = name(c.fileName(), in, svg ? "qr.svg" : "qr.png");
    // Working memory first: the pixels (a packed row for each pixel row), a copy while the PNG is
    // compressed, and the result; or the SVG text.
    long rowBytes = (size + 7L) / 8;
    long estimate =
        svg ? 64 * Sizes.KIB + 40L * squares * squares : 3 * rowBytes * size + 256 * Sizes.KIB;
    MemoryLease lease;
    try {
      lease = Memory.reserve(host, estimate);
    } catch (Overloaded e) {
      throw new NodeError(e.getMessage(), e);
    }
    byte[] bytes;
    int width = size;
    int height = size;
    try {
      bytes = svg ? svg(modules, margin, size, dark, light) : png(modules, margin, size, scale, dark, light);
    } catch (IOException e) {
      throw new NodeError("The picture could not be written: " + e.getMessage(), e);
    }
    Message out =
        in.withAttachment(lease.attachment(name, svg ? "image/svg+xml" : "image/png", bytes));
    ObjectNode info = host.json().objectNode();
    info.put("name", name)
        .put("format", format)
        .put("width", width)
        .put("height", height)
        .put("bytes", bytes.length)
        .put("squares", squares)
        .put("errorCorrection", level.name());
    try {
      out = Path.parse(c.resultPath() == null ? "payload.qr" : c.resultPath()).write(out, info);
    } catch (IllegalArgumentException e) {
      throw new NodeError("Result path: " + e.getMessage(), e);
    }
    return Outputs.to("out", out);
  }

  // ------------------------------------------------------------------ the code

  static QRCode encode(String text, ErrorCorrectionLevel level) throws NodeError {
    Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
    // Plain ASCII needs no character set marker (every scanner reads it); anything else is UTF-8,
    // marked as such.
    if (!StandardCharsets.US_ASCII.newEncoder().canEncode(text))
      hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
    try {
      return Encoder.encode(text, level, hints);
    } catch (WriterException e) {
      throw new NodeError(
          "The text does not fit in a QR code at error correction level "
              + level.name()
              + ": "
              + (e.getMessage() == null ? "too much data" : e.getMessage())
              + ". A code holds about "
              + capacity(level)
              + " bytes of text at this level; shorten the text or lower the error correction"
              + " level.",
          e);
    }
  }

  private static String capacity(ErrorCorrectionLevel level) {
    return switch (level) {
      case L -> "2,900";
      case M -> "2,300";
      case Q -> "1,600";
      case H -> "1,200";
    };
  }

  // ------------------------------------------------------------------ the pictures

  /** A PNG with two colours and one bit for each pixel. */
  static byte[] png(ByteMatrix modules, int margin, int size, int scale, int dark, int light)
      throws IOException {
    int squares = modules.getWidth();
    int total = squares + 2 * margin;
    int rowBytes = (size + 7) / 8;
    byte[] pixels = new byte[rowBytes * size];
    int drawn = scale * total;
    int left = (size - drawn) / 2;
    int top = (size - drawn) / 2;
    byte[] row = new byte[rowBytes];
    for (int my = 0; my < squares; my++) {
      java.util.Arrays.fill(row, (byte) 0);
      for (int mx = 0; mx < squares; mx++) {
        if (modules.get(mx, my) != 1) continue;
        int from = left + (margin + mx) * scale;
        for (int x = from; x < from + scale; x++) row[x >> 3] |= (byte) (0x80 >> (x & 7));
      }
      int y0 = top + (margin + my) * scale;
      for (int y = y0; y < y0 + scale; y++) System.arraycopy(row, 0, pixels, y * rowBytes, rowBytes);
    }
    byte[] r = {(byte) (light >> 16), (byte) (dark >> 16)};
    byte[] g = {(byte) (light >> 8), (byte) (dark >> 8)};
    byte[] b = {(byte) light, (byte) dark};
    IndexColorModel palette = new IndexColorModel(1, 2, r, g, b);
    WritableRaster raster =
        WritableRaster.createPackedRaster(new DataBufferByte(pixels, pixels.length), size, size, 1, null);
    BufferedImage image = new BufferedImage(palette, raster, false, null);
    ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, pixels.length / 8));
    ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
    try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(stream);
      writer.write(new IIOImage(image, null, null));
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  /** A SVG: the light background, and the dark squares as one path of runs. */
  static byte[] svg(ByteMatrix modules, int margin, int size, int dark, int light) {
    int squares = modules.getWidth();
    int total = squares + 2 * margin;
    StringBuilder s = new StringBuilder(squares * squares * 4 + 512);
    s.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"")
        .append(size)
        .append("\" height=\"")
        .append(size)
        .append("\" viewBox=\"0 0 ")
        .append(total)
        .append(' ')
        .append(total)
        .append("\" shape-rendering=\"crispEdges\">\n<rect width=\"")
        .append(total)
        .append("\" height=\"")
        .append(total)
        .append("\" fill=\"")
        .append(hex(light))
        .append("\"/>\n<path fill=\"")
        .append(hex(dark))
        .append("\" d=\"");
    for (int y = 0; y < squares; y++) {
      int x = 0;
      while (x < squares) {
        if (modules.get(x, y) != 1) {
          x++;
          continue;
        }
        int start = x;
        while (x < squares && modules.get(x, y) == 1) x++;
        s.append('M').append(margin + start).append(' ').append(margin + y)
            .append('h').append(x - start).append("v1h-").append(x - start).append('z');
      }
    }
    s.append("\"/>\n</svg>\n");
    return s.toString().getBytes(StandardCharsets.UTF_8);
  }

  // ------------------------------------------------------------------ settings

  static ErrorCorrectionLevel level(String name) throws NodeError {
    String n = name == null || name.isBlank() ? "M" : name.trim().toUpperCase(Locale.ROOT);
    return switch (n) {
      case "L" -> ErrorCorrectionLevel.L;
      case "M" -> ErrorCorrectionLevel.M;
      case "Q" -> ErrorCorrectionLevel.Q;
      case "H" -> ErrorCorrectionLevel.H;
      default -> throw new NodeError("Error correction must be L, M, Q or H, not '" + name + "'.");
    };
  }

  /** A colour as 0xRRGGBB. */
  static int colour(String label, String value, String fallback) throws NodeError {
    String v = value == null || value.isBlank() ? fallback : value.trim();
    var m = HEX.matcher(v);
    if (!m.matches())
      throw new NodeError(label + " is '" + value + "': give it as a hex value such as #000000 or #0af.");
    String h = m.group(1);
    if (h.length() == 3)
      h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
    return Integer.parseInt(h, 16);
  }

  static String hex(int rgb) {
    return String.format(Locale.ROOT, "#%06x", rgb);
  }

  private static String render(String template, Message in, String label) throws NodeError {
    try {
      return Path.render(template, in);
    } catch (IllegalArgumentException e) {
      throw new NodeError(label + ": " + e.getMessage(), e);
    }
  }

  private static String name(String template, Message in, String fallback) throws NodeError {
    if (template == null || template.isBlank()) return fallback;
    String n = render(template, in, "File name").trim();
    if (n.isEmpty()) return fallback;
    if (n.length() > 200 || n.contains("/") || n.contains("\\") || n.chars().anyMatch(ch -> ch < 32))
      throw new NodeError(
          "File name must be a plain name of at most 200 characters, with no slash or control"
              + " characters.");
    return n;
  }

  @Override
  public List<Problem> validate(Config c, DraftView draft) {
    List<Problem> problems = new ArrayList<>();
    if (c.size() != null && (c.size() < 1 || c.size() > MAX_SIZE))
      problems.add(Problem.error("size", "Size must be from 1 to " + Sizes.count(MAX_SIZE) + " pixels."));
    if (c.margin() != null && (c.margin() < 0 || c.margin() > MAX_MARGIN))
      problems.add(Problem.error("margin", "Margin must be from 0 to " + MAX_MARGIN + " squares."));
    Integer dark = null;
    Integer light = null;
    try {
      dark = colour("Dark colour", c.foreground(), "#000000");
    } catch (NodeError e) {
      problems.add(Problem.error("foreground", e.getMessage()));
    }
    try {
      light = colour("Light colour", c.background(), "#ffffff");
    } catch (NodeError e) {
      problems.add(Problem.error("background", e.getMessage()));
    }
    if (dark != null && light != null) {
      if (dark.equals(light))
        problems.add(Problem.error("background", "The two colours are the same: the code would not show."));
      else if (luma(dark) > luma(light))
        problems.add(
            Problem.warning(
                "foreground",
                "The squares are lighter than the background: many scanners cannot read an"
                    + " inverted code."));
    }
    for (String[] t : new String[][] {{"text", c.text()}, {"fileName", c.fileName()}}) {
      if (t[1] == null) continue;
      try {
        Path.templatePaths(t[1]);
      } catch (IllegalArgumentException e) {
        problems.add(Problem.error(t[0], e.getMessage()));
      }
    }
    if (c.resultPath() != null && !c.resultPath().isBlank() && !Path.isValid(c.resultPath()))
      problems.add(Problem.error("resultPath", "Result path is not a valid path."));
    return problems;
  }

  private static int luma(int rgb) {
    return 299 * (rgb >> 16 & 255) + 587 * (rgb >> 8 & 255) + 114 * (rgb & 255);
  }
}
