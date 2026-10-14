package com.mythicitems;

import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** One ordered writer; queued saves contain serialized snapshots, never live game state. */
final class StateWriter implements AutoCloseable {
  private final ScheduledThreadPoolExecutor executor;
  private final Consumer<String> write;
  private Consumer<RuntimeException> errors = e -> System.err.println(e.getMessage());
  private ScheduledFuture<?> pending;
  private String latest;
  private boolean closed;
  private long generation;
  private volatile RuntimeException failure;

  StateWriter(Path file) {
    this(snapshot -> atomic(snapshot, file));
  }

  StateWriter(Consumer<String> write) {
    this.write = write;
    executor = new ScheduledThreadPoolExecutor(1, r -> {
      Thread thread = new Thread(r, "MythicItems-state");
      thread.setDaemon(true);
      return thread;
    });
    executor.setRemoveOnCancelPolicy(true);
  }

  synchronized void onError(Consumer<RuntimeException> handler) {
    errors = handler;
  }

  synchronized void queue(String snapshot) {
    if (closed) throw new IllegalStateException("Artifact writer is closed");
    if (failure != null) throw failure;
    latest = snapshot;
    // Do not reset the deadline on each event: continuous activity must still persist.
    if (pending == null) {
      long ticket = ++generation;
      pending = executor.schedule(() -> drain(ticket), 200, TimeUnit.MILLISECONDS);
    }
  }

  private void drain(long ticket) {
    String snapshot;
    synchronized (this) {
      if (ticket != generation) return;
      snapshot = latest;
      latest = null;
      pending = null;
    }
    if (snapshot != null) {
      try {
        persist(snapshot);
      } catch (RuntimeException ignored) {
        // Recorded and reported by persist; the next queue fails rather than hiding data loss.
      }
    }
  }

  void save(String snapshot) {
    Future<?> result;
    synchronized (this) {
      if (closed) throw new IllegalStateException("Artifact writer is closed");
      if (pending != null) pending.cancel(false);
      generation++;
      pending = null;
      latest = null;
      result = executor.submit(() -> persist(snapshot));
    }
    try {
      result.get();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while saving artifact history", ex);
    } catch (ExecutionException ex) {
      if (ex.getCause() instanceof RuntimeException runtime) throw runtime;
      throw new IllegalStateException("Cannot save artifact history", ex.getCause());
    }
  }

  private void persist(String snapshot) {
    try {
      write.accept(snapshot);
      failure = null;
    } catch (RuntimeException ex) {
      failure = ex;
      Consumer<RuntimeException> handler;
      synchronized (this) {
        handler = errors;
      }
      try {
        handler.accept(ex);
      } catch (RuntimeException reportingFailure) {
        ex.addSuppressed(reportingFailure);
      }
      throw ex;
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
    executor.shutdown();
  }

  static void atomic(String snapshot, Path file) {
    try {
      java.nio.file.Files.createDirectories(file.getParent());
      Path temp = file.resolveSibling(file.getFileName() + ".tmp");
      java.nio.file.Files.writeString(temp, snapshot, java.nio.charset.StandardCharsets.UTF_8);
      try {
        java.nio.file.Files.move(temp, file,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
        java.nio.file.Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (java.io.IOException ex) {
      throw new IllegalStateException("Cannot save " + file, ex);
    }
  }
}
