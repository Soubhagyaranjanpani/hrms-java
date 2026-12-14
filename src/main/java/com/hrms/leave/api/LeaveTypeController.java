package com.hrms.leave.api;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.leave.application.*;
import com.hrms.leave.domain.LeaveType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/leave-type")
@RequiredArgsConstructor
public class LeaveTypeController {

    private final CreateLeaveTypeUseCase createUseCase;
    private final UpdateLeaveTypeUseCase updateUseCase;
    private final GetAllLeaveTypeUseCase getAllUseCase;
    private final ToggleLeaveTypeUseCase toggleUseCase;
    private final DeleteLeaveTypeUseCase deleteUseCase;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('ROLE_HR','HR','ROLE_Hr','Hr','ROLE_ADMIN','ADMIN','ROLE_Admin','Admin')")
    public ResponseEntity<ApiResponse<String>> create(@RequestBody LeaveType request) {
        return ResponseEntity.ok(createUseCase.execute(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_HR','HR','ROLE_Hr','Hr','ROLE_ADMIN','ADMIN','ROLE_Admin','Admin')")
    public ResponseEntity<ApiResponse<String>> update(
            @PathVariable Long id,
            @RequestBody LeaveType request) {

        return ResponseEntity.ok(updateUseCase.execute(id, request));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<LeaveType>> getAll(
            @RequestParam(defaultValue = "0") Integer flag) {

        return ResponseEntity.ok(getAllUseCase.execute(flag));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAnyAuthority('ROLE_HR','HR','ROLE_Hr','Hr','ROLE_ADMIN','ADMIN','ROLE_Admin','Admin')")
    public ResponseEntity<ApiResponse<String>> toggle(
            @PathVariable Long id,
            @RequestParam Boolean active) {

        return ResponseEntity.ok(toggleUseCase.execute(id, active));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_HR','HR','ROLE_Hr','Hr','ROLE_ADMIN','ADMIN','ROLE_Admin','Admin')")
    public ResponseEntity<ApiResponse<String>> delete(@PathVariable Long id) {
        return ResponseEntity.ok(deleteUseCase.execute(id));
    }
}
