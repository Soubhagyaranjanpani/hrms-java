package com.hrms.reimbursement.dto;

import org.springframework.core.io.Resource;

/** A stored bill ready to be streamed back to the browser. Not a JSON response. */
public record AttachmentFile(Resource resource, String fileName) {
}