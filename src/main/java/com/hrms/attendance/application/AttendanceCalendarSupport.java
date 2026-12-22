package com.hrms.attendance.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.domain.EmployeeVerificationRequest;
import com.hrms.EmployeeVerification.domain.VerificationStatus;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/**
 * Attendance-module read-only integration helper for working calendars, weekly offs,
 * holidays, approved leaves, and approved client-site verification dates.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AttendanceCalendarSupport {

    private final LeaveRepository leaveRepo;
    private final HolidayRepository holidayRepo;
    private final EmployeeVerificationRepository verificationRepo;
    private final ObjectMapper objectMapper;

    public boolean isWeeklyOff(LocalDate date, AttendancePolicy policy) {
        return isWeeklyOff(date, policy, null);
    }

    public boolean isWeeklyOff(LocalDate date, AttendancePolicy policy, Employee employee) {
        String rule = (policy != null && policy.getWeeklyOffPolicy() != null)
                ? policy.getWeeklyOffPolicy().trim().toUpperCase(Locale.ROOT)
                : "SAT_SUN";
        return evaluateWeeklyOffRule(date, rule, employee);
    }

    /**
     * Evaluates all configured weekly-off policies consistently with frontend calendarPolicyUtils.
     */
    public static boolean evaluateWeeklyOffRule(LocalDate date, String weeklyOffRule, Employee employee) {
        if (date == null) {
            return false;
        }
        String rule = (weeklyOffRule == null || weeklyOffRule.isBlank())
                ? "SAT_SUN"
                : weeklyOffRule.trim().toUpperCase(Locale.ROOT);

        DayOfWeek dow = date.getDayOfWeek();
        switch (rule) {
            case "SUN_WORKING", "NONE", "ALL_WORKING" -> {
                return false;
            }
            case "SAT_SUN", "WEEKENDS" -> {
                return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
            }
            case "SUN_ONLY", "SUNDAY", "SUN_OFF" -> {
                return dow == DayOfWeek.SUNDAY;
            }
            case "SAT_ONLY", "SATURDAY", "SAT_OFF" -> {
                return dow == DayOfWeek.SATURDAY;
            }
            case "MON_OFF" -> {
                return dow == DayOfWeek.MONDAY;
            }
            case "TUE_OFF" -> {
                return dow == DayOfWeek.TUESDAY;
            }
            case "WED_OFF" -> {
                return dow == DayOfWeek.WEDNESDAY;
            }
            case "THU_OFF" -> {
                return dow == DayOfWeek.THURSDAY;
            }
            case "FRI_OFF" -> {
                return dow == DayOfWeek.FRIDAY;
            }
            case "MON_TUE" -> {
                return dow == DayOfWeek.MONDAY || dow == DayOfWeek.TUESDAY;
            }
            case "FRI_SAT" -> {
                return dow == DayOfWeek.FRIDAY || dow == DayOfWeek.SATURDAY;
            }
            case "ALT_SAT", "SECOND_FOURTH_SAT" -> {
                if (dow == DayOfWeek.SUNDAY) {
                    return true;
                }
                if (dow == DayOfWeek.SATURDAY) {
                    int nthSat = ((date.getDayOfMonth() - 1) / 7) + 1;
                    return nthSat == 2 || nthSat == 4;
                }
                return false;
            }
            case "ROTATIONAL" -> {
                if (employee == null || employee.getId() == null) {
                    return false;
                }
                LocalDate anchor = LocalDate.of(date.getYear(), 1, 1);
                long diffDays = java.time.temporal.ChronoUnit.DAYS.between(anchor, date);
                long weekNumber = Math.max(0L, diffDays / 7L);
                long rotatingOffJsDow = (employee.getId() + weekNumber) % 7L; // 0=Sun..6=Sat
                int dateJsDow = dow.getValue() % 7;
                return dateJsDow == rotatingOffJsDow;
            }
            default -> {
                String cleaned = rule.replaceAll("(?i)_OFF$", "");
                String[] tokens = cleaned.split("[,\\s_|/]+");
                if (tokens.length > 0) {
                    List<DayOfWeek> matched = new ArrayList<>();
                    boolean allValid = true;
                    for (String t : tokens) {
                        if (t.isBlank()) continue;
                        DayOfWeek parsed = parseDayToken(t);
                        if (parsed == null) {
                            allValid = false;
                            break;
                        }
                        matched.add(parsed);
                    }
                    if (allValid && !matched.isEmpty()) {
                        return matched.contains(dow);
                    }
                }
                return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
            }
        }
    }

    private static DayOfWeek parseDayToken(String token) {
        return switch (token.trim().toUpperCase(Locale.ROOT)) {
            case "SUN", "SUNDAY" -> DayOfWeek.SUNDAY;
            case "MON", "MONDAY" -> DayOfWeek.MONDAY;
            case "TUE", "TUESDAY" -> DayOfWeek.TUESDAY;
            case "WED", "WEDNESDAY" -> DayOfWeek.WEDNESDAY;
            case "THU", "THURSDAY" -> DayOfWeek.THURSDAY;
            case "FRI", "FRIDAY" -> DayOfWeek.FRIDAY;
            case "SAT", "SATURDAY" -> DayOfWeek.SATURDAY;
            default -> null;
        };
    }

    public List<Holiday> fetchActiveHolidays(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            return List.of();
        }
        List<Holiday> raw = holidayRepo.findByDateBetween(start, end);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream()
                .filter(h -> h != null && h.getDate() != null)
                .filter(h -> !Boolean.TRUE.equals(h.getIsDeleted()))
                .filter(h -> !Boolean.FALSE.equals(h.getIsActive()))
                .toList();
    }

    public Set<LocalDate> resolveHolidayDatesForEmployee(Employee employee, LocalDate start, LocalDate end) {
        List<Holiday> active = fetchActiveHolidays(start, end);
        Long branchId = resolveEmployeeBranchId(employee);
        Set<LocalDate> dates = new HashSet<>();
        for (Holiday h : active) {
            if (appliesToBranch(h, branchId)) {
                dates.add(h.getDate());
            }
        }
        return dates;
    }

    public boolean isHolidayForEmployee(Employee employee, LocalDate date, List<Holiday> activeHolidays) {
        if (date == null || activeHolidays == null || activeHolidays.isEmpty()) {
            return false;
        }
        Long branchId = resolveEmployeeBranchId(employee);
        for (Holiday h : activeHolidays) {
            if (h != null && date.equals(h.getDate()) && appliesToBranch(h, branchId)) {
                return true;
            }
        }
        return false;
    }

    private Long resolveEmployeeBranchId(Employee employee) {
        if (employee == null) {
            return null;
        }
        if (employee.getBranch() != null) {
            return employee.getBranch().getId();
        }
        if (employee.getDepartment() != null && employee.getDepartment().getBranch() != null) {
            return employee.getDepartment().getBranch().getId();
        }
        return null;
    }

    public boolean isHolidayForEmployee(Employee employee, LocalDate date) {
        return isHolidayForEmployee(employee, date, fetchActiveHolidays(date, date));
    }

    private boolean appliesToBranch(Holiday h, Long employeeBranchId) {
        if (h.getBranch() == null) {
            return true;
        }
        return employeeBranchId != null && employeeBranchId.equals(h.getBranch().getId());
    }

    public List<Leave> getApprovedLeaves(Employee employee, LocalDate start, LocalDate end) {
        if (employee == null || start == null || end == null) {
            return List.of();
        }
        List<Leave> leaves = leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                employee, end, start);
        if (leaves == null || leaves.isEmpty()) {
            return List.of();
        }
        return leaves.stream()
                .filter(l -> l != null && !Boolean.TRUE.equals(l.getIsDeleted()))
                .filter(l -> l.getStatus() == LeaveStatus.APPROVED)
                .filter(l -> l.getStartDate() != null && l.getEndDate() != null)
                .toList();
    }

    public Map<Long, List<Leave>> getApprovedLeavesForEmployees(
            Collection<Long> employeeIds, LocalDate start, LocalDate end) {
        if (employeeIds == null || employeeIds.isEmpty() || start == null || end == null) {
            return Map.of();
        }
        List<Leave> leaves = leaveRepo.findApprovedOverlappingLeavesForEmployees(
                employeeIds, LeaveStatus.APPROVED, start, end);
        if (leaves == null || leaves.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Leave>> byEmployee = new HashMap<>();
        for (Leave l : leaves) {
            if (l != null && l.getEmployee() != null && l.getEmployee().getId() != null) {
                byEmployee.computeIfAbsent(l.getEmployee().getId(), k -> new ArrayList<>()).add(l);
            }
        }
        return byEmployee;
    }

    public Map<Long, List<Leave>> getAllApprovedLeavesCoveringDate(LocalDate targetDate) {
        if (targetDate == null) {
            return Map.of();
        }
        List<Leave> approved = leaveRepo.findByStatusAndIsDeletedFalse(LeaveStatus.APPROVED);
        if (approved == null || approved.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<Leave>> byEmployee = new HashMap<>();
        for (Leave l : approved) {
            if (l == null || l.getEmployee() == null || l.getEmployee().getId() == null) {
                continue;
            }
            if (l.getStartDate() == null || l.getEndDate() == null) {
                continue;
            }
            if (!targetDate.isBefore(l.getStartDate()) && !targetDate.isAfter(l.getEndDate())) {
                byEmployee.computeIfAbsent(l.getEmployee().getId(), k -> new ArrayList<>()).add(l);
            }
        }
        return byEmployee;
    }

    public Optional<Leave> findApprovedLeaveForDate(List<Leave> approvedLeaves, LocalDate date) {
        if (approvedLeaves == null || date == null) {
            return Optional.empty();
        }
        return approvedLeaves.stream()
                .filter(l -> l.getStartDate() != null && l.getEndDate() != null)
                .filter(l -> !date.isBefore(l.getStartDate()) && !date.isAfter(l.getEndDate()))
                .findFirst();
    }

    public Map<LocalDate, Leave> indexApprovedLeavesByDate(
            List<Leave> approvedLeaves,
            LocalDate start,
            LocalDate end) {
        if (approvedLeaves == null || approvedLeaves.isEmpty() || start == null || end == null) {
            return Map.of();
        }
        Map<LocalDate, Leave> map = new HashMap<>();
        for (Leave leave : approvedLeaves) {
            if (leave == null || leave.getStartDate() == null || leave.getEndDate() == null) {
                continue;
            }
            LocalDate lStart = leave.getStartDate().isBefore(start) ? start : leave.getStartDate();
            LocalDate lEnd = leave.getEndDate().isAfter(end) ? end : leave.getEndDate();
            for (LocalDate d = lStart; !d.isAfter(lEnd); d = d.plusDays(1)) {
                Leave existing = map.get(d);
                if (existing == null || (isHalfDayLeave(existing) && !isHalfDayLeave(leave))) {
                    map.put(d, leave);
                }
            }
        }
        return map;
    }

    public boolean isHalfDayLeave(Leave leave) {
        if (leave == null) {
            return false;
        }
        if (Boolean.TRUE.equals(leave.getIsHalfDay())) {
            return true;
        }
        return leave.getTotalDays() != null
                && leave.getTotalDays() > 0
                && leave.getTotalDays() < 1.0
                && leave.getStartDate() != null
                && leave.getStartDate().equals(leave.getEndDate());
    }

    public Set<LocalDate> resolveApprovedClientSiteDates(Long employeeId, LocalDate start, LocalDate end) {
        if (employeeId == null || start == null || end == null) {
            return Set.of();
        }
        List<EmployeeVerificationRequest> requests =
                verificationRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(employeeId);
        if (requests == null || requests.isEmpty()) {
            return Set.of();
        }
        Set<LocalDate> result = new HashSet<>();
        for (EmployeeVerificationRequest req : requests) {
            if (req == null || Boolean.TRUE.equals(req.getIsDeleted())) {
                continue;
            }
            if (req.getStatus() != VerificationStatus.APPROVED) {
                continue;
            }
            for (LocalDate d : parseDatesJson(req.getDatesJson())) {
                if (!d.isBefore(start) && !d.isAfter(end)) {
                    result.add(d);
                }
            }
        }
        return result;
    }

    public Set<Long> resolveEmployeeIdsWithApprovedClientSiteOnDate(LocalDate targetDate) {
        if (targetDate == null) {
            return Set.of();
        }
        List<EmployeeVerificationRequest> approved =
                verificationRepo.findByStatusAndIsDeletedFalseOrderByCreatedAtDesc(VerificationStatus.APPROVED);
        if (approved == null || approved.isEmpty()) {
            return Set.of();
        }
        Set<Long> employeeIds = new HashSet<>();
        for (EmployeeVerificationRequest req : approved) {
            if (req == null || Boolean.TRUE.equals(req.getIsDeleted())
                    || req.getEmployee() == null || req.getEmployee().getId() == null) {
                continue;
            }
            if (parseDatesJson(req.getDatesJson()).contains(targetDate)) {
                employeeIds.add(req.getEmployee().getId());
            }
        }
        return employeeIds;
    }

    public Map<Long, Set<LocalDate>> resolveApprovedClientSiteDatesByEmployee(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            return Map.of();
        }
        List<EmployeeVerificationRequest> approved =
                verificationRepo.findByStatusAndIsDeletedFalseOrderByCreatedAtDesc(VerificationStatus.APPROVED);
        if (approved == null || approved.isEmpty()) {
            return Map.of();
        }
        Map<Long, Set<LocalDate>> byEmployee = new HashMap<>();
        for (EmployeeVerificationRequest req : approved) {
            if (req == null || Boolean.TRUE.equals(req.getIsDeleted())
                    || req.getEmployee() == null || req.getEmployee().getId() == null) {
                continue;
            }
            Long empId = req.getEmployee().getId();
            for (LocalDate d : parseDatesJson(req.getDatesJson())) {
                if (!d.isBefore(start) && !d.isAfter(end)) {
                    byEmployee.computeIfAbsent(empId, k -> new HashSet<>()).add(d);
                }
            }
        }
        return byEmployee;
    }

    public Set<LocalDate> parseDatesJson(String datesJson) {
        if (datesJson == null || datesJson.isBlank()) {
            return Set.of();
        }
        Set<LocalDate> dates = new HashSet<>();
        try {
            JsonNode root = objectMapper.readTree(datesJson);
            if (root != null && root.isArray()) {
                for (JsonNode node : root) {
                    if (node.isTextual()) {
                        String text = node.asText().trim();
                        if (text.length() >= 10) {
                            dates.add(LocalDate.parse(text.substring(0, 10)));
                        }
                    } else if (node.isArray() && node.size() >= 3) {
                        int y = node.get(0).asInt();
                        int m = node.get(1).asInt();
                        int d = node.get(2).asInt();
                        dates.add(LocalDate.of(y, m, d));
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Unable to parse client-site verification datesJson: {}", ex.getMessage());
        }
        return dates;
    }
}