package com.hrms.attendance.application;

import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.ShiftMaster;
import com.hrms.attendance.domain.ShiftType;
import com.hrms.attendance.dto.ShiftPolicySettingsDTO;
import com.hrms.attendance.dto.ShiftResponse;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.ShiftMasterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ShiftPolicyService {

    private static final int DEFAULT_CHECK_IN_BEFORE_MINUTES = 60;
    private static final boolean DEFAULT_ENFORCE_CHECKOUT_AFTER_SHIFT = false;
    private static final int DEFAULT_CHECK_OUT_GRACE_MINUTES = 10;

    private final AttendancePolicyRepository policyRepo;
    private final ShiftMasterRepository shiftRepo;

    // Fallback in-memory settings used only when no active DB policy exists
    private static volatile int fallbackCheckInBeforeMinutes = DEFAULT_CHECK_IN_BEFORE_MINUTES;
    private static volatile boolean fallbackEnforceCheckOutAfterShift = DEFAULT_ENFORCE_CHECKOUT_AFTER_SHIFT;
    private static volatile int fallbackCheckOutGraceMinutes = DEFAULT_CHECK_OUT_GRACE_MINUTES;

    public record ResolvedShift(
            String code,
            String name,
            LocalTime startTime,
            LocalTime endTime,
            double durationHours,
            int breakMinutes,
            int graceMinutes,
            boolean nightShift
    ) {
    }

    @Transactional(readOnly = true)
    public List<ShiftResponse> getAllShifts() {
        List<ShiftMaster> list = shiftRepo.findByIsActiveTrueOrderByIdAsc();
        if (list != null && !list.isEmpty()) {
            return list.stream().map(this::toResponse).collect(Collectors.toList());
        }

        return Arrays.stream(ShiftType.values())
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ShiftResponse getShiftByCode(String code) {
        if (code != null && !code.isBlank()) {
            Optional<ShiftMaster> opt = shiftRepo.findByCodeIgnoreCase(code.trim());
            if (opt.isPresent()) {
                return toResponse(opt.get());
            }
        }

        ShiftType type = findKnownShiftType(code);
        if (type != null) {
            return toResponse(type);
        }
        return toResponse(ShiftType.GS);
    }

    @Transactional
    public ShiftResponse saveShift(ShiftMaster req) {
        if (req == null) {
            throw new IllegalArgumentException("Shift payload is required");
        }
        if (req.getCode() == null || req.getCode().trim().isEmpty()) {
            throw new IllegalArgumentException("Shift code is required");
        }
        if (req.getName() == null || req.getName().trim().isEmpty()) {
            throw new IllegalArgumentException("Shift name is required");
        }
        if (req.getStartTime() == null || req.getEndTime() == null) {
            throw new IllegalArgumentException("Shift startTime and endTime are required");
        }
        validateShiftNumericFields(req);

        String code = req.getCode().trim().toUpperCase();
        req.setCode(code);
        req.setName(req.getName().trim());
        calculateDuration(req);

        Optional<ShiftMaster> existingOpt = shiftRepo.findByCodeIgnoreCase(code);
        ShiftMaster target = existingOpt.orElse(req);

        if (existingOpt.isPresent()) {
            applyShiftUpdates(target, req);
            calculateDuration(target);
        }

        ShiftMaster saved = shiftRepo.save(target);
        log.info("Saved shift {} (id={}) to shift_master", saved.getCode(), saved.getId());

        syncWithActivePolicyIfRelevant(saved);
        return toResponse(saved);
    }

    @Transactional
    public ShiftResponse updateShift(Long id, ShiftMaster req) {
        if (id == null) {
            throw new IllegalArgumentException("Shift ID is required");
        }
        if (req == null) {
            throw new IllegalArgumentException("Shift payload is required");
        }
        validateShiftNumericFields(req);

        ShiftMaster existing = shiftRepo.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Shift not found with id: " + id));

        applyShiftUpdates(existing, req);
        calculateDuration(existing);

        ShiftMaster saved = shiftRepo.save(existing);
        log.info("Updated shift {} (id={}) in shift_master", saved.getCode(), saved.getId());

        syncWithActivePolicyIfRelevant(saved);
        return toResponse(saved);
    }

    @Transactional
    public void deleteShift(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("Shift ID is required");
        }
        ShiftMaster existing = shiftRepo.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Shift not found with id: " + id));
        existing.setIsActive(false);
        shiftRepo.save(existing);
        log.info("Soft deleted shift {} (id={})", existing.getCode(), id);
    }

    @Transactional(readOnly = true)
    public ShiftPolicySettingsDTO getShiftSettings() {
        int inMins = DEFAULT_CHECK_IN_BEFORE_MINUTES;
        boolean enforce = fallbackEnforceCheckOutAfterShift;
        int grace = fallbackCheckOutGraceMinutes;

        Optional<AttendancePolicy> optPolicy = policyRepo.findFirstByIsActiveTrueOrderByIdDesc();
        if (optPolicy.isPresent()) {
            AttendancePolicy p = optPolicy.get();
            if (p.getCheckInBeforeMinutes() != null && p.getCheckInBeforeMinutes() >= 0) {
                inMins = p.getCheckInBeforeMinutes();
            }
            enforce = Boolean.TRUE.equals(p.getEnforceCheckOutAfterShift());
            if (p.getCheckOutGraceMinutes() != null) {
                grace = Math.max(0, p.getCheckOutGraceMinutes());
            } else if (p.getGraceMinutes() != null) {
                grace = Math.max(0, p.getGraceMinutes());
            }
        }

        return ShiftPolicySettingsDTO.builder()
                .checkInBeforeMinutes(inMins)
                .enforceCheckOutAfterShift(enforce)
                .checkOutGraceMinutes(grace)
                .availableShifts(getAllShifts())
                .build();
    }

    @Transactional
    public ShiftPolicySettingsDTO updateShiftSettings(ShiftPolicySettingsDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Shift settings payload is required");
        }
        if (dto.getCheckInBeforeMinutes() != null && dto.getCheckInBeforeMinutes() < 0) {
            throw new IllegalArgumentException("checkInBeforeMinutes cannot be negative");
        }
        if (dto.getCheckOutGraceMinutes() != null && dto.getCheckOutGraceMinutes() < 0) {
            throw new IllegalArgumentException("checkOutGraceMinutes cannot be negative");
        }

        if (dto.getCheckInBeforeMinutes() != null) {
            fallbackCheckInBeforeMinutes = dto.getCheckInBeforeMinutes();
        }
        if (dto.getEnforceCheckOutAfterShift() != null) {
            fallbackEnforceCheckOutAfterShift = dto.getEnforceCheckOutAfterShift();
        }
        if (dto.getCheckOutGraceMinutes() != null) {
            fallbackCheckOutGraceMinutes = dto.getCheckOutGraceMinutes();
        }

        policyRepo.findFirstByIsActiveTrueOrderByIdDesc().ifPresent(policy -> {
            if (dto.getCheckInBeforeMinutes() != null) {
                policy.setCheckInBeforeMinutes(dto.getCheckInBeforeMinutes());
            }
            if (dto.getEnforceCheckOutAfterShift() != null) {
                policy.setEnforceCheckOutAfterShift(dto.getEnforceCheckOutAfterShift());
            }
            if (dto.getCheckOutGraceMinutes() != null) {
                policy.setCheckOutGraceMinutes(dto.getCheckOutGraceMinutes());
                policy.setGraceMinutes(dto.getCheckOutGraceMinutes());
            }
            policyRepo.save(policy);
            log.info("Synchronized shift settings to attendance_policy ID {}", policy.getId());
        });

        return getShiftSettings();
    }

    @Transactional(readOnly = true)
    public ShiftResponse getMyShift(String email, String shiftCode) {
        AttendancePolicy activePolicy = policyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null);

        if (shiftCode != null && !shiftCode.trim().isEmpty()) {
            ResolvedShift resolved = resolveEffectiveShift(shiftCode, activePolicy);
            return toResponse(resolved);
        }

        if (activePolicy != null) {
            ResolvedShift resolved = resolveEffectiveShift(null, activePolicy);
            return toResponse(resolved);
        }

        Optional<ShiftMaster> defaultMaster = shiftRepo.findByCodeIgnoreCaseAndIsActiveTrue("GS");
        if (defaultMaster.isPresent()) {
            return toResponse(defaultMaster.get());
        }
        return toResponse(ShiftType.GS);
    }

    @Transactional(readOnly = true)
    public int getCheckInBeforeMinutes() {
        return policyRepo.findFirstByIsActiveTrueOrderByIdDesc()
                .map(AttendancePolicy::getCheckInBeforeMinutes)
                .filter(v -> v >= 0)
                .orElse(fallbackCheckInBeforeMinutes);
    }

    @Transactional(readOnly = true)
    public boolean isEnforceCheckOutAfterShift() {
        return policyRepo.findFirstByIsActiveTrueOrderByIdDesc()
                .map(AttendancePolicy::getEnforceCheckOutAfterShift)
                .orElse(fallbackEnforceCheckOutAfterShift);
    }

    @Transactional(readOnly = true)
    public int getCheckOutGraceMinutes() {
        return policyRepo.findFirstByIsActiveTrueOrderByIdDesc()
                .map(p -> p.getCheckOutGraceMinutes() != null ? p.getCheckOutGraceMinutes() : p.getGraceMinutes())
                .map(v -> Math.max(0, v))
                .orElse(fallbackCheckOutGraceMinutes);
    }

    /**
     * Backward-compatible helper returning enum ShiftType.
     */
    public ShiftType resolveShift(String shiftCode, AttendancePolicy fallbackPolicy) {
        if (shiftCode != null && !shiftCode.trim().isEmpty()) {
            return ShiftType.fromCode(shiftCode);
        }
        if (fallbackPolicy != null && fallbackPolicy.getShiftCode() != null && !fallbackPolicy.getShiftCode().isBlank()) {
            return ShiftType.fromCode(fallbackPolicy.getShiftCode());
        }
        return ShiftType.GS;
    }

    /**
     * Resolves the effective shift using ShiftMaster (PostgreSQL) first, then active AttendancePolicy
     * and ShiftType fallback. Rejects explicitly requested inactive or unknown shift codes.
     */
    @Transactional(readOnly = true)
    public ResolvedShift resolveEffectiveShift(String requestedShiftCode, AttendancePolicy activePolicy) {
        boolean explicitRequest = requestedShiftCode != null && !requestedShiftCode.trim().isEmpty();
        if (explicitRequest) {
            String trimmed = requestedShiftCode.trim();
            Optional<ShiftMaster> masterOpt = shiftRepo.findByCodeIgnoreCase(trimmed);
            if (masterOpt.isPresent()) {
                ShiftMaster m = masterOpt.get();
                if (Boolean.FALSE.equals(m.getIsActive())) {
                    throw new IllegalStateException("Shift '" + m.getCode() + "' is inactive");
                }
                return fromMaster(m, activePolicy);
            }

            ShiftType knownType = findKnownShiftType(trimmed);
            if (knownType != null) {
                return fromEnum(knownType, activePolicy);
            }

            // Compatibility: if frontend passed active policy's name as shiftCode
            if (activePolicy != null
                    && activePolicy.getName() != null
                    && activePolicy.getName().trim().equalsIgnoreCase(trimmed)
                    && activePolicy.getShiftStart() != null
                    && activePolicy.getShiftEnd() != null) {
                return fromPolicy(activePolicy);
            }

            throw new IllegalArgumentException("Unknown or unavailable shift code: " + trimmed);
        }

        // No explicit shiftCode: try active policy's shiftCode in ShiftMaster, then policy timings, then GS
        if (activePolicy != null) {
            if (activePolicy.getShiftCode() != null && !activePolicy.getShiftCode().trim().isEmpty()) {
                String policyCode = activePolicy.getShiftCode().trim();
                Optional<ShiftMaster> masterOpt = shiftRepo.findByCodeIgnoreCaseAndIsActiveTrue(policyCode);
                if (masterOpt.isPresent()) {
                    return fromMaster(masterOpt.get(), activePolicy);
                }
                ShiftType knownType = findKnownShiftType(policyCode);
                if (knownType != null && (activePolicy.getShiftStart() == null || activePolicy.getShiftEnd() == null)) {
                    return fromEnum(knownType, activePolicy);
                }
            }
            if (activePolicy.getShiftStart() != null && activePolicy.getShiftEnd() != null) {
                return fromPolicy(activePolicy);
            }
        }

        Optional<ShiftMaster> defaultMaster = shiftRepo.findByCodeIgnoreCaseAndIsActiveTrue("GS");
        if (defaultMaster.isPresent()) {
            return fromMaster(defaultMaster.get(), activePolicy);
        }
        return fromEnum(ShiftType.GS, activePolicy);
    }

    private ResolvedShift fromMaster(ShiftMaster m, AttendancePolicy policy) {
        LocalTime start = m.getStartTime();
        LocalTime end = m.getEndTime();
        boolean night = Boolean.TRUE.equals(m.getIsNightShift())
                || (start != null && end != null && end.isBefore(start));
        double duration = m.getDurationHours() != null && m.getDurationHours() > 0
                ? m.getDurationHours()
                : computeDurationHours(start, end, night);
        int breakMins = m.getBreakMinutes() != null
                ? Math.max(0, m.getBreakMinutes())
                : (policy != null && policy.getBreakMinutes() != null ? Math.max(0, policy.getBreakMinutes()) : 0);
        int graceMins = m.getGraceMinutes() != null
                ? Math.max(0, m.getGraceMinutes())
                : (policy != null && policy.getGraceMinutes() != null ? Math.max(0, policy.getGraceMinutes()) : 15);
        return new ResolvedShift(m.getCode(), m.getName(), start, end, duration, breakMins, graceMins, night);
    }

    private ResolvedShift fromEnum(ShiftType type, AttendancePolicy policy) {
        int breakMins = type.getBreakMinutes() != null
                ? Math.max(0, type.getBreakMinutes())
                : (policy != null && policy.getBreakMinutes() != null ? Math.max(0, policy.getBreakMinutes()) : 0);
        int graceMins = type.getGraceMinutes() != null
                ? Math.max(0, type.getGraceMinutes())
                : (policy != null && policy.getGraceMinutes() != null ? Math.max(0, policy.getGraceMinutes()) : 15);
        return new ResolvedShift(
                type.getCode(),
                type.getName(),
                type.getShiftStart(),
                type.getShiftEnd(),
                type.getDurationHours(),
                breakMins,
                graceMins,
                type.isNightShift()
        );
    }

    private ResolvedShift fromPolicy(AttendancePolicy policy) {
        LocalTime start = policy.getShiftStart();
        LocalTime end = policy.getShiftEnd();
        boolean night = Boolean.TRUE.equals(policy.getIsNightShift())
                || (start != null && end != null && end.isBefore(start));
        double duration = computeDurationHours(start, end, night);
        int breakMins = policy.getBreakMinutes() != null ? Math.max(0, policy.getBreakMinutes()) : 0;
        int graceMins = policy.getGraceMinutes() != null ? Math.max(0, policy.getGraceMinutes()) : 15;
        String code = (policy.getShiftCode() != null && !policy.getShiftCode().isBlank())
                ? policy.getShiftCode().trim()
                : "GS";
        String name = (policy.getName() != null && !policy.getName().isBlank())
                ? policy.getName().trim()
                : "General Shift";
        return new ResolvedShift(code, name, start, end, duration, breakMins, graceMins, night);
    }

    private double computeDurationHours(LocalTime start, LocalTime end, boolean isNight) {
        if (start == null || end == null) {
            return 8.0;
        }
        long mins = Duration.between(start, end).toMinutes();
        if (mins <= 0 || isNight) {
            if (mins <= 0) {
                mins += 24L * 60L;
            }
        }
        return Math.round((mins / 60.0) * 10.0) / 10.0;
    }

    private ShiftType findKnownShiftType(String code) {
        if (code == null || code.trim().isEmpty()) {
            return null;
        }
        String trimmed = code.trim();
        for (ShiftType type : ShiftType.values()) {
            if (type.getCode().equalsIgnoreCase(trimmed) || type.name().equalsIgnoreCase(trimmed)) {
                return type;
            }
        }
        String clean = trimmed.toUpperCase().replace("-", "").replace("_", "");
        return switch (clean) {
            case "G", "GENERAL", "GENERALSHIFT" -> ShiftType.GS;
            case "M", "MORNING", "MORNINGSHIFT" -> ShiftType.MS;
            case "D", "DAY", "DAYSHIFT" -> ShiftType.DS;
            case "N", "NIGHT", "NIGHTSHIFT" -> ShiftType.NS;
            case "39", "S39", "3TO9" -> ShiftType.S39;
            case "129", "S129", "12TO9" -> ShiftType.S129;
            default -> null;
        };
    }

    private void validateShiftNumericFields(ShiftMaster req) {
        if (req.getBreakMinutes() != null && req.getBreakMinutes() < 0) {
            throw new IllegalArgumentException("Break minutes cannot be negative");
        }
        if (req.getGraceMinutes() != null && req.getGraceMinutes() < 0) {
            throw new IllegalArgumentException("Grace minutes cannot be negative");
        }
        if (req.getDurationHours() != null && req.getDurationHours() <= 0) {
            throw new IllegalArgumentException("Duration hours must be greater than zero");
        }
    }

    private void calculateDuration(ShiftMaster s) {
        if (s.getStartTime() != null && s.getEndTime() != null) {
            long mins = Duration.between(s.getStartTime(), s.getEndTime()).toMinutes();
            boolean isNight = mins < 0 || Boolean.TRUE.equals(s.getIsNightShift());
            if (mins <= 0 || isNight) {
                if (mins <= 0) {
                    mins += 24 * 60;
                }
                s.setIsNightShift(true);
            } else {
                s.setIsNightShift(false);
            }
            s.setDurationHours(Math.round((mins / 60.0) * 10.0) / 10.0);
        }
    }

    private void applyShiftUpdates(ShiftMaster target, ShiftMaster req) {
        if (req.getName() != null) target.setName(req.getName().trim());
        if (req.getShortCode() != null) target.setShortCode(req.getShortCode().trim());
        if (req.getStartTime() != null) target.setStartTime(req.getStartTime());
        if (req.getEndTime() != null) target.setEndTime(req.getEndTime());
        if (req.getDurationHours() != null) target.setDurationHours(req.getDurationHours());
        if (req.getBreakMinutes() != null) target.setBreakMinutes(req.getBreakMinutes());
        if (req.getGraceMinutes() != null) target.setGraceMinutes(req.getGraceMinutes());
        if (req.getIsNightShift() != null) target.setIsNightShift(req.getIsNightShift());
        if (req.getColor() != null) target.setColor(req.getColor());
        if (req.getBgColor() != null) target.setBgColor(req.getBgColor());
        if (req.getBorderColor() != null) target.setBorderColor(req.getBorderColor());
        if (req.getIsActive() != null) target.setIsActive(req.getIsActive());
        if (req.getDescription() != null) target.setDescription(req.getDescription());
    }

    private void syncWithActivePolicyIfRelevant(ShiftMaster shift) {
        if (shift == null || shift.getCode() == null) {
            return;
        }
        policyRepo.findFirstByIsActiveTrueOrderByIdDesc().ifPresent(p -> {
            boolean matchesPolicyShift = p.getShiftCode() != null && p.getShiftCode().equalsIgnoreCase(shift.getCode());
            if (matchesPolicyShift || "GS".equalsIgnoreCase(shift.getCode()) || "12-9".equalsIgnoreCase(shift.getCode())) {
                if (shift.getStartTime() != null) p.setShiftStart(shift.getStartTime());
                if (shift.getEndTime() != null) p.setShiftEnd(shift.getEndTime());
                if (shift.getGraceMinutes() != null) p.setGraceMinutes(shift.getGraceMinutes());
                if (shift.getBreakMinutes() != null) p.setBreakMinutes(shift.getBreakMinutes());
                if (shift.getIsNightShift() != null) p.setIsNightShift(shift.getIsNightShift());
                policyRepo.save(p);
                log.info("Synchronized active attendance policy timings from shift {}", shift.getCode());
            }
        });
    }

    private ShiftResponse toResponse(ShiftMaster m) {
        return ShiftResponse.builder()
                .id(m.getId())
                .code(m.getCode())
                .shortCode(m.getShortCode() != null ? m.getShortCode() : m.getCode())
                .name(m.getName())
                .startTime(m.getStartTime())
                .endTime(m.getEndTime())
                .durationHours(m.getDurationHours())
                .breakMinutes(m.getBreakMinutes())
                .graceMinutes(m.getGraceMinutes())
                .isNightShift(m.getIsNightShift())
                .color(m.getColor())
                .bgColor(m.getBgColor())
                .borderColor(m.getBorderColor())
                .isActive(m.getIsActive())
                .description(m.getDescription())
                .build();
    }

    private ShiftResponse toResponse(ShiftType type) {
        return ShiftResponse.builder()
                .code(type.getCode())
                .name(type.getName())
                .startTime(type.getShiftStart())
                .endTime(type.getShiftEnd())
                .durationHours(type.getDurationHours())
                .breakMinutes(type.getBreakMinutes())
                .graceMinutes(type.getGraceMinutes())
                .isNightShift(type.isNightShift())
                .isActive(true)
                .description(type.getDescription())
                .build();
    }

    private ShiftResponse toResponse(ResolvedShift s) {
        return ShiftResponse.builder()
                .code(s.code())
                .shortCode(s.code())
                .name(s.name())
                .startTime(s.startTime())
                .endTime(s.endTime())
                .durationHours(s.durationHours())
                .breakMinutes(s.breakMinutes())
                .graceMinutes(s.graceMinutes())
                .isNightShift(s.nightShift())
                .isActive(true)
                .build();
    }
}
