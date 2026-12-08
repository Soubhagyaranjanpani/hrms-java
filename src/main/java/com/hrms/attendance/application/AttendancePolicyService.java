package com.hrms.attendance.application;

import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AttendancePolicyService {

    private final AttendancePolicyRepository repo;

    @Transactional
    public AttendancePolicy save(AttendancePolicy policy) {
        validatePolicy(policy, true);
        policy.setName(policy.getName().trim());
        if (policy.getIsActive() == null) {
            policy.setIsActive(true);
        }
        if (Boolean.TRUE.equals(policy.getIsActive())) {
            deactivateAllActivePoliciesLocked();
        }
        return repo.save(policy);
    }

    @Transactional(readOnly = true)
    public List<AttendancePolicy> getAll() {
        return repo.findAll();
    }

    @Transactional(readOnly = true)
    public AttendancePolicy getById(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("Policy ID is required");
        }
        return repo.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Policy not found with id: " + id));
    }

    @Transactional
    public AttendancePolicy update(Long id, AttendancePolicy req) {
        if (id == null) {
            throw new IllegalArgumentException("Policy ID is required");
        }
        validatePolicy(req, false);

        AttendancePolicy existing = repo.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException("Policy not found with id: " + id));

        if (Boolean.TRUE.equals(req.getIsActive())) {
            deactivateAllActivePoliciesExceptLocked(id);
            existing.setIsActive(true);
        } else if (req.getIsActive() != null) {
            existing.setIsActive(req.getIsActive());
        }

        if (req.getName() != null) existing.setName(req.getName().trim());
        if (req.getShiftStart() != null) existing.setShiftStart(req.getShiftStart());
        if (req.getShiftEnd() != null) existing.setShiftEnd(req.getShiftEnd());
        if (req.getGraceMinutes() != null) existing.setGraceMinutes(req.getGraceMinutes());
        if (req.getHalfDayThresholdHours() != null) existing.setHalfDayThresholdHours(req.getHalfDayThresholdHours());
        if (req.getFullDayHours() != null) existing.setFullDayHours(req.getFullDayHours());
        if (req.getAllowOvertime() != null) existing.setAllowOvertime(req.getAllowOvertime());
        if (req.getCheckInBeforeMinutes() != null) existing.setCheckInBeforeMinutes(req.getCheckInBeforeMinutes());
        if (req.getEnforceCheckOutAfterShift() != null) existing.setEnforceCheckOutAfterShift(req.getEnforceCheckOutAfterShift());
        if (req.getCheckOutGraceMinutes() != null) existing.setCheckOutGraceMinutes(req.getCheckOutGraceMinutes());
        if (req.getBreakMinutes() != null) existing.setBreakMinutes(req.getBreakMinutes());
        if (req.getIsNightShift() != null) existing.setIsNightShift(req.getIsNightShift());
        if (req.getShiftCode() != null) existing.setShiftCode(req.getShiftCode().trim());
        if (req.getWeeklyOffPolicy() != null) existing.setWeeklyOffPolicy(req.getWeeklyOffPolicy().trim());

        validateConsistency(existing);
        return repo.save(existing);
    }

    @Transactional
    public void delete(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("Policy ID is required");
        }
        AttendancePolicy existing = repo.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException("Policy not found with id: " + id));
        repo.delete(existing);
    }

    @Transactional(readOnly = true)
    public AttendancePolicy getActive() {
        return findActiveOptional()
                .orElseThrow(() -> new NoSuchElementException("No active attendance policy configured"));
    }

    @Transactional(readOnly = true)
    public Optional<AttendancePolicy> findActiveOptional() {
        Optional<AttendancePolicy> latest = repo.findFirstByIsActiveTrueOrderByIdDesc();
        if (latest.isPresent()) {
            return latest;
        }
        List<AttendancePolicy> activePolicies = repo.findByIsActiveTrue();
        if (activePolicies == null || activePolicies.isEmpty()) {
            return Optional.empty();
        }
        if (activePolicies.size() > 1) {
            log.warn("Multiple active attendance policies detected ({}); returning latest ID", activePolicies.size());
        }
        return activePolicies.stream()
                .max((p1, p2) -> Long.compare(
                        p1.getId() != null ? p1.getId() : 0L,
                        p2.getId() != null ? p2.getId() : 0L
                ));
    }

    @Transactional
    public void activate(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("Policy ID is required");
        }
        AttendancePolicy target = repo.findByIdForUpdate(id)
                .orElseThrow(() -> new NoSuchElementException("Policy not found with id: " + id));

        deactivateAllActivePoliciesExceptLocked(id);
        target.setIsActive(true);
        repo.save(target);
    }

    private void deactivateAllActivePoliciesLocked() {
        List<AttendancePolicy> activePolicies = repo.findActiveForUpdate();
        for (AttendancePolicy p : activePolicies) {
            p.setIsActive(false);
        }
        if (!activePolicies.isEmpty()) {
            repo.saveAll(activePolicies);
        }
    }

    private void deactivateAllActivePoliciesExceptLocked(Long keepId) {
        List<AttendancePolicy> activePolicies = repo.findActiveForUpdate();
        List<AttendancePolicy> toDeactivate = activePolicies.stream()
                .filter(p -> p.getId() != null && !p.getId().equals(keepId))
                .toList();
        for (AttendancePolicy p : toDeactivate) {
            p.setIsActive(false);
        }
        if (!toDeactivate.isEmpty()) {
            repo.saveAll(toDeactivate);
        }
    }

    private void validatePolicy(AttendancePolicy policy, boolean requireCoreFields) {
        if (policy == null) {
            throw new IllegalArgumentException("Attendance policy payload is required");
        }
        if (requireCoreFields) {
            if (policy.getName() == null || policy.getName().trim().isEmpty()) {
                throw new IllegalArgumentException("Attendance policy name is required");
            }
            if (policy.getShiftStart() == null || policy.getShiftEnd() == null) {
                throw new IllegalArgumentException("Shift start and end times are required");
            }
        } else {
            if (policy.getName() != null && policy.getName().trim().isEmpty()) {
                throw new IllegalArgumentException("Attendance policy name cannot be blank");
            }
        }
        if (policy.getShiftStart() != null && policy.getShiftEnd() != null
                && policy.getShiftStart().equals(policy.getShiftEnd())) {
            throw new IllegalArgumentException("Shift start time and end time cannot be identical");
        }
        if (policy.getGraceMinutes() != null && policy.getGraceMinutes() < 0) {
            throw new IllegalArgumentException("Grace minutes cannot be negative");
        }
        if (policy.getCheckInBeforeMinutes() != null && policy.getCheckInBeforeMinutes() < 0) {
            throw new IllegalArgumentException("Check-in before minutes cannot be negative");
        }
        if (policy.getCheckOutGraceMinutes() != null && policy.getCheckOutGraceMinutes() < 0) {
            throw new IllegalArgumentException("Check-out grace minutes cannot be negative");
        }
        if (policy.getBreakMinutes() != null && policy.getBreakMinutes() < 0) {
            throw new IllegalArgumentException("Break minutes cannot be negative");
        }
        if (policy.getHalfDayThresholdHours() != null && policy.getHalfDayThresholdHours() <= 0) {
            throw new IllegalArgumentException("Half-day threshold hours must be greater than zero");
        }
        if (policy.getFullDayHours() != null && policy.getFullDayHours() <= 0) {
            throw new IllegalArgumentException("Full-day hours must be greater than zero");
        }
        validateConsistency(policy);
    }

    private void validateConsistency(AttendancePolicy policy) {
        if (policy.getHalfDayThresholdHours() != null && policy.getHalfDayThresholdHours() <= 0) {
            throw new IllegalArgumentException("Half-day threshold hours must be greater than zero");
        }
        if (policy.getFullDayHours() != null && policy.getFullDayHours() <= 0) {
            throw new IllegalArgumentException("Full-day hours must be greater than zero");
        }
        if (policy.getHalfDayThresholdHours() != null
                && policy.getFullDayHours() != null
                && policy.getHalfDayThresholdHours() > policy.getFullDayHours()) {
            throw new IllegalArgumentException("Half-day threshold hours cannot exceed full-day hours");
        }
    }
}