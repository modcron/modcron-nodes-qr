// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import static org.assertj.core.api.Assertions.assertThat;

import com.modcron.node.Attachment;
import com.modcron.node.Message;
import com.modcron.testing.NodeHarness;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class QrMakeTest {
  static NodeHarness make(Map<String, ?> config) {
    return NodeHarness.of(QrMake.class).config(config).start();
  }

  /** Reads a picture back with QR Read at its defaults. */
  static JsonNode readBack(byte[] png, boolean barcodes) {
    try (NodeHarness h =
        NodeHarness.of(QrRead.class)
            .config(Map.of("barcodes", barcodes, "maxMegapixels", 20))
            .start()) {
      h.send(h.message("{}").withAttachment("p.png", "image/png", png));
      return h.next("out").payload().path("qr");
    }
  }

  @Test
  void textFromTheMessageBecomesAPngThatReadsBack() {
    try (NodeHarness h = make(Map.of())) {
      h.send("{\"text\":\"https://example.com/a?b=1\"}");
      Message out = h.next("out");
      Attachment a = out.attachments().get("qr.png");
      assertThat(a.contentType()).isEqualTo("image/png");
      BufferedImage img = Pics.decode(a.copyBytes());
      assertThat(img.getWidth()).isEqualTo(300);
      assertThat(img.getHeight()).isEqualTo(300);
      JsonNode info = out.payload().path("qr");
      assertThat(info.path("name").asString()).isEqualTo("qr.png");
      assertThat(info.path("format").asString()).isEqualTo("png");
      assertThat(info.path("width").asInt()).isEqualTo(300);
      assertThat(info.path("bytes").asLong()).isEqualTo(a.size());
      assertThat(info.path("errorCorrection").asString()).isEqualTo("M");
      assertThat(out.payload().path("text").asString()).isEqualTo("https://example.com/a?b=1"); // kept
      assertThat(readBack(a.copyBytes(), false).path("text").asString())
          .isEqualTo("https://example.com/a?b=1");
    }
  }

  @Test
  void aPngHasTwoColoursAndTheCodeIsCentred() {
    try (NodeHarness h = make(Map.of("size", 400, "foreground", "#003366", "background", "#ffee99"))) {
      h.send("{\"text\":\"colours\"}");
      BufferedImage img = Pics.decode(h.next("out").attachments().get("qr.png").copyBytes());
      assertThat(img.getWidth()).isEqualTo(400);
      java.util.Set<Integer> seen = new java.util.HashSet<>();
      for (int y = 0; y < 400; y++) for (int x = 0; x < 400; x++) seen.add(img.getRGB(x, y) & 0xffffff);
      assertThat(seen).containsExactlyInAnyOrder(0x003366, 0xffee99);
      assertThat(img.getRGB(0, 0) & 0xffffff).isEqualTo(0xffee99); // the margin
      // the same all the way round
      int edge = 0;
      for (int i = 0; i < 400; i++) {
        if ((img.getRGB(i, 0) & 0xffffff) != 0xffee99) edge++;
        if ((img.getRGB(0, i) & 0xffffff) != 0xffee99) edge++;
      }
      assertThat(edge).isZero();
    }
  }

  @Test
  void aShortHexColourAndTheTextAtAPathWork() {
    try (NodeHarness h = make(Map.of("text", "{{payload.n}}", "foreground", "#0af", "background", "FFF"))) {
      h.send("{\"n\":12345}");
      Message out = h.next("out");
      assertThat(readBack(out.attachments().get("qr.png").copyBytes(), false).path("text").asString())
          .isEqualTo("12345");
    }
  }

  @Test
  void everyErrorCorrectionLevelReadsBackAndHigherMeansDenser() {
    int last = 0;
    for (String level : new String[] {"L", "M", "Q", "H"}) {
      try (NodeHarness h = make(Map.of("errorCorrection", level, "size", 600))) {
        h.send("{\"text\":\"The quick brown fox jumps over the lazy dog 0123456789\"}");
        Message out = h.next("out");
        JsonNode info = out.payload().path("qr");
        assertThat(info.path("errorCorrection").asString()).isEqualTo(level);
        assertThat(info.path("squares").asInt()).isGreaterThanOrEqualTo(last);
        last = info.path("squares").asInt();
        assertThat(readBack(out.attachments().get("qr.png").copyBytes(), false).path("text").asString())
            .startsWith("The quick brown fox");
      }
    }
  }

  @Test
  void textWithAccentsAndEmojiReadsBack() {
    try (NodeHarness h = make(Map.of("size", 500))) {
      h.send("{\"text\":\"Crème brûlée 🍮 日本語\"}");
      assertThat(readBack(h.next("out").attachments().get("qr.png").copyBytes(), false).path("text").asString())
          .isEqualTo("Crème brûlée 🍮 日本語");
    }
  }

  @Test
  void aSvgIsADrawingWithTheTwoColours() {
    try (NodeHarness h = make(Map.of("format", "svg", "size", 200, "foreground", "#112233", "fileName", "code-{{payload.id}}.svg"))) {
      h.send("{\"text\":\"vector\",\"id\":7}");
      Message out = h.next("out");
      Attachment a = out.attachments().get("code-7.svg");
      assertThat(a.contentType()).isEqualTo("image/svg+xml");
      String svg = new String(a.copyBytes(), StandardCharsets.UTF_8);
      assertThat(svg)
          .startsWith("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"200\" height=\"200\"")
          .contains("fill=\"#112233\"")
          .contains("fill=\"#ffffff\"")
          .endsWith("</svg>\n");
      assertThat(out.payload().path("qr").path("format").asString()).isEqualTo("svg");
    }
  }

  @Test
  void aSvgAtAnySizeAndAnyMarginIsMade() {
    try (NodeHarness h = make(Map.of("format", "svg", "size", 10, "margin", 0))) {
      h.send("{\"text\":\"tiny\"}");
      assertThat(h.next("out").attachments()).containsKey("qr.svg");
    }
  }

  @Test
  void simulatingDoesTheSameWork() {
    byte[] real;
    byte[] simulated;
    try (NodeHarness h = make(Map.of())) {
      h.send("{\"text\":\"same\"}");
      real = h.next("out").attachments().get("qr.png").copyBytes();
    }
    try (NodeHarness h = NodeHarness.of(QrMake.class).simulating(true).start()) {
      h.send("{\"text\":\"same\"}");
      simulated = h.next("out").attachments().get("qr.png").copyBytes();
    }
    assertThat(simulated).isEqualTo(real);
  }

  // ---- refusals, in words, with the message unchanged

  private static String refusal(Map<String, ?> config, String payload) {
    try (NodeHarness h = make(config)) {
      h.send(payload);
      Message e = h.nextError();
      assertThat(e.attachments()).isEmpty();
      return e.error().what();
    }
  }

  @Test
  void noTextIsRefused() {
    assertThat(refusal(Map.of(), "{\"other\":1}")).isNotBlank().doesNotContain("Exception");
    assertThat(refusal(Map.of("text", "{{payload.t}}"), "{\"t\":\"\"}")).contains("no text");
  }

  @Test
  void aPngTooSmallForTheCodeSaysWhatItNeeds() {
    String what = refusal(Map.of("size", 25), "{\"text\":\"hello world\"}");
    assertThat(what).contains("too small").contains("at least 29 pixels").contains("svg");
  }

  @Test
  void textThatDoesNotFitSaysTheMostItHolds() {
    String big = "x".repeat(3500);
    assertThat(refusal(Map.of("size", 4096), "{\"text\":\"" + big + "\"}"))
        .contains("does not fit")
        .contains("error correction level M")
        .contains("2,300");
    assertThat(refusal(Map.of(), "{\"text\":\"" + "y".repeat(4001) + "\"}")).contains("4,001").contains("at most 4,000");
  }

  @Test
  void aBadColourSizeOrLevelIsRefused() {
    assertThat(refusal(Map.of("errorCorrection", "Z"), "{\"text\":\"a\"}")).contains("L, M, Q or H");
    assertThat(refusal(Map.of("fileName", "a/b.png"), "{\"text\":\"a\"}")).contains("plain name");
  }

  @Test
  void aBadColourOrSizeIsRefusedAtTheDraftCheckInWords() {
    assertThat(org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> make(Map.of("foreground", "red"))).getMessage())
        .contains("Dark colour").contains("hex");
    assertThat(org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> make(Map.of("size", 5000))).getMessage())
        .contains("4,096");
    assertThat(org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> make(Map.of("foreground", "#fff"))).getMessage())
        .contains("the code would not show");
  }

  @Test
  void theLargestPictureIsMadeAndReadsBack() {
    try (NodeHarness h = make(Map.of("size", QrMake.MAX_SIZE))) {
      h.send("{\"text\":\"the biggest\"}");
      Message out = h.next("out");
      BufferedImage img = Pics.decode(out.attachments().get("qr.png").copyBytes());
      assertThat(img.getWidth()).isEqualTo(4096);
      assertThat(readBack(out.attachments().get("qr.png").copyBytes(), false).path("text").asString())
          .isEqualTo("the biggest");
    }
  }
}
