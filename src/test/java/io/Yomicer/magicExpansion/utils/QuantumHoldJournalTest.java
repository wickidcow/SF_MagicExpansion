package io.Yomicer.magicExpansion.utils;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuantumHoldJournalTest {
    @TempDir Path root;
    private final QuantumHoldJournal.Source source =
            new QuantumHoldJournal.Source(UUID.randomUUID(), -17011, -64, 30000000);

    private QuantumHoldJournal open() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        return new QuantumHoldJournal(root.resolve("quantum-holds"), logger);
    }

    @Test void noRecordForHealthyMachines() {
        try (var holds = open()) {
            assertFalse(holds.pausedAll());
            assertFalse(holds.hasHolds());
        }
        assertFalse(Files.exists(root.resolve("quantum-holds")));
    }

    @Test void holdsAreImmediateStableAndScopedByWorldAndBlock() throws Exception {
        try (var holds = open()) {
            assertTrue(holds.pause(source, "first"));
            assertTrue(holds.contains(source));
            assertFalse(holds.pause(source, "second"));
        }
        try (var holds = open()) {
            assertTrue(holds.contains(source));
            assertFalse(holds.pausedAll());
            assertFalse(holds.contains(new QuantumHoldJournal.Source(UUID.randomUUID(), source.x(), source.y(), source.z())));
            assertFalse(holds.contains(new QuantumHoldJournal.Source(source.world(), source.x() + 1, source.y(), source.z())));
            assertFalse(holds.pause(source, "new"));
        }
        assertEquals("Quantum output suspended\nfirst\n",
                Files.readString(root.resolve("quantum-holds").resolve(source.filename())));
    }

    @Test void truncatedRecordStillPausesOnlyThatSource() throws Exception {
        Path file = Files.createDirectories(root.resolve("quantum-holds")).resolve(source.filename());
        Files.createFile(file);
        try (var holds = open()) {
            assertFalse(holds.pausedAll());
            assertTrue(holds.contains(source));
        }
        assertEquals(0, Files.size(file));
    }

    @Test void unknownHoldIdentityNeverAuthorizesProduction() throws Exception {
        Path file = Files.createDirectories(root.resolve("quantum-holds")).resolve("unknown.hold");
        Files.writeString(file, "preserve");
        try (var holds = open()) {
            assertTrue(holds.pausedAll());
        }
        assertEquals("preserve", Files.readString(file));
    }

    @Test void concurrentFileAndFailedWriterNeverEraseOriginalOrForgetInMemoryStop() throws Exception {
        Path file = Files.createDirectories(root.resolve("quantum-holds")).resolve(source.filename());
        try (var holds = open()) {
            Files.writeString(file, "other writer");
            assertTrue(holds.pause(source, "do not replace"));
            assertTrue(holds.contains(source));
        }
        assertEquals("other writer", Files.readString(file));
    }
}
