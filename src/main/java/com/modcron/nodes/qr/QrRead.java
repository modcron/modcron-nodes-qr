// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.ReaderException;
import com.google.zxing.Result;
import com.google.zxing.ResultPoint;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;
import com.modcron.node.Attachment;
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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.IIOException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

@NodeType(
    id = "qr-read",
    name = "QR Read",
    category = "qr",
    icon = "qrcode",
    simulateSafe = true,
    description =
        "Reads the QR codes in a picture attached to the message and writes what they say. The"
            + " picture is the attachment named at Attachment name, or else the first attachment that"
            + " is a PNG or JPEG (found by its contents, not its name). The result is written at"
            + " Result path (default payload.qr): found (true or false), count, text and format of"
            + " the first code, and codes, a list of {text, format} in reading order, top to bottom,"
            + " for a picture with several. A picture with no code in it is not an error: it goes to"
            + " 'out' with found false and no codes. Codes turned, tilted, noisy or light on dark"
            + " are tried. Also try 1D barcodes adds the common barcodes (EAN, UPC, Code 39, 93 and"
            + " 128, ITF, Codabar), upright or on their side, one barcode to a picture; format says which kind"
            + " was read."
            + " Limits: the picture file is at most Largest picture (8 MiB by default, up to 32),"
            + " and it has at most Most megapixels (4 by default, up to 20) and 16,384 pixels on a"
            + " side, which is read from its header before it is decoded. Goes to the error output in"
            + " words, with the message unchanged: no attachment, or none of the name given; an"
            + " attachment that is not a PNG or JPEG (other kinds, such as GIF, WebP or PDF, are not"
            + " read); a picture that cannot be decoded; a picture over a limit, naming the setting;"
            + " no working memory for the picture (it is reserved first, about one byte for each"
            + " pixel, and the server says who is using the memory). It changes nothing outside the"
            + " message, so it is safe to simulate, and a simulated run does all the work. Text of a"
            + " code is passed on as read: a code from outside is input like any other.")
public class QrRead implements ProcessNode<QrRead.Config> {
  static final int DEFAULT_MAX_MIB = 8;
  static final int HARD_MAX_MIB = 32;
  static final int DEFAULT_MEGAPIXELS = 4;
  static final int HARD_MAX_MEGAPIXELS = 20;
  static final int MAX_SIDE = 16_384;

  /** Pixels decoded at a time from a picture: a strip is at most this many pixels. */
  static final int STRIP_PIXELS = 256 * 1024;

  /** What reading takes besides the brightness of each pixel (the strip, the binarizer, ZXing's). */
  static final long BASE = 2 * Sizes.MIB;

  static final Set<BarcodeFormat> ONE_D =
      EnumSet.of(
          BarcodeFormat.EAN_13,
          BarcodeFormat.EAN_8,
          BarcodeFormat.UPC_A,
          BarcodeFormat.UPC_E,
          BarcodeFormat.CODE_39,
          BarcodeFormat.CODE_93,
          BarcodeFormat.CODE_128,
          BarcodeFormat.ITF,
          BarcodeFormat.CODABAR);

  public record Config(
      @Field(
              label = "Attachment name",
              kind = FieldKind.TEXT,
              templates = true,
              help =
                  "The attachment to read. Empty: the first attachment that is a PNG or JPEG."
                      + " {{path}} takes a value from the Modcron message.")
          String attachmentName,
      @Field(
              label = "Also try 1D barcodes",
              kind = FieldKind.BOOLEAN,
              defaultValue = "false",
              help =
                  "Also read the common barcodes (EAN-13, EAN-8, UPC-A, UPC-E, Code 39, Code 93,"
                      + " Code 128, ITF, Codabar), upright or on their side. Slower, as more has to be"
                      + " tried. Off: only QR codes.")
          Boolean barcodes,
      @Field(
              label = "Largest picture (MiB)",
              kind = FieldKind.NUMBER,
              defaultValue = "8",
              help =
                  "The largest picture file read, in MiB, 1 to 32. A larger one goes to the error"
                      + " output without being decoded.")
          Integer maxMib,
      @Field(
              label = "Most megapixels",
              kind = FieldKind.NUMBER,
              defaultValue = "4",
              help =
                  "The most pixels a picture may have (width times height), in millions, 1 to 20."
                      + " It is read from the picture's header; a larger one goes to the error"
                      + " output without being decoded. A server with little memory may refuse a"
                      + " large one when other work holds the memory.")
          Integer maxMegapixels,
      @Field(
              label = "Result path",
              kind = FieldKind.PATH,
              defaultValue = "\"payload.qr\"",
              help =
                  "Where the result is written: found, count, text, format and codes. Only"
                      + " payload, tags and priority can be written.")
          String resultPath) {}

  /** One code read. */
  record Code(String text, String format, float x, float y) {}

  @Override
  public Outputs onMessage(Message in, NodeHost<Config> host) throws NodeError {
    Config c = host.config();
    int maxMib = c.maxMib() == null ? DEFAULT_MAX_MIB : c.maxMib();
    int maxMp = c.maxMegapixels() == null ? DEFAULT_MEGAPIXELS : c.maxMegapixels();
    boolean barcodes = c.barcodes() != null && c.barcodes();
    if (maxMib < 1 || maxMib > HARD_MAX_MIB)
      throw new NodeError("Largest picture is " + maxMib + " MiB: it must be from 1 to " + HARD_MAX_MIB + ".");
    if (maxMp < 1 || maxMp > HARD_MAX_MEGAPIXELS)
      throw new NodeError(
          "Most megapixels is " + maxMp + ": it must be from 1 to " + HARD_MAX_MEGAPIXELS + ".");

    Attachment picture = pick(in, c.attachmentName());
    long limit = maxMib * Sizes.MIB;
    if (picture.size() > limit)
      throw new NodeError(
          "The picture '"
              + picture.name()
              + "' is "
              + Sizes.bytes(picture.size())
              + ", larger than Largest picture ("
              + maxMib
              + " MiB). Raise that setting (up to "
              + HARD_MAX_MIB
              + " MiB) or send a smaller picture.");
    byte[] bytes = picture.bytesDoNotModify();
    String kind = kind(bytes);
    if (kind == null)
      throw new NodeError(
          "The attachment '"
              + picture.name()
              + "' is not a PNG or JPEG picture (it is read by its contents, whatever its name or"
              + " type says). Other kinds, such as GIF, WebP, BMP or PDF, are not read.");

    List<Code> codes;
    ImageReader reader = ImageIO.getImageReadersByFormatName(kind).next();
    try (MemoryCacheImageInputStream stream =
        new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
      reader.setInput(stream, true, true);
      int width;
      int height;
      try {
        // Only the header is read here.
        width = reader.getWidth(0);
        height = reader.getHeight(0);
      } catch (IOException | RuntimeException e) {
        throw new NodeError(
            "The picture '" + picture.name() + "' could not be read as a " + kind.toUpperCase() + ": " + why(e), e);
      }
      long pixels = (long) width * height;
      if (width > MAX_SIDE || height > MAX_SIDE)
        throw new NodeError(
            "The picture '"
                + picture.name()
                + "' is "
                + Sizes.count(width)
                + " by "
                + Sizes.count(height)
                + " pixels: no side may pass "
                + Sizes.count(MAX_SIDE)
                + ". Send a smaller picture.");
      if (pixels > maxMp * 1_000_000L)
        throw new NodeError(
            "The picture '"
                + picture.name()
                + "' is "
                + Sizes.count(width)
                + " by "
                + Sizes.count(height)
                + " pixels ("
                + String.format("%.1f", pixels / 1e6)
                + " megapixels), more than Most megapixels ("
                + maxMp
                + "). Raise that setting (up to "
                + HARD_MAX_MEGAPIXELS
                + ") or send a smaller picture.");

      // Working memory is asked for before anything is decoded: a brightness byte for each pixel,
      // another for the inverted copy (and the turned one for barcodes), and the working buffers.
      long estimate = pixels * (barcodes ? 3 : 2) + pixels / 4 + BASE;
      MemoryLease lease;
      try {
        lease = Memory.reserve(host, estimate);
      } catch (Overloaded e) {
        throw new NodeError(e.getMessage(), e);
      }
      try {
        byte[] gray = brightness(reader, width, height, picture.name());
        codes = decode(new GraySource(gray, width, height), barcodes);
      } finally {
        lease.close();
      }
    } catch (IOException e) {
      throw new NodeError("The picture '" + picture.name() + "' could not be read: " + why(e), e);
    } finally {
      reader.dispose();
    }

    ObjectNode result = host.json().objectNode();
    result.put("found", !codes.isEmpty()).put("count", codes.size());
    if (!codes.isEmpty()) {
      result.put("text", codes.getFirst().text()).put("format", codes.getFirst().format());
    }
    ArrayNode list = result.putArray("codes");
    for (Code code : codes) list.addObject().put("text", code.text()).put("format", code.format());
    try {
      return Outputs.to(
          "out",
          Path.parse(c.resultPath() == null ? "payload.qr" : c.resultPath()).write(in, result));
    } catch (IllegalArgumentException e) {
      throw new NodeError("Result path: " + e.getMessage(), e);
    }
  }

  // ------------------------------------------------------------------ the picture

  private static Attachment pick(Message in, String template) throws NodeError {
    Map<String, Attachment> all = in.attachments();
    String name;
    try {
      name = template == null || template.isBlank() ? "" : Path.render(template, in).trim();
    } catch (IllegalArgumentException e) {
      throw new NodeError("Attachment name: " + e.getMessage(), e);
    }
    if (!name.isEmpty()) {
      Attachment a = all.get(name);
      if (a == null)
        throw new NodeError(
            "The message has no attachment named '"
                + name
                + "'"
                + (all.isEmpty() ? " (it has no attachments)." : "; it has: " + String.join(", ", all.keySet()) + "."));
      return a;
    }
    if (all.isEmpty())
      throw new NodeError("The message has no attachment: there is no picture to read.");
    for (Attachment a : all.values()) {
      if (kind(a) != null) return a;
    }
    throw new NodeError(
        "None of the message's attachments ("
            + String.join(", ", all.keySet())
            + ") is a PNG or JPEG picture (they are read by their contents, whatever their names or"
            + " types say). Other kinds, such as GIF, WebP, BMP or PDF, are not read.");
  }

  private static String kind(Attachment a) {
    // Only the first bytes are looked at; a large attachment is not copied.
    if (a.size() < 4) return null;
    var buffer = a.asReadOnlyBuffer();
    byte[] head = new byte[4];
    buffer.get(head);
    return kind(head);
  }

  /** "png" or "jpeg" from the first bytes, else null. */
  static String kind(byte[] b) {
    if (b.length >= 4 && (b[0] & 255) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "png";
    if (b.length >= 3 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8 && (b[2] & 255) == 0xFF)
      return "jpeg";
    return null;
  }

  /**
   * The brightness of every pixel, read a strip of rows at a time so the picture is never held in
   * full colour. Transparent parts count as white, as a viewer shows them on a page.
   */
  private static byte[] brightness(ImageReader reader, int width, int height, String name)
      throws NodeError, IOException {
    byte[] gray = new byte[width * height];
    int rows = Math.max(1, STRIP_PIXELS / width);
    int[] line = new int[width];
    for (int top = 0; top < height; top += rows) {
      int n = Math.min(rows, height - top);
      ImageReadParam param = reader.getDefaultReadParam();
      param.setSourceRegion(new java.awt.Rectangle(0, top, width, n));
      BufferedImage strip;
      try {
        strip = reader.read(0, param);
      } catch (IIOException | RuntimeException e) {
        throw new NodeError("The picture '" + name + "' could not be decoded: " + why(e), e);
      }
      for (int y = 0; y < strip.getHeight(); y++) {
        strip.getRGB(0, y, width, 1, line, 0, width);
        int at = (top + y) * width;
        for (int x = 0; x < width; x++) gray[at + x] = (byte) luminance(line[x]);
      }
      strip.flush();
    }
    return gray;
  }

  /** Brightness 0 to 255 of an ARGB pixel shown on white. */
  static int luminance(int argb) {
    int a = argb >>> 24;
    int r = argb >> 16 & 255;
    int g = argb >> 8 & 255;
    int b = argb & 255;
    if (a != 255) {
      r = (r * a + 255 * (255 - a)) / 255;
      g = (g * a + 255 * (255 - a)) / 255;
      b = (b * a + 255 * (255 - a)) / 255;
    }
    return (r * 299 + g * 587 + b * 114) / 1000;
  }

  private static String why(Exception e) {
    String m = e.getMessage();
    return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
  }

  // ------------------------------------------------------------------ the codes

  static List<Code> decode(LuminanceSource source, boolean barcodes) {
    Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
    List<Code> codes = decodeOnce(source, hints, barcodes);
    if (codes.isEmpty()) {
      // light on dark
      codes = decodeOnce(source.invert(), hints, barcodes);
    }
    codes.sort(Comparator.comparingDouble(Code::y).thenComparingDouble(Code::x));
    return codes;
  }

  private static List<Code> decodeOnce(
      LuminanceSource source, Map<DecodeHintType, Object> hints, boolean barcodes) {
    BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(source));
    List<Code> codes = new ArrayList<>();
    try {
      // every QR code in the picture
      hints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE));
      for (Result r : new QRCodeMultiReader().decodeMultiple(bitmap, hints)) codes.add(code(r));
    } catch (ReaderException e) {
      // none: not an error
    }
    if (barcodes) {
      try {
        // one barcode (ZXing's reader of several cuts the picture into pieces, which copies it)
        hints.put(DecodeHintType.POSSIBLE_FORMATS, ONE_D);
        codes.add(code(new MultiFormatReader().decode(bitmap, hints)));
      } catch (ReaderException e) {
        // none: not an error
      }
    }
    return codes;
  }

  private static Code code(Result r) {
    ResultPoint[] p = r.getResultPoints();
    float x = p == null || p.length == 0 ? 0 : p[0].getX();
    float y = p == null || p.length == 0 ? 0 : p[0].getY();
    return new Code(r.getText(), r.getBarcodeFormat().name(), x, y);
  }

  // ------------------------------------------------------------------ the form

  @Override
  public List<Problem> validate(Config c, DraftView draft) {
    List<Problem> problems = new ArrayList<>();
    if (c.maxMib() != null && (c.maxMib() < 1 || c.maxMib() > HARD_MAX_MIB))
      problems.add(Problem.error("maxMib", "Largest picture must be from 1 to " + HARD_MAX_MIB + " MiB."));
    if (c.maxMegapixels() != null && (c.maxMegapixels() < 1 || c.maxMegapixels() > HARD_MAX_MEGAPIXELS))
      problems.add(
          Problem.error("maxMegapixels", "Most megapixels must be from 1 to " + HARD_MAX_MEGAPIXELS + "."));
    if (c.attachmentName() != null) {
      try {
        Path.templatePaths(c.attachmentName());
      } catch (IllegalArgumentException e) {
        problems.add(Problem.error("attachmentName", e.getMessage()));
      }
    }
    if (c.resultPath() != null && !c.resultPath().isBlank() && !Path.isValid(c.resultPath()))
      problems.add(Problem.error("resultPath", "Result path is not a valid path."));
    return problems;
  }
}
