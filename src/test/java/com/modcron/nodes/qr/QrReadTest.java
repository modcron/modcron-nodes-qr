// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.BarcodeFormat;
import com.modcron.node.Message;
import com.modcron.testing.NodeHarness;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class QrReadTest {
  static final String TEXT = "https://example.com/ticket/8841?x=1";

  static Message with(NodeHarness h, String name, String type, byte[] bytes) {
    return h.message("{\"keep\":1}").withAttachment(name, type, bytes);
  }

  static JsonNode read(Map<String, ?> config, byte[] picture) {
    try (NodeHarness h = NodeHarness.of(QrRead.class).config(config).start()) {
      h.send(with(h, "p.png", "image/png", picture));
      Message out = h.next("out");
      assertThat(out.payload().path("keep").asInt()).isEqualTo(1);
      return out.payload().path("qr");
    }
  }

  static String refusal(Map<String, ?> config, Message m, NodeHarness h) {
    h.send(m);
    return h.nextError().error().what();
  }

  static String refusal(Map<String, ?> config, String name, String type, byte[] bytes) {
    try (NodeHarness h = NodeHarness.of(QrRead.class).config(config).start()) {
      return refusal(config, with(h, name, type, bytes), h);
    }
  }

  @Test
  void aMadeCodeReadsBackWithItsFormat() {
    JsonNode r = read(Map.of(), Pics.qrPng(TEXT, 300));
    assertThat(r.path("found").asBoolean()).isTrue();
    assertThat(r.path("count").asInt()).isEqualTo(1);
    assertThat(r.path("text").asString()).isEqualTo(TEXT);
    assertThat(r.path("format").asString()).isEqualTo("QR_CODE");
    assertThat(r.path("codes").get(0).path("text").asString()).isEqualTo(TEXT);
  }

  @Test
  void aJpegReadsToo() {
    BufferedImage img = Pics.rgb(Pics.decode(Pics.qrPng(TEXT, 300)));
    assertThat(read(Map.of(), Pics.write(img, "jpeg")).path("text").asString()).isEqualTo(TEXT);
  }

  @Test
  void aGreyPngAndAPaletteOfTwoColoursRead() {
    BufferedImage grey = new BufferedImage(300, 300, BufferedImage.TYPE_BYTE_GRAY);
    grey.createGraphics().drawImage(Pics.decode(Pics.qrPng(TEXT, 300)), 0, 0, null);
    assertThat(read(Map.of(), Pics.write(grey, "png")).path("text").asString()).isEqualTo(TEXT);
    // as made by QR Make: one bit a pixel
    assertThat(read(Map.of(), Pics.qrPng(TEXT, 200)).path("text").asString()).isEqualTo(TEXT);
  }

  @Test
  void aCodeWithATransparentBackgroundIsReadOnWhite() {
    BufferedImage img = Pics.transparentBackground(Pics.decode(Pics.qrPng(TEXT, 300)));
    assertThat(img.getColorModel().hasAlpha()).isTrue();
    assertThat(read(Map.of(), Pics.write(img, "png")).path("text").asString()).isEqualTo(TEXT);
  }

  @Test
  void aTurnedCodeIsRead() {
    BufferedImage img = Pics.decode(Pics.qrPng(TEXT, 300));
    for (double deg : new double[] {90, 180, 270, 30, 17, 123}) {
      assertThat(read(Map.of(), Pics.write(Pics.rotated(img, deg), "png")).path("text").asString())
          .as(deg + " degrees")
          .isEqualTo(TEXT);
    }
  }

  @Test
  void aNoisyTurnedCodeIsRead() {
    for (long seed = 1; seed <= 3; seed++) {
      BufferedImage img = Pics.grainy(Pics.rotated(Pics.decode(Pics.qrPng(TEXT, 400)), 25), SIGMA, seed);
      assertThat(read(Map.of(), Pics.write(img, "png")).path("text").asString()).as("seed " + seed).isEqualTo(TEXT);
    }
  }

  static final double SIGMA = Double.parseDouble(System.getProperty("noise", "25"));

  @Test
  void aCodeLightOnDarkIsRead() {
    BufferedImage img = Pics.inverted(Pics.decode(Pics.qrPng(TEXT, 300)));
    assertThat(read(Map.of(), Pics.write(img, "png")).path("text").asString()).isEqualTo(TEXT);
  }

  @Test
  void severalCodesAreAllReadInReadingOrder() {
    BufferedImage a = Pics.decode(Pics.qrPng("first code", 250));
    BufferedImage b = Pics.decode(Pics.qrPng("second code", 250));
    JsonNode r = read(Map.of(), Pics.write(Pics.sideBySide(a, b), "png"));
    assertThat(r.path("count").asInt()).isEqualTo(2);
    assertThat(r.path("codes")).hasSize(2);
    assertThat(r.path("codes").get(0).path("text").asString()).isEqualTo("first code");
    assertThat(r.path("codes").get(1).path("text").asString()).isEqualTo("second code");
    assertThat(r.path("text").asString()).isEqualTo("first code");
  }

  @Test
  void aPictureWithNoCodeIsFoundFalseNotAnError() {
    JsonNode r = read(Map.of(), Pics.write(Pics.noCode(400, 300), "png"));
    assertThat(r.path("found").asBoolean()).isFalse();
    assertThat(r.path("count").asInt()).isZero();
    assertThat(r.path("codes")).isEmpty();
    assertThat(r.has("text")).isFalse();
  }

  @Test
  void barcodesAreReadOnlyWhenAsked() {
    byte[] code128 = Pics.write(Pics.barcode("Modcron-42", BarcodeFormat.CODE_128), "png");
    byte[] ean = Pics.write(Pics.barcode("5901234123457", BarcodeFormat.EAN_13), "png");
    assertThat(read(Map.of(), code128).path("found").asBoolean()).isFalse();
    JsonNode r = read(Map.of("barcodes", true), code128);
    assertThat(r.path("text").asString()).isEqualTo("Modcron-42");
    assertThat(r.path("format").asString()).isEqualTo("CODE_128");
    assertThat(read(Map.of("barcodes", true), ean).path("format").asString()).isEqualTo("EAN_13");
    // on its side
    BufferedImage side = Pics.turnedQuarter(Pics.barcode("Modcron-42", BarcodeFormat.CODE_128));
    assertThat(read(Map.of("barcodes", true), Pics.write(side, "png")).path("text").asString())
        .isEqualTo("Modcron-42");
    // a QR code and a bar code in one picture: both
    BufferedImage both = Pics.sideBySide(Pics.decode(Pics.qrPng("with bars", 250)), Pics.barcode("Modcron-42", BarcodeFormat.CODE_128));
    assertThat(read(Map.of("barcodes", true), Pics.write(both, "png")).path("count").asInt()).isEqualTo(2);
  }

  @Test
  void theNamedAttachmentIsReadAndTheOthersAreLeftAlone() {
    try (NodeHarness h =
        NodeHarness.of(QrRead.class)
            .config(Map.of("attachmentName", "{{payload.which}}", "resultPath", "payload.scan"))
            .start()) {
      Message m =
          h.message("{\"which\":\"b.png\"}")
              .withAttachment("a.png", "image/png", Pics.qrPng("from a", 300))
              .withAttachment("b.png", "image/png", Pics.qrPng("from b", 300));
      h.send(m);
      Message out = h.next("out");
      assertThat(out.payload().path("scan").path("text").asString()).isEqualTo("from b");
      assertThat(out.attachments()).containsKeys("a.png", "b.png");
    }
  }

  @Test
  void withNoNameTheFirstPictureIsReadWhateverItsNameSays() {
    try (NodeHarness h = NodeHarness.of(QrRead.class).start()) {
      Message m =
          h.message("{}")
              .withAttachment("notes.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8))
              .withAttachment("scan.dat", "application/octet-stream", Pics.qrPng("by contents", 300));
      h.send(m);
      assertThat(h.next("out").payload().path("qr").path("text").asString()).isEqualTo("by contents");
    }
  }

  @Test
  void simulatingGivesTheSameAnswer() {
    byte[] png = Pics.qrPng(TEXT, 300);
    try (NodeHarness h = NodeHarness.of(QrRead.class).simulating(true).start()) {
      h.send(with(h, "p.png", "image/png", png));
      assertThat(h.next("out").payload().path("qr").path("text").asString()).isEqualTo(TEXT);
    }
  }

  // ---- refusals, in words

  @Test
  void noAttachmentOrTheWrongNameOrTheWrongKindIsRefusedInWords() {
    try (NodeHarness h = NodeHarness.of(QrRead.class).start()) {
      assertThat(refusal(Map.of(), h.message("{}"), h)).contains("no attachment");
    }
    try (NodeHarness h = NodeHarness.of(QrRead.class).config(Map.of("attachmentName", "x.png")).start()) {
      assertThat(refusal(Map.of(), with(h, "y.png", "image/png", Pics.qrPng("a", 100)), h))
          .contains("no attachment named 'x.png'")
          .contains("y.png");
    }
    String gif = refusal(Map.of(), "p.png", "image/png", "GIF89a....".getBytes(StandardCharsets.US_ASCII));
    assertThat(gif).contains("None of the message's attachments (p.png) is a PNG or JPEG").contains("GIF");
    assertThat(refusal(Map.of("attachmentName", "p.png"), "p.png", "image/png", "just some text, named like a picture".getBytes(StandardCharsets.UTF_8)))
        .contains("'p.png' is not a PNG or JPEG");
  }

  @Test
  void aPictureOverTheSizeLimitIsRefusedNamingTheSetting() {
    // noise does not pack: a PNG of random grey pixels is about as large as its pixels
    BufferedImage img = new BufferedImage(1200, 1000, BufferedImage.TYPE_BYTE_GRAY);
    java.util.Random r = new java.util.Random(1);
    for (int y = 0; y < 1000; y++) for (int x = 0; x < 1200; x++) img.getRaster().setSample(x, y, 0, r.nextInt(256));
    byte[] png = Pics.write(img, "png");
    assertThat(png.length).isGreaterThan(1024 * 1024);
    String what = refusal(Map.of("maxMib", 1), "n.png", "image/png", png);
    assertThat(what).contains("larger than Largest picture (1 MiB)").contains("up to 32");
  }

  @Test
  void aPictureWithTooManyPixelsIsRefusedFromItsHeaderBeforeItIsDecoded() {
    // a plain white 6 megapixel picture packs to a few KiB
    BufferedImage img = new BufferedImage(3000, 2000, BufferedImage.TYPE_BYTE_BINARY);
    byte[] png = Pics.write(img, "png");
    assertThat(png.length).isLessThan(100 * 1024);
    String what = refusal(Map.of(), "w.png", "image/png", png);
    assertThat(what).contains("3,000 by 2,000").contains("6.0 megapixels").contains("Most megapixels (4)");
    // the same picture is read when the setting allows it: no code, and no error
    assertThat(read(Map.of("maxMegapixels", 6), png).path("found").asBoolean()).isFalse();
  }

  @Test
  void aSideOverTheLimitIsRefused() {
    BufferedImage img = new BufferedImage(20_000, 10, BufferedImage.TYPE_BYTE_BINARY);
    assertThat(refusal(Map.of(), "w.png", "image/png", Pics.write(img, "png")))
        .contains("20,000 by 10")
        .contains("no side may pass 16,384");
  }

  @Test
  void aBadSettingIsRefusedAtTheDraftCheck() {
    var e =
        org.junit.jupiter.api.Assertions.assertThrows(
            IllegalStateException.class,
            () -> NodeHarness.of(QrRead.class).config(Map.of("maxMib", 99)).start());
    assertThat(e.getMessage()).contains("Largest picture must be from 1 to 32");
  }
}
