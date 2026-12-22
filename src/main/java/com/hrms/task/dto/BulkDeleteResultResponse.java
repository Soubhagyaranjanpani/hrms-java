package com.hrms.task.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BulkDeleteResultResponse {
    private boolean success;
    private String message;
    private int deletedCount;
    private List<Long> deletedIds;
}
