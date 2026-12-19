// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import static org.assertj.core.api.Assertions.assertThat;

import com.modcron.engine.Engine;
import com.modcron.engine.NodeTypeInfo;
import com.modcron.node.Configs;
import com.modcron.node.Problem;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** What the configuration window and bots see of this plugin's types, and their draft checks. */
class CatalogueTest {
  static List<NodeTypeInfo> load() {
    Engine engine =
        Engine.builder().classPathNodeTypes(false).nodeTypes(QrMake.class, QrRead.class).build();
    engine.start();
    try {
      return engine.monitor().nodeTypes();
    } finally {
      engine.shutdown(java.time.Duration.ZERO);
    }
  }

  @Test
  void everyTypeIsDescribedAndEveryFieldHasHelp() {
    List<NodeTypeInfo> types = load();
    assertThat(types).extracting(NodeTypeInfo::id).containsExactlyInAnyOrder("qr-make", "qr-read");
    for (NodeTypeInfo t : types) {
      assertThat(t.category()).as(t.id()).isEqualTo("qr");
      assertThat(t.icon()).as(t.id()).isEqualTo("qrcode");
      assertThat(t.description()).as(t.id()).contains("safe to simulate").doesNotContain("not safe");
      assertThat(t.description()).as(t.id()).contains("error output");
      assertThat(t.simulateSafe()).as(t.id()).isTrue();
      for (var f : t.fields()) {
        assertThat(f.label()).as(t.id() + "." + f.name()).isNotBlank();
        assertThat(f.help()).as(t.id() + "." + f.name()).isNotBlank();
        if (f.templates())
          assertThat(f.help()).as(t.id() + "." + f.name() + " says {{path}}").contains("{{path}}");
      }
    }
  }

  @Test
  void theWordsAreTheGlossarys() {
    // "simulate", never "test run" or "preview"; a picture, not an image, in texts for people
    for (NodeTypeInfo t : load()) {
      String all = t.description() + t.fields().stream().map(f -> f.label() + f.help()).reduce("", String::concat);
      assertThat(all.toLowerCase()).as(t.id()).doesNotContain("test run").doesNotContain("preview");
      assertThat(all.toLowerCase()).as(t.id()).doesNotContainPattern("\\bimages?\\b");
    }
  }

  @Test
  void theFormsOffer() {
    NodeTypeInfo make = load().stream().filter(t -> t.id().equals("qr-make")).findFirst().get();
    var level = make.fields().stream().filter(f -> f.name().equals("errorCorrection")).findFirst().get();
    assertThat(level.kind()).isEqualTo("select");
    assertThat(level.options()).containsExactly("L", "M", "Q", "H");
    var format = make.fields().stream().filter(f -> f.name().equals("format")).findFirst().get();
    assertThat(format.options()).containsExactly("png", "svg");
    NodeTypeInfo read = load().stream().filter(t -> t.id().equals("qr-read")).findFirst().get();
    assertThat(read.fields().stream().map(f -> f.label()))
        .contains("Also try 1D barcodes", "Largest picture (MB)", "Most megapixels");
  }

  @Test
  void theDraftCheckSaysWhatCannotWorkAndWhatProbablyIsAMistake() {
    QrMake make = new QrMake();
    QrMake.Config ok = Configs.defaults(QrMake.Config.class);
    assertThat(make.validate(ok, null)).isEmpty();
    var inverted = Configs.build(QrMake.Config.class, Map.of("foreground", "#ffffff", "background", "#000000"));
    assertThat(make.validate(inverted, null)).singleElement().satisfies(p -> {
      assertThat(p.severity().name()).isEqualToIgnoringCase("warning");
      assertThat(p.field()).isEqualTo("foreground");
    });
    var same = Configs.build(QrMake.Config.class, Map.of("foreground", "#3399ff", "background", "#39f"));
    assertThat(make.validate(same, null)).extracting(Problem::field).containsExactly("background");
    var bad = Configs.build(QrMake.Config.class, Map.of("size", 0, "margin", 99, "text", "{{payload.", "resultPath", "payload..x"));
    assertThat(make.validate(bad, null)).extracting(Problem::field).contains("size", "margin", "resultPath");
  }

  @Test
  void sizesAreSaidInMbAndKbNeverMibOrKib() {
    for (NodeTypeInfo t : load()) {
      org.assertj.core.api.Assertions.assertThat(String.valueOf(t.description()))
          .as(t.id())
          .doesNotContainPattern("[KMG]iB");
      unitsOf(t.id(), t.fields());
    }
  }

  private static void unitsOf(String where, java.util.List<com.modcron.engine.FieldInfo> fields) {
    if (fields == null) {
      return;
    }
    for (var f : fields) {
      org.assertj.core.api.Assertions.assertThat(f.label() + " / " + f.help())
          .as(where + "." + f.name())
          .doesNotContainPattern("[KMG]iB");
      unitsOf(where + "." + f.name(), f.fields());
    }
  }
}
