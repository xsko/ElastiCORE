package io.elasticore.base.model.pub.rules.verify;

import io.elasticore.base.util.ConsoleLog;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * One run of the generator at a time for a project: with {@code gradle -t classes} in one terminal and {@code bootRun} in
 * another, a saved DSL sets off both, and each would write the same migration and the same merge base. The second waits
 * for the first, and finds its work done. Held in the folder for temporary files, by the project's path; the system gives
 * it back when a run is stopped.
 */
final class RunLock implements Closeable {

    private static final long WAIT_MS = 10 * 60 * 1000L;

    /** The thread that has it, in this JVM: a run within a run is the same one. */
    private static Thread owner;

    private final RandomAccessFile file;
    private final FileLock lock;

    private RunLock(RandomAccessFile file, FileLock lock) {
        this.file = file;
        this.lock = lock;
    }

    static File fileOf(File project) throws IOException {
        byte[] path = project.getCanonicalPath().getBytes(StandardCharsets.UTF_8);
        return new File(System.getProperty("java.io.tmpdir"), "elasticore-" + UUID.nameUUIDFromBytes(path) + ".lock");
    }

    /** Waits for the project; null where the other run does not end. */
    @SuppressWarnings("ReferenceEquality") // the very thread
    static RunLock of(File project) {
        synchronized (RunLock.class) {
            if (owner == Thread.currentThread()) return new RunLock(null, null);
        }
        RandomAccessFile file = null;
        try {
            file = new RandomAccessFile(fileOf(project), "rw");
            long until = System.nanoTime() + WAIT_MS * 1000000;
            boolean said = false;
            while (true) {
                FileLock lock = tried(file);
                if (lock != null) {
                    synchronized (RunLock.class) {
                        owner = Thread.currentThread();
                    }
                    return new RunLock(file, lock);
                }
                if (System.nanoTime() > until) {
                    file.close();
                    return null;
                }
                if (!said) System.out.println("[elcore3] another build is generating this project - waiting for it");
                said = true;
                Thread.sleep(100);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return closed(file);
        } catch (IOException e) {
            // A folder or a file system without locks: as it was before there was one.
            ConsoleLog.printNote(
                    "[elcore3] two builds of this project at once are not kept apart here: " + e.getMessage());
            closed(file);
            return new RunLock(null, null);
        }
    }

    private static RunLock closed(RandomAccessFile file) {
        try {
            if (file != null) file.close();
        } catch (IOException e) {
            // Nothing was written to it.
        }
        return null;
    }

    private static FileLock tried(RandomAccessFile file) throws IOException {
        try {
            return file.getChannel().tryLock();
        } catch (OverlappingFileLockException e) {
            // Another thread of this JVM has it.
            return null;
        }
    }

    @Override
    public void close() {
        if (file == null) return;
        synchronized (RunLock.class) {
            owner = null;
        }
        try {
            lock.release();
        } catch (IOException e) {
            // Given back with the file.
        }
        closed(file);
    }
}
