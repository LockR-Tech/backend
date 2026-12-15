package com.huynqb.laundrylocker.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/// F1-G29 — file hộp đen trên ổ đĩa máy chủ: `{storage-dir}/{mã drone}/{phiên}/flight.tlog.gz | events.jsonl.gz |
/// track.jsonl.gz`. Trên VM là volume Docker `drone_flight_logs` (docker-compose.yml), nên deploy lại không mất.
/// Ghi vào thư mục tạm rồi đổi tên một lần, để không bao giờ có phiên ghi dở.
@Slf4j
@Component
public class DroneFlightLogStorage {

    public static final String TLOG = "flight.tlog.gz";
    public static final String EVENTS = "events.jsonl.gz";
    public static final String TRACK = "track.jsonl.gz";

    static final Pattern DRONE_CODE = Pattern.compile("[A-Za-z0-9_-]{1,50}");
    static final Pattern SESSION_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}");
    private static final String INCOMING = ".incoming";

    private final Path root;

    public DroneFlightLogStorage(@Value("${app.drone.flight-log.storage-dir:/data/drone-flight-logs}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    public static boolean validDroneCode(String code) {
        return code != null && DRONE_CODE.matcher(code).matches();
    }

    public static boolean validSessionId(String sessionId) {
        return sessionId != null && SESSION_ID.matcher(sessionId).matches() && !sessionId.contains("..");
    }

    public static String storageKey(String droneCode, String sessionId) {
        return droneCode + "/" + sessionId;
    }

    /// Thư mục tạm cho một lần tải lên.
    public Path newIncoming() {
        try {
            Path dir = root.resolve(INCOMING).resolve(UUID.randomUUID().toString());
            Files.createDirectories(dir);
            return dir;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create flight log staging directory under " + root, e);
        }
    }

    /// Chép luồng vào file, trả SHA-256 (hex) và số byte của đúng những gì đã ghi.
    public static Written write(InputStream in, Path target, long maxBytes) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        long total = 0;
        try (InputStream source = new DigestInputStream(in, digest);
             OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = source.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new FileTooLargeException(maxBytes);
                }
                out.write(buffer, 0, read);
            }
        }
        return new Written(HexFormat.of().formatHex(digest.digest()), total);
    }

    /// Đưa thư mục tạm vào chỗ cố định của phiên (thay bản dở của lần lưu DB thất bại trước, nếu có).
    public void commit(Path incoming, String storageKey) {
        Path target = resolve(storageKey);
        try {
            Files.createDirectories(target.getParent());
            if (Files.exists(target)) {
                deleteTree(target);
            }
            Files.move(incoming, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot store flight log " + storageKey, e);
        }
    }

    public Path resolve(String storageKey) {
        Path path = root.resolve(storageKey).normalize();
        if (!path.startsWith(root) || path.equals(root)) {
            throw new IllegalArgumentException("Invalid flight log storage key: " + storageKey);
        }
        return path;
    }

    public Path file(String storageKey, String name) {
        return resolve(storageKey).resolve(name);
    }

    public void discard(Path dir) {
        if (dir == null) {
            return;
        }
        try {
            deleteTree(dir);
        } catch (IOException e) {
            log.warn("Could not delete flight log directory {}: {}", dir, e.getMessage());
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    public record Written(String sha256, long bytes) {
    }

    public static class FileTooLargeException extends IOException {
        public FileTooLargeException(long maxBytes) {
            super("File exceeds " + maxBytes + " bytes");
        }
    }
}
