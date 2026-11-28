package com.trifork.itb.plugin;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The Gazelle engines read their schema, value set and stylesheet paths from mutable static fields
 * ({@code ProjectDependencies}) that each validation overwrites, and profiles use different
 * schemas. One validation at a time therefore sets those fields and validates, under this lock.
 * Both engine wrappers share it, because the engines also share static Gazelle helpers.
 */
public final class GazelleEngineLock {

    private static final ReentrantLock LOCK = new ReentrantLock();

    private GazelleEngineLock() {}

    /** Runs {@code work} while no other Gazelle validation runs. */
    public static <T> T exclusively(Supplier<T> work) {
        LOCK.lock();
        try {
            return work.get();
        } finally {
            LOCK.unlock();
        }
    }

    static void lock() {
        LOCK.lock();
    }

    static void unlock() {
        LOCK.unlock();
    }

    static boolean hasWaiters() {
        return LOCK.hasQueuedThreads();
    }
}
