package factoryos.persistence;

import factoryos.application.port.CommandStore;
import factoryos.application.port.StoreException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 可读的成功命令文件；独占写者，以完整快照的原子替换防止半次写入成为已提交事实。
 *
 * <p>应用负责重放与业务校验。此实现不保证主机断电后的目录项耐久性，也不防止不合作的外部修改。
 */
public final class FileCommandStore implements CommandStore {
    private static final String HEADER = "FACTORYOS-COMMANDS 1\n";
    private static final int MAX_FILE_BYTES = 8 * 1024 * 1024;

    private final Path stateFile;
    private final Path pendingFile;
    private final FileChannel lockChannel;
    private final FileLock writerLock;
    private boolean closed;

    /** 取得状态文件旁的独占锁；存在另一写者或无法创建父目录时明确失败。 */
    public FileCommandStore(Path stateFile) {
        this.stateFile = Objects.requireNonNull(stateFile, "stateFile")
                .toAbsolutePath().normalize();
        Path fileName = this.stateFile.getFileName();
        if (fileName == null) {
            throw new StoreException("state path must name a file");
        }
        this.pendingFile = this.stateFile.resolveSibling(fileName + ".pending");
        Path lockFile = this.stateFile.resolveSibling(fileName + ".lock");
        FileChannel openedChannel = null;
        try {
            Files.createDirectories(this.stateFile.getParent());
            openedChannel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock acquiredLock = openedChannel.tryLock();
            if (acquiredLock == null) {
                throw new StoreException("state file already has a writer");
            }
            lockChannel = openedChannel;
            writerLock = acquiredLock;
        } catch (IOException | OverlappingFileLockException | StoreException failure) {
            if (openedChannel != null) {
                try {
                    openedChannel.close();
                } catch (IOException closingFailure) {
                    failure.addSuppressed(closingFailure);
                }
            }
            throw new StoreException("cannot acquire state-file writer lock", failure);
        }
    }

    // region file-load
    /** 缺失文件是新工厂；已有但损坏的文件必须失败，不能当作空仓库。 */
    @Override
    public synchronized List<String> load() {
        requireOpen();
        if (Files.notExists(stateFile)) {
            return List.of();
        }
        try {
            if (Files.size(stateFile) > MAX_FILE_BYTES) {
                throw new StoreException("state file exceeds 8 MiB limit");
            }
            byte[] bytes = Files.readAllBytes(stateFile);
            String content = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            if (!content.startsWith(HEADER) || !content.endsWith("\n")
                    || content.indexOf('\r') >= 0) {
                throw new StoreException("state file has invalid version or incomplete lines");
            }
            String body = content.substring(HEADER.length());
            if (body.isEmpty()) {
                return List.of();
            }
            List<String> commands = body.lines().toList();
            for (String command : commands) {
                requireCommandLine(command);
            }
            return List.copyOf(commands);
        } catch (IOException failure) {
            throw new StoreException("cannot read valid UTF-8 state file", failure);
        }
    }
    // endregion file-load

    // region file-append
    /** 写入完整候选快照后原子替换；失败保留原文件，不退回有半写风险的普通移动。 */
    @Override
    public synchronized void append(String command) {
        requireOpen();
        requireCommandLine(command);
        ArrayList<String> commands = new ArrayList<>(load());
        commands.add(command);
        String content = HEADER + String.join("\n", commands) + "\n";
        byte[] bytes;
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(java.nio.CharBuffer.wrap(content));
            bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
        } catch (CharacterCodingException malformedCommand) {
            throw new StoreException("command contains invalid Unicode", malformedCommand);
        }
        if (bytes.length > MAX_FILE_BYTES) {
            throw new StoreException("state file exceeds 8 MiB limit");
        }

        boolean ownsPendingFile = false;
        try {
            // CREATE_NEW 不覆盖未知残留；只清理这次确实创建的文件。
            try (FileChannel snapshot = FileChannel.open(pendingFile,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                ownsPendingFile = true;
                ByteBuffer buffer = ByteBuffer.wrap(bytes);
                while (buffer.hasRemaining()) {
                    snapshot.write(buffer);
                }
                snapshot.force(true);
            }
            Files.move(pendingFile, stateFile,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            ownsPendingFile = false;
        } catch (IOException writeFailure) {
            if (ownsPendingFile) {
                try {
                    Files.deleteIfExists(pendingFile);
                } catch (IOException cleanupFailure) {
                    writeFailure.addSuppressed(cleanupFailure);
                }
            }
            throw new StoreException("cannot atomically save state file", writeFailure);
        }
    }
    // endregion file-append

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            try {
                writerLock.release();
            } finally {
                lockChannel.close();
            }
        } catch (IOException closingFailure) {
            throw new StoreException("cannot release state-file writer lock", closingFailure);
        }
    }

    private static void requireCommandLine(String command) {
        if (command == null || command.isBlank() || command.length() > 512
                || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) {
            throw new StoreException("stored command must be one nonblank line of 1..512 characters");
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new StoreException("command store is closed");
        }
    }
}
