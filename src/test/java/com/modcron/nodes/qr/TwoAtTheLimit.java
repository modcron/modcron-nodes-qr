// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.modcron.kit.testing.SmallServer;
import com.modcron.node.Field;
import com.modcron.node.Message;
import com.modcron.node.NodeHost;
import com.modcron.node.NodeType;
import com.modcron.node.Outputs;
import com.modcron.node.ProcessNode;
import com.modcron.node.TriggerHost;
import com.modcron.node.TriggerNode;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tools.jackson.databind.node.ObjectNode;

/**
 * The limit test's work, run by {@link LimitTest} in a JVM of its own at 128 MB, the smallest
 * server: in a real engine with working memory sized as a server sizes it ({@link SmallServer}),
 * all at once: QR Read of a 4 megapixel picture at its defaults, QR Read of the same with 1D
 * barcodes on, QR Make at its largest (4,096 pixels), and QR Read of a 20 megapixel picture, the
 * most its setting allows, and QR Read of 4 megapixels of grey static with 1D barcodes on (nothing
 * to find, the slowest search). Each must end in a result or a refusal in words about memory, never an
 * exit; the first three, which fit the server's memory one after another, must give their results
 * (a node waits for memory held by another). Exits 0 when so, 1 otherwise.
 */
public final class TwoAtTheLimit {
  static final String TEXT = "https://example.com/limit";

  private TwoAtTheLimit() {}

  /** Sends one Modcron message at start: a picture to read, or the text to make a code from. */
  @NodeType(id = "qr-limit-source", name = "Source", category = "triggers")
  public static class Source implements TriggerNode<Source.Config> {
    public record Config(@Field String kind) {}

    @Override
    public void start(TriggerHost<Config> host) {
      ObjectNode p = host.json().objectNode().put("case", host.config().kind());
      Message m = host.newMessage(p);
      switch (host.config().kind()) {
        case "pic4" -> m = m.withAttachment("p.png", "image/png", Pics.qrPng(TEXT, 2000));
        case "noise4" -> m = m.withAttachment("p.png", "image/png", Pics.write(Pics.staticNoise(2000, 2000, 3), "png"));
        case "pic20" -> m = m.withAttachment("p.png", "image/png", Pics.qrPng(TEXT, 4472));
        default -> p.put("text", TEXT);
      }
      Message send = m;
      Thread.ofVirtual().start(() -> host.emit("out", send));
    }
  }

  /** Puts an error's words in the payload, for the sink, which keeps payloads only. */
  @NodeType(id = "qr-limit-words", name = "Words", category = "general")
  public static class Words implements ProcessNode<Words.Config> {
    public record Config(@Field String note) {}

    @Override
    public Outputs onMessage(Message in, NodeHost<Config> host) {
      String what = in.error() == null ? "(no error)" : in.error().what();
      ObjectNode p = host.json().objectNode();
      p.put("case", in.payload().path("case").asString());
      p.put("refused", what);
      return Outputs.to("out", in.withPayload(p));
    }
  }

  public static void main(String[] args) throws Exception {
    System.out.println("Heap: " + (Runtime.getRuntime().maxMemory() >> 20) + " MB");
    boolean ok = true;
    try (SmallServer server =
        SmallServer.start(QrMake.class, QrRead.class, Source.class, Words.class)) {
      System.out.println("Working memory: " + (server.workBytes() >> 20) + " MiB");
      List<String[]> cases =
          List.of(
              new String[] {"A", "pic4", "qr-read", "{}"},
              new String[] {"B", "pic4", "qr-read", "{\"barcodes\":true}"},
              new String[] {"C", "text", "qr-make", "{\"size\":4096}"},
              new String[] {"D", "pic20", "qr-read", "{\"maxMegapixels\":20}"},
              new String[] {"E", "noise4", "qr-read", "{\"barcodes\":true}"});
      for (String[] c : cases) {
        String id = c[0];
        server.node("src" + id, "qr-limit-source", Map.of("kind", c[1]));
        @SuppressWarnings("unchecked")
        Map<String, Object> config =
            new tools.jackson.databind.ObjectMapper().readValue(c[3], Map.class);
        server.node("n" + id, c[2], config);
        server.node("w" + id, "qr-limit-words", Map.of());
        server.wire("src" + id, "out", "n" + id).toSink("n" + id, "out");
        server.wire("n" + id, "error", "w" + id).toSink("w" + id, "out");
      }
      server.deploy(); // all start at once
      server.awaitArrived(cases.size(), Duration.ofSeconds(240));
      for (SmallServer.Arrived a : server.arrived()) {
        String id = a.payload().path("case").asString(); // text: QR Make; pic4: reads; pic20: the largest
        boolean mustWork = !id.equals("pic20");
        if (a.payload().has("refused")) {
          String what = a.payload().path("refused").asString();
          boolean words = what.toLowerCase(Locale.ROOT).contains("memory");
          System.out.println(id + ": refused in words: " + what);
          if (!words || mustWork) ok = false;
        } else if (id.equals("text")) {
          Long size = a.attachments().get("qr.png");
          System.out.println(id + ": made a PNG of " + size + " bytes");
          ok &= size != null && size > 0;
        } else if (id.equals("noise4")) {
          boolean none = !a.payload().path("qr").path("found").asBoolean(true);
          System.out.println(id + ": " + (none ? "found no code, as it should" : "FOUND A CODE IN STATIC"));
          ok &= none;
        } else {
          boolean found = a.payload().path("qr").path("text").asString().equals(TEXT);
          System.out.println(id + ": read " + (found ? "the text" : "NOTHING"));
          ok &= found;
        }
      }
      ok &= server.arrived().size() == cases.size();
      System.out.println("Arrived: " + server.arrived().size() + " of " + cases.size());
    }
    System.exit(ok ? 0 : 1);
  }
}
