// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import static org.assertj.core.api.Assertions.assertThat;

import com.modcron.kit.testing.SmallHeap;
import org.junit.jupiter.api.Test;

/**
 * The limit test: on the smallest server (a 128 MB heap, working memory as a server sizes it), QR
 * Read at the largest picture its settings allow and QR Make at its largest, at once, end in a
 * result or a refusal in words about memory, never an exit.
 */
class LimitTest {

  @Test
  void readsAndAMakeAtTheirLimitsAtOnceOnA128MbHeap() throws Exception {
    SmallHeap.Result r = SmallHeap.run(TwoAtTheLimit.class);
    System.out.println(r.output());
    assertThat(r.outOfMemory()).as(r.output()).isFalse();
    assertThat(r.exitCode()).as(r.output()).isZero();
  }
}
