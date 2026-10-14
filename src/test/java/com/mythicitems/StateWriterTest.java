package com.mythicitems;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class StateWriterTest {
  @Test
  void coalescesSnapshotsAndWritesOffTheCallerThread() throws Exception {
    var writes = new CopyOnWriteArrayList<String>();
    var thread = new AtomicReference<Thread>();
    var finished = new CountDownLatch(1);
    try (var writer = new StateWriter(snapshot -> {
      thread.set(Thread.currentThread());
      writes.add(snapshot);
      finished.countDown();
    })) {
      writer.queue("older");
      writer.queue("latest");
      assertTrue(finished.await(5, TimeUnit.SECONDS));
      assertEquals(List.of("latest"), writes);
      assertNotSame(Thread.currentThread(), thread.get());
    }
  }

  @Test
  void synchronousSaveCancelsQueuedOlderSnapshot() {
    var writes = new CopyOnWriteArrayList<String>();
    try (var writer = new StateWriter(writes::add)) {
      writer.queue("obsolete");
      writer.save("durable");
      writer.save("barrier");
      assertEquals(List.of("durable", "barrier"), writes);
    }
  }

  @Test
  void queuedSnapshotCannotOvertakeAnInFlightSave() throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var finished = new CountDownLatch(1);
    var writes = new CopyOnWriteArrayList<String>();
    try (var writer = new StateWriter(snapshot -> {
      if (snapshot.equals("first")) {
        entered.countDown();
        try {
          if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
        } catch (InterruptedException ex) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(ex);
        }
      }
      writes.add(snapshot);
      if (snapshot.equals("latest")) finished.countDown();
    })) {
      writer.queue("first");
      assertTrue(entered.await(5, TimeUnit.SECONDS));
      writer.queue("middle");
      writer.queue("latest");
      release.countDown();
      assertTrue(finished.await(5, TimeUnit.SECONDS));
      writer.save("shutdown");
      assertEquals(List.of("first", "latest", "shutdown"), writes);
    } finally {
      release.countDown();
    }
  }

  @Test
  void writeFailuresAreReportedAndSynchronousFlushCanRetry() throws Exception {
    var reported = new CountDownLatch(1);
    var fail = new java.util.concurrent.atomic.AtomicBoolean(true);
    var writes = new CopyOnWriteArrayList<String>();
    try (var writer = new StateWriter(snapshot -> {
      if (fail.get()) throw new IllegalStateException("Disk unavailable");
      writes.add(snapshot);
    })) {
      writer.onError(ex -> reported.countDown());
      writer.queue("failed");
      assertTrue(reported.await(5, TimeUnit.SECONDS));
      assertThrows(IllegalStateException.class, () -> writer.queue("blocked"));
      assertThrows(IllegalStateException.class, () -> writer.save("still unavailable"));
      fail.set(false);
      writer.save("recovered");
      assertEquals(List.of("recovered"), writes);
    }
  }
}
