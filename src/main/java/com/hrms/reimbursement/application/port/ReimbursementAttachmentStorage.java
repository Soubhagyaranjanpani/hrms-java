package com.hrms.reimbursement.application.port;

import org.springframework.core.io.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Where bills are kept. Today a folder on disk
 * ({@link com.hrms.reimbursement.infrastructure.ReimbursementAttachmentLocalStorage}); later it can be S3 or a
 * file service without touching ReimbursementService.
 *
 * Every file belongs to the employee who uploaded it (ownerCode), so one employee's file id can never
 * open another employee's file.
 */
public interface ReimbursementAttachmentStorage {

    /** Saves the file and returns the file id (also the value stored in claim_line.bill_file). */
    String store(String ownerCode, String originalFileName, InputStream content) throws IOException;

    /** The stored file, empty if the id is unknown for this owner. */
    Optional<Resource> load(String ownerCode, String fileId);

    boolean exists(String ownerCode, String fileId);

    /** @return true when a file was removed. */
    boolean delete(String ownerCode, String fileId);
}