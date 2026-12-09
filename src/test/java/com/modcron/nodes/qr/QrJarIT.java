// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The built plugin jar itself (run by the verify phase, after packaging). */
class QrJarIT {
  static Path jar() throws IOException {
    try (Stream<Path> s = Files.list(Path.of("target"))) {
      List<Path> jars =
          s.filter(p -> p.getFileName().toString().matches("modcron-nodes-qr-[^-]+.*\\.jar"))
              .filter(p -> !p.getFileName().toString().matches(".*-(sources|javadoc|tests)\\.jar"))
              .toList();
      assertThat(jars).as("the built jar in target/").hasSize(1);
      return jars.getFirst();
    }
  }

  static String text(JarFile j, String name) throws IOException {
    var e = j.getEntry(name);
    assertThat(e).as(name + " is in the jar").isNotNull();
    try (var in = j.getInputStream(e)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void theLicencesTravelWithTheBinary() throws Exception {
    try (JarFile j = new JarFile(jar().toFile())) {
      assertThat(text(j, "META-INF/LICENSE")).contains("Apache License").contains("Version 2.0");
      assertThat(text(j, "META-INF/LICENSES/ZXing-Apache-2.0.txt"))
          .contains("Apache License")
          .contains("Version 2.0, January 2004");
      assertThat(text(j, "META-INF/NOTICE"))
          .contains("Luumo Factory Limited")
          .contains("ZXing core 3.5.4")
          .contains("Apache License 2.0")
          .contains("META-INF/LICENSES/ZXing-Apache-2.0.txt");
    }
  }

  @Test
  void zxingIsShadedAndRelocatedUnderThePluginsOwnPackage() throws Exception {
    try (JarFile j = new JarFile(jar().toFile())) {
      List<String> names = j.stream().map(e -> e.getName()).toList();
      assertThat(names).noneMatch(n -> n.startsWith("com/google/"));
      assertThat(names).contains("com/modcron/nodes/qr/zxing/qrcode/QRCodeReader.class");
      assertThat(names).contains("com/modcron/nodes/qr/QrMake.class", "com/modcron/nodes/qr/QrRead.class");
      // no other library comes along
      assertThat(names)
          .filteredOn(n -> n.endsWith(".class"))
          .allMatch(n -> n.startsWith("com/modcron/nodes/qr/"));
    }
  }

  @Test
  void theDescriptorNamesThePluginAndLeavesTheNodeApiVersionToTheProcessor() throws Exception {
    try (JarFile j = new JarFile(jar().toFile())) {
      var m = j.getManifest().getMainAttributes();
      assertThat(m.getValue("Modcron-Plugin-Id")).isEqualTo("modcron-nodes-qr");
      assertThat(m.getValue("Modcron-Plugin-Version")).isNotBlank();
      assertThat(m.getValue("Modcron-Plugin-Repository")).isEqualTo("modcron/modcron-nodes-qr");
      assertThat(m.getValue("Modcron-Node-API-Version")).isNull();
      assertThat(text(j, "META-INF/modcron/node-api-version").trim()).isNotBlank();
      assertThat(text(j, "META-INF/modcron/node-types"))
          .contains("com.modcron.nodes.qr.QrMake")
          .contains("com.modcron.nodes.qr.QrRead");
    }
  }
}
