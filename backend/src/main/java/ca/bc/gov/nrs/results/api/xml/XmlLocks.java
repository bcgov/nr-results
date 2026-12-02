package ca.bc.gov.nrs.results.api.xml;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import org.springframework.stereotype.Component;

/**
 * Cluster-wide mutual exclusion over ShedLock ({@link XmlShedLockConfiguration}): {@link #await} waits for a lock
 * (polling), {@link #tryRun} runs only if the lock is free. A JVM lock in front avoids polling between threads of
 * one pod.
 */
@Component
public class XmlLocks {

  private static final Duration POLL = Duration.ofMillis(200);

  private final LockingTaskExecutor executor;
  private final Map<String, ReentrantLock> local = new ConcurrentHashMap<>();

  public XmlLocks(LockingTaskExecutor executor) {
    this.executor = executor;
  }

  /** The lock could not be taken in time. */
  public static class LockBusyException extends RuntimeException {
    public LockBusyException(String name) {
      super("Lock " + name + " is busy; try again.");
    }
  }

  /**
   * Runs {@code task} holding lock {@code name} (held at most {@code atMostFor}), waiting up to {@code waitFor}.
   *
   * @throws LockBusyException when the lock stays taken
   */
  public <T> T await(String name, Duration atMostFor, Duration waitFor, Supplier<T> task) {
    Instant deadline = Instant.now().plus(waitFor);
    ReentrantLock jvm = local.computeIfAbsent(name, k -> new ReentrantLock());
    try {
      if (!jvm.tryLock(waitFor.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS)) {
        throw new LockBusyException(name);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new LockBusyException(name);
    }
    try {
      while (true) {
        LockingTaskExecutor.TaskResult<T> r = run(name, atMostFor, task);
        if (r.wasExecuted()) return r.getResult();
        if (Instant.now().isAfter(deadline)) throw new LockBusyException(name);
        try {
          Thread.sleep(POLL.toMillis());
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new LockBusyException(name);
        }
      }
    } finally {
      jvm.unlock();
    }
  }

  /** Runs {@code task} if lock {@code name} is free; returns false when another pod or thread holds it. */
  public boolean tryRun(String name, Duration atMostFor, Runnable task) {
    ReentrantLock jvm = local.computeIfAbsent(name, k -> new ReentrantLock());
    if (!jvm.tryLock()) return false;
    try {
      return run(name, atMostFor, () -> {
        task.run();
        return Boolean.TRUE;
      }).wasExecuted();
    } finally {
      jvm.unlock();
    }
  }

  private <T> LockingTaskExecutor.TaskResult<T> run(String name, Duration atMostFor, Supplier<T> task) {
    try {
      return executor.executeWithLock((LockingTaskExecutor.TaskWithResult<T>) task::get,
          new LockConfiguration(Instant.now(), name, atMostFor, Duration.ZERO));
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable t) {
      throw new IllegalStateException(t);
    }
  }
}
