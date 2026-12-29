package dev.arif.minikv.client;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * A pub/sub subscription on its own dedicated connection, created by
 * {@link MinikvClient#subscribe(String...)}.
 *
 * <p>A background daemon thread reads push frames from the server;
 * subscribe/unsubscribe confirmations are consumed internally and
 * {@code message} frames are queued for {@link #poll(Duration)} /
 * {@link #take()}.
 *
 * <p><b>Not thread-safe:</b> use one consumer thread per subscription
 * (calling {@code poll}/{@code take}/{@code unsubscribe} from several
 * threads at once is not supported). {@link #close()} may be called from
 * another thread to stop a blocked {@code take()}.
 */
public final class Subscription implements AutoCloseable {
  private final Connection connection;
  private final BlockingQueue<Message> messages = new LinkedBlockingQueue<>();
  private final BlockingQueue<String> confirmations = new LinkedBlockingQueue<>();
  private final Set<String> channels = new LinkedHashSet<>();
  private volatile boolean closed;
  private volatile MinikvException failure;

  Subscription(Connection connection, String... channels) {
    this.connection = connection;
    Thread reader = new Thread(this::readLoop, "minikv-subscription-reader");
    reader.setDaemon(true);
    reader.start();
    try {
      String[] args = new String[channels.length + 1];
      args[0] = "SUBSCRIBE";
      System.arraycopy(channels, 0, args, 1, channels.length);
      connection.send(args);
      awaitConfirmations(channels.length);
      this.channels.addAll(List.of(channels));
    } catch (IOException e) {
      close();
      throw new MinikvException("subscribe failed: " + e.getMessage(), e);
    } catch (RuntimeException e) {
      close();
      throw e;
    }
  }

  /** Channels currently subscribed on this connection (snapshot). */
  public Set<String> channels() {
    return Set.copyOf(channels);
  }

  public boolean isClosed() {
    return closed;
  }

  /**
   * Wait up to {@code timeout} for the next message; returns {@code null} on
   * timeout (or if the subscription was closed and the queue is drained).
   * A zero/negative timeout returns immediately if no message is queued.
   *
   * @throws MinikvException if the connection failed
   */
  public Message poll(Duration timeout) {
    Objects.requireNonNull(timeout, "timeout");
    Message queued = messages.poll();
    if (queued != null) return queued;
    checkFailure();
    if (closed || timeout.isZero() || timeout.isNegative()) return null;
    try {
      Message message = messages.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (message == null) checkFailure();
      return message;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MinikvException("interrupted while waiting for a message", e);
    }
  }

  /**
   * Block until the next message arrives.
   *
   * @throws MinikvException if the connection failed or the subscription is closed
   */
  public Message take() {
    while (true) {
      Message message = poll(Duration.ofMillis(100));
      if (message != null) return message;
      if (closed) {
        checkFailure();
        throw new MinikvException("subscription is closed");
      }
    }
  }

  /**
   * Unsubscribe from the given channels (all of them when none are named).
   * Messages already queued remain available via {@link #poll(Duration)}.
   */
  public void unsubscribe(String... toRemove) {
    if (closed) throw new MinikvException("subscription is closed");
    List<String> targets = toRemove.length == 0 ? List.copyOf(channels) : List.of(toRemove);
    if (targets.isEmpty()) return;
    String[] args = new String[targets.size() + 1];
    args[0] = "UNSUBSCRIBE";
    for (int i = 0; i < targets.size(); i++) args[i + 1] = targets.get(i);
    try {
      connection.send(args);
      awaitConfirmations(targets.size());
    } catch (IOException e) {
      throw new MinikvException("unsubscribe failed: " + e.getMessage(), e);
    }
    channels.removeAll(targets);
  }

  /** Close the dedicated connection. Idempotent; queued messages stay readable. */
  @Override
  public void close() {
    closed = true;
    connection.close();
  }

  private void checkFailure() {
    MinikvException f = failure;
    if (f != null && messages.isEmpty()) throw f;
  }

  private void awaitConfirmations(int expected) {
    Deque<String> seen = new ArrayDeque<>();
    long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
    while (seen.size() < expected) {
      checkFailure();
      long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
      if (remainingMs <= 0)
        throw new MinikvException("timed out waiting for subscribe confirmation");
      try {
        String confirmation = confirmations.poll(Math.min(remainingMs, 100),
            TimeUnit.MILLISECONDS);
        if (confirmation != null) seen.add(confirmation);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new MinikvException("interrupted while subscribing", e);
      }
    }
  }

  private void readLoop() {
    try {
      while (!closed) {
        Object reply = connection.readReply();
        if (reply instanceof RespCodec.RespError error) throw error.toException();
        if (!(reply instanceof List<?> frame) || frame.isEmpty()
            || !(frame.get(0) instanceof String kind)) {
          throw new MinikvException("protocol error: unexpected push frame: " + reply);
        }
        switch (kind) {
          case "message" -> {
            if (frame.size() == 3)
              messages.add(new Message(String.valueOf(frame.get(1)),
                  frame.get(2) == null ? null : String.valueOf(frame.get(2))));
          }
          case "subscribe", "unsubscribe", "psubscribe", "punsubscribe" ->
              confirmations.add(kind);
          default -> { /* ignore other push frames (e.g. pong) */ }
        }
      }
    } catch (MinikvException e) {
      if (!closed) failure = e;
    } catch (IOException e) {
      if (!closed)
        failure = new MinikvException("subscription connection lost: " + e.getMessage(), e);
    } finally {
      closed = true;
      connection.close();
    }
  }
}
