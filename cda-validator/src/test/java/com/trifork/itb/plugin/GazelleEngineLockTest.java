package com.trifork.itb.plugin;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.ihe.gazelle.IHEPaths;
import org.junit.jupiter.api.Test;

/** Per-request Gazelle state (ProjectDependencies) is only written while holding the lock. */
class GazelleEngineLockTest {

    private static final String RESOURCES = Path.of("src/main/resources").toAbsolutePath() + "/";

    private static IHEPaths paths(String schema) {
        return new IHEPaths(
                RESOURCES + schema,
                RESOURCES + "gazelle/ihe/valueSets",
                RESOURCES + "gazelle/ihe/mbvalidatorDetailedResult.xsl");
    }

    @Test
    void workRunsOneAtATime() throws Exception {
        AtomicInteger running = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 32; i++) {
                int value = i;
                results.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return GazelleEngineLock.exclusively(
                                            () -> {
                                                maximum.accumulateAndGet(
                                                        running.incrementAndGet(), Math::max);
                                                Thread.onSpinWait();
                                                running.decrementAndGet();
                                                return value;
                                            });
                                }));
            }
            start.countDown();
            for (int i = 0; i < results.size(); i++)
                assertEquals(i, results.get(i).get(30, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, maximum.get());
    }

    @Test
    void bothWrappersSetTheirPathsOnlyUnderTheLock() throws Exception {
        assertWaitsForLock(
                () ->
                        net.ihe.gazelle.cdabasic.validator.MicroDocumentValidationWrapper.validate(
                                "<x/>", paths("gazelle/ihe/xsd/CDA.xsd")),
                () -> net.ihe.gazelle.cdabasic.utils.ProjectDependencies.CDA_XSD,
                v -> net.ihe.gazelle.cdabasic.utils.ProjectDependencies.CDA_XSD = v,
                RESOURCES + "gazelle/ihe/xsd/CDA.xsd");
        assertWaitsForLock(
                () ->
                        net.ihe.gazelle.assembler.ccdav21.MicroDocumentValidationWrapper.validate(
                                "<x/>", paths("gazelle/phmr/schemas/infrastructure/CDA_SDTC.xsd")),
                () -> net.ihe.gazelle.utils.ProjectDependencies.CDA_XSD,
                v -> net.ihe.gazelle.utils.ProjectDependencies.CDA_XSD = v,
                RESOURCES + "gazelle/phmr/schemas/infrastructure/CDA_SDTC.xsd");
    }

    private static void assertWaitsForLock(
            Runnable validation,
            Supplier<String> schema,
            java.util.function.Consumer<String> setSchema,
            String expected)
            throws Exception {
        setSchema.accept("held-by-another-validation");
        Thread worker;
        GazelleEngineLock.lock();
        try {
            worker =
                    Thread.ofPlatform()
                            .start(
                                    () -> {
                                        try {
                                            validation.run();
                                        } catch (RuntimeException _) {
                                            // Only the order of state changes matters here.
                                        }
                                    });
            Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
            while (!GazelleEngineLock.hasWaiters() && Instant.now().isBefore(deadline))
                Thread.onSpinWait();
            assertTrue(GazelleEngineLock.hasWaiters(), "the validation must wait for the lock");
            assertEquals("held-by-another-validation", schema.get());
        } finally {
            GazelleEngineLock.unlock();
        }
        worker.join(Duration.ofMinutes(2));
        assertFalse(worker.isAlive());
        assertEquals(expected, schema.get());
    }
}
