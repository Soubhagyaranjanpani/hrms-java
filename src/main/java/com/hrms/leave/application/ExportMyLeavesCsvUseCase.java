package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ExportMyLeavesCsvUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveResponseMapper mapper;

    @Transactional(readOnly = true)
    public String exportCsv(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee emp = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        List<Leave> leaves = leaveRepo.findByEmployeeIdAndIsDeletedFalseOrderByCreatedAtDescIdDesc(emp.getId());
        List<LeaveResponse> rows = mapper.toResponseList(leaves, emp);

        StringBuilder sb = new StringBuilder();
        sb.append("Leave Type,From Date,To Date,Leave Days,Half-Day Session,Status,Applied On,Last Decision On,Rejection Reason");

        for (LeaveResponse row : rows) {
            sb.append("\r\n");
            String days = row.getTotalDays() != null
                    ? String.format(Locale.ROOT, "%.2f", row.getTotalDays())
                    : (Boolean.TRUE.equals(row.getIsHalfDay()) ? "0.50" : "");
            String session = Boolean.TRUE.equals(row.getIsHalfDay()) && row.getHalfDaySession() != null
                    ? row.getHalfDaySession().name()
                    : "";
            LocalDate effectiveEnd = row.getEndDate() != null ? row.getEndDate() : row.getStartDate();

            sb.append(sanitizeCell(row.getLeaveType())).append(',')
                    .append(sanitizeCell(formatDate(row.getStartDate()))).append(',')
                    .append(sanitizeCell(formatDate(effectiveEnd))).append(',')
                    .append(sanitizeCell(days)).append(',')
                    .append(sanitizeCell(session)).append(',')
                    .append(sanitizeCell(formatStatusLabel(row.getStatus()))).append(',')
                    .append(sanitizeCell(formatDateTime(row.getAppliedOn()))).append(',')
                    .append(sanitizeCell(formatDateTime(row.getLastDecisionOn()))).append(',')
                    .append(sanitizeCell(row.getRejectionReason()));
        }
        return sb.toString();
    }

    private String formatStatusLabel(LeaveStatus status) {
        if (status == null) {
            return "Unknown";
        }
        return switch (status) {
            case PENDING -> "Pending Manager";
            case PENDING_L2 -> "Pending HR";
            case APPROVED -> "Approved";
            case REJECTED -> "Rejected";
            case CANCELLED -> "Cancelled";
        };
    }

    private String formatDate(LocalDate date) {
        return date != null ? date.toString() : "";
    }

    private String formatDateTime(LocalDateTime dt) {
        return dt != null ? dt.toLocalDate().toString() : "";
    }

    private String sanitizeCell(String value) {
        if (value == null) {
            return "";
        }
        String str = value.trim();
        if (str.isEmpty()) {
            return "";
        }
        char first = str.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            str = "'" + str;
        }
        if (str.indexOf('"') >= 0 || str.indexOf(',') >= 0 || str.indexOf('\n') >= 0 || str.indexOf('\r') >= 0) {
            return "\"" + str.replace("\"", "\"\"") + "\"";
        }
        return str;
    }
}
