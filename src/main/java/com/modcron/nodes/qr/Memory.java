// SPDX-License-Identifier: Apache-2.0
package com.modcron.nodes.qr;

import com.modcron.node.MemoryLease;
import com.modcron.node.NodeHost;
import com.modcron.node.Overloaded;
import java.time.Duration;

/**
 * Working memory for the picture a node builds or reads. It is asked for before the picture is
 * made, in one reservation (a reservation larger than the server's share is given only to a node
 * that holds nothing else), and waited for a while when other work holds it, so two nodes at once
 * take turns instead of one being refused.
 */
final class Memory {
  /** How long a node waits for memory held by other work (the node's own time limit also ends it). */
  static final Duration WAIT = Duration.ofSeconds(60);

  private Memory() {}

  /**
   * Reserves {@code bytes}. The lease is left open by the caller: a result made from it stays counted
   * until the engine has sent the message, then the engine gives it back.
   *
   * @throws Overloaded in the server's words when there is no room within the wait
   */
  static MemoryLease reserve(NodeHost<?> host, long bytes) throws Overloaded {
    return host.memory().reserve(bytes, WAIT);
  }
}
