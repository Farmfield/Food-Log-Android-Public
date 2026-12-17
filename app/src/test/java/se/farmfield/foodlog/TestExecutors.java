package se.farmfield.foodlog;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

/** Deterministic executors for lifecycle and background-work tests. */
final class TestExecutors {
    private TestExecutors() { }

    /** Runs every task inline on the calling thread. */
    static final class ImmediateExecutorService extends AbstractExecutorService {
        private volatile boolean shutdown;

        @Override public void shutdown() { shutdown = true; }

        @Override public List<Runnable> shutdownNow() {
            shutdown = true;
            return List.of();
        }

        @Override public boolean isShutdown() { return shutdown; }

        @Override public boolean isTerminated() { return shutdown; }

        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }

        @Override public void execute(Runnable command) { command.run(); }
    }

    /** Queues tasks until the test explicitly runs them. */
    static final class ManualExecutor extends AbstractExecutorService {
        private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
        private boolean shutdown;

        @Override public void shutdown() { shutdown = true; }

        @Override public List<Runnable> shutdownNow() {
            shutdown = true;
            List<Runnable> remaining = List.copyOf(tasks);
            tasks.clear();
            return remaining;
        }

        @Override public boolean isShutdown() { return shutdown; }

        @Override public boolean isTerminated() { return shutdown && tasks.isEmpty(); }

        @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return isTerminated(); }

        @Override public void execute(Runnable command) { tasks.add(command); }

        int pending() { return tasks.size(); }

        void runNext() {
            Runnable task = tasks.poll();
            if (task == null) throw new AssertionError("No queued task");
            task.run();
        }

        void runAll() {
            while (!tasks.isEmpty()) runNext();
        }
    }
}
