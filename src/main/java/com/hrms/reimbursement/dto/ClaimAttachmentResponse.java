package com.hrms.reimbursement.dto;

/** Result of a bill upload. Send `fileId` as `billFile` on a claim line. */
public record ClaimAttachmentResponse(String fileId, String fileName, long sizeBytes) {
}