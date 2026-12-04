package com.hrms.reimbursement.infrastructure;

import com.hrms.reimbursement.application.port.ReimbursementAttachmentStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Keeps bills in a folder: {upload.dir}/reimbursement/{employeeCode}/{fileId}.
 * Override the base folder with hrms.reimbursement.attachment-dir.
 *
 * fileId = random UUID + "_" + cleaned original name, so two uploads never overwrite each other and
 * a user-supplied name can never point outside the folder.
 */
@Component
public class ReimbursementAttachmentLocalStorage implements ReimbursementAttachmentStorage {

    private static final Pattern SAFE_FILE_ID = Pattern.compile("^[A-Za-z0-9._-]{1,200}$");
    private static final Pattern SAFE_OWNER = Pattern.compile("^[A-Za-z0-9_-]{1,40}$");

    private final Path baseDirectory;

    public ReimbursementAttachmentLocalStorage(
            @Value("${hrms.reimbursement.attachment-dir:${upload.dir:./uploads}/reimbursement}") String directory) {
        this.baseDirectory = Paths.get(directory).toAbsolutePath().normalize();
    }

    @Override
    public String store(String ownerCode, String originalFileName, InputStream content) throws IOException {
        Path ownerDirectory = ownerDirectory(ownerCode);
        if (ownerDirectory == null) {
            throw new IOException("Invalid owner");
        }
        Files.createDirectories(ownerDirectory);

        String cleanedName = originalFileName == null ? "file" : originalFileName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleanedName.length() > 120) {
            cleanedName = cleanedName.substring(cleanedName.length() - 120);
        }
        String fileId = UUID.randomUUID() + "_" + cleanedName;

        Path target = ownerDirectory.resolve(fileId).normalize();
        if (!target.startsWith(ownerDirectory)) {
            throw new IOException("Invalid file name");
        }
        Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        return fileId;
    }

    @Override
    public Optional<Resource> load(String ownerCode, String fileId) {
        Path file = resolve(ownerCode, fileId);
        if (file == null || !Files.isRegularFile(file)) return Optional.empty();
        return Optional.of(new FileSystemResource(file));
    }

    @Override
    public boolean exists(String ownerCode, String fileId) {
        Path file = resolve(ownerCode, fileId);
        return file != null && Files.isRegularFile(file);
    }

    @Override
    public boolean delete(String ownerCode, String fileId) {
        Path file = resolve(ownerCode, fileId);
        if (file == null) return false;
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            return false;
        }
    }

    private Path ownerDirectory(String ownerCode) {
        if (ownerCode == null || !SAFE_OWNER.matcher(ownerCode).matches()) return null;
        Path directory = baseDirectory.resolve(ownerCode).normalize();
        return directory.startsWith(baseDirectory) ? directory : null;
    }

    /** null when the owner or id is not one we could have produced. */
    private Path resolve(String ownerCode, String fileId) {
        Path directory = ownerDirectory(ownerCode);
        if (directory == null || fileId == null || !SAFE_FILE_ID.matcher(fileId).matches() || fileId.contains("..")) {
            return null;
        }
        Path file = directory.resolve(fileId).normalize();
        return file.startsWith(directory) ? file : null;
    }
}