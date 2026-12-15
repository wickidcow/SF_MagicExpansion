package io.Yomicer.magicExpansion.utils;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Independent stop records for ambiguous production. Never a license to replay or roll back a transfer. */
final class QuantumHoldJournal implements AutoCloseable {
    record Source(UUID world, int x, int y, int z) {
        String filename() {
            return world + "_" + x + "_" + y + "_" + z + ".hold";
        }

        static Source parse(String name) {
            String[] fields = name.substring(0, name.length() - ".hold".length()).split("_", -1);
            if (fields.length != 4) throw new IllegalArgumentException("Invalid hold name");
            Source source = new Source(UUID.fromString(fields[0]), Integer.parseInt(fields[1]),
                    Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
            if (!name.equals(source.filename())) throw new IllegalArgumentException("Noncanonical hold name");
            return source;
        }
    }

    private final Set<Source> held = ConcurrentHashMap.newKeySet();
    private final Path directory;
    private final Logger log;
    private final ThreadPoolExecutor writer = new ThreadPoolExecutor(0, 1, 15L, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), task -> {
                Thread worker = new Thread(task, "MagicExpansion-Quantum-holds");
                worker.setDaemon(true);
                return worker;
            });
    private boolean unreadable;

    QuantumHoldJournal(Path directory, Logger log) {
        this.directory = directory;
        this.log = log;
        try {
            if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) return;
            requireDirectory();
            try (var files = Files.newDirectoryStream(directory, "*.hold")) {
                for (Path file : files) {
                    // Even a partial or empty file is a stop signal. Never interpret its content as instructions.
                    held.add(Source.parse(file.getFileName().toString()));
                }
            }
            if (!held.isEmpty()) log.warning("Restored " + held.size() + " paused Quantum sources from " + directory);
        } catch (IOException | RuntimeException failure) {
            unreadable = true;
            log.log(Level.SEVERE, "Cannot load Quantum holds. Vivariums paused. Preserve and check " + directory, failure);
        }
    }

    private void requireDirectory() throws IOException {
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected a local hold directory at " + directory);
        }
    }

    boolean pausedAll() {
        return unreadable || writer.isShutdown();
    }

    boolean hasHolds() {
        return !held.isEmpty();
    }

    boolean contains(Source source) {
        return held.contains(source);
    }

    boolean pause(Source source, String detail) {
        if (!held.add(source)) return false;
        try {
            writer.execute(() -> {
                try {
                    Files.createDirectories(directory);
                    requireDirectory();
                    Path file = directory.resolve(source.filename());
                    try (var channel = FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                        ByteBuffer body = StandardCharsets.UTF_8.encode("Quantum output suspended\n" + detail + "\n");
                        while (body.hasRemaining()) channel.write(body);
                        channel.force(true);
                    }
                } catch (IOException | RuntimeException failure) {
                    warn(source, failure);
                }
            });
        } catch (RuntimeException failure) {
            warn(source, failure);
        }
        return true;
    }

    private void warn(Source source, Exception failure) {
        log.log(Level.SEVERE, "Could not confirm independent Quantum hold for " + source
                + ". Keep the machine stopped and reconcile both sides before restart.", failure);
    }

    @Override public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(3, TimeUnit.SECONDS)) {
                log.severe("Quantum hold writes still pending. Check paused machines before restarting.");
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            log.severe("Interrupted while saving Quantum holds. Review paused machines before restarting.");
        }
    }
}
