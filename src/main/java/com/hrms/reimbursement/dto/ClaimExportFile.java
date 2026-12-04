package com.hrms.reimbursement.dto;

/** A generated report ready to be sent as a download. Not a JSON response. */
public record ClaimExportFile(String fileName, String contentType, byte[] content) {
}