
package com.hrms.task.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.*;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final Logger log =
            LoggerFactory.getLogger(FileStorageService.class);

    private static final Set<String> ALLOWED = Set.of(
            "pdf", "png", "jpg", "jpeg",
            "doc", "docx", "xls", "xlsx", "txt", "zip"
    );

    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final Path root;

    public FileStorageService(@Value("${upload.dir}") String uploadDir) {
        this.root = Paths.get(uploadDir, "task-proofs")
                .toAbsolutePath()
                .normalize();

        try {
            Files.createDirectories(this.root);
            log.info("Task proof storage directory: {}", this.root);
        } catch (IOException e) {
            log.error("Could not create task proof directory: {}", this.root, e);
            throw new IllegalStateException(
                    "Unable to initialize task proof storage", e
            );
        }
    }

    public record StoredFile(String originalName, String path) {}

    public StoredFile store(MultipartFile file, Long taskId) {

        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Uploaded file is empty"
            );
        }

        String original = StringUtils.cleanPath(
                file.getOriginalFilename() == null
                        ? "proof"
                        : file.getOriginalFilename()
        );

        if (original.contains("..")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid file name"
            );
        }

        String ext = original.contains(".")
                ? original.substring(original.lastIndexOf('.') + 1).toLowerCase()
                : "";

        if (!ALLOWED.contains(ext)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "File type not allowed. Allowed: " + ALLOWED
            );
        }

        if (file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "File too large (max 10 MB)"
            );
        }

        try {
            Path dir = root.resolve(String.valueOf(taskId)).normalize();

            if (!dir.startsWith(root)) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Invalid task directory"
                );
            }

            Files.createDirectories(dir);

            String stored = UUID.randomUUID() + "." + ext;
            Path destination = dir.resolve(stored);

            Files.copy(
                    file.getInputStream(),
                    destination,
                    StandardCopyOption.REPLACE_EXISTING
            );

            log.info("Task proof stored successfully: {}", destination);

            return new StoredFile(original, taskId + "/" + stored);

        } catch (IOException e) {
            log.error("Failed to store proof file for task ID: {}", taskId, e);

            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not store proof file: " + e.getMessage(),
                    e
            );
        }
    }

    public Resource load(String relativePath) {

        Path p = root.resolve(relativePath).normalize();

        if (!p.startsWith(root)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid path"
            );
        }

        try {
            Resource resource = new UrlResource(p.toUri());

            if (!resource.exists() || !resource.isReadable()) {
                throw new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Proof file not found"
                );
            }

            return resource;

        } catch (MalformedURLException e) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Proof file not found", e
            );
        }
    }

    public void deleteQuietly(String relativePath) {
        if (!StringUtils.hasText(relativePath)) return;
        try {
            Path p = root.resolve(relativePath).normalize();
            if (!p.startsWith(root)) {
                log.warn("Refusing to delete path outside task proof root: {}", relativePath);
                return;
            }
            Files.deleteIfExists(p);
        } catch (Exception e) {
            log.warn("Failed to delete proof file {}: {}", relativePath, e.getMessage());
        }
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST, message
        );
    }
}
