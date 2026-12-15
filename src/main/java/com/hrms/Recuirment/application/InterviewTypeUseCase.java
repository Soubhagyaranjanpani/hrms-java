package com.hrms.Recuirment.application;

import com.hrms.Recuirment.domain.InterviewMode;
import com.hrms.Recuirment.domain.InterviewType;
import com.hrms.Recuirment.dto.InterviewTypeReq;
import com.hrms.Recuirment.dto.InterviewTypeResponse;
import com.hrms.Recuirment.infrastructure.InterviewModeRepository;
import com.hrms.Recuirment.infrastructure.InterviewTypeRepository;
import com.hrms.common.utils.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class InterviewTypeUseCase {

    private final InterviewTypeRepository interviewTypeRepository;
    private final InterviewModeRepository interviewModeRepository;
    private final CurrentUser currentUser;

    // ============================================
    // CREATE
    // ============================================
    @Transactional
    public InterviewTypeResponse saveInterviewType(InterviewTypeReq createReq) {
        InterviewMode interviewMode = interviewModeRepository
                .findById(createReq.getInterviewModeId())
                .orElseThrow(() -> new RuntimeException(
                        "interviewMode not found: " + createReq.getInterviewModeId()));

        InterviewType createObj = new InterviewType();
        createObj.setInterviewTypeCode(createReq.getInterviewTypeCode());
        createObj.setInterviewTypeName(createReq.getInterviewTypeName());
        createObj.setDescription(createReq.getDescription());
        createObj.setStatus("y");
        createObj.setInterviewMode(interviewMode);
        createObj.setCreatedBy(currentUser.getEmployee().getFirstName());
        // createdAt is auto-filled by @CreationTimestamp

        InterviewType saved = interviewTypeRepository.save(createObj);
        return todto(saved);
    }

    // ============================================
    // READ — ALL
    // ============================================
    @Transactional(readOnly = true)
    public List<InterviewTypeResponse> getAllInterviewType() {
        return interviewTypeRepository.findAll()
                .stream()
                .map(this::todto)
                .toList();
    }

    // ============================================
    // READ — BY MODE
    // ============================================
    @Transactional(readOnly = true)
    public List<InterviewTypeResponse> getInterviewTypeByInterviewMode(Long id) {
        return interviewTypeRepository.findByInterviewModeId(id)
                .stream()
                .map(this::todto)
                .toList();
    }

    // ============================================
    // UPDATE
    // ============================================
    @Transactional
    public InterviewTypeResponse updateInterviewTypeById(Long id, InterviewTypeReq updatedData) {
        InterviewType existingData = interviewTypeRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("interviewType not found: " + id));

        existingData.setInterviewTypeCode(updatedData.getInterviewTypeCode());
        existingData.setInterviewTypeName(updatedData.getInterviewTypeName());
        existingData.setDescription(updatedData.getDescription());
        existingData.setStatus(updatedData.getStatus());

        InterviewMode interviewMode = interviewModeRepository
                .findById(updatedData.getInterviewModeId())
                .orElseThrow(() -> new RuntimeException(
                        "interviewMode not found: " + updatedData.getInterviewModeId()));
        existingData.setInterviewMode(interviewMode);

        InterviewType saved = interviewTypeRepository.save(existingData);
        return todto(saved);
    }

    // ============================================
    // STATUS UPDATE
    // Accepts explicit status from frontend.
    // Falls back to toggle if null/blank.
    // ============================================
    @Transactional
    public String updateInterviewTypeStatus(Long id, String status) {
        InterviewType existing = interviewTypeRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("interviewType not found: " + id));

        if (status != null && !status.isBlank()) {
            existing.setStatus(status);
        } else {
            existing.setStatus("y".equals(existing.getStatus()) ? "n" : "y");
        }

        interviewTypeRepository.save(existing);
        return "InterviewType status updated successfully";
    }

    // ============================================
    // MAPPER — Entity -> Response
    // ============================================
    private InterviewTypeResponse todto(InterviewType interviewType) {
        InterviewTypeResponse res = new InterviewTypeResponse();

        res.setId(interviewType.getId());
        res.setInterviewTypeCode(interviewType.getInterviewTypeCode());
        res.setInterviewTypeName(interviewType.getInterviewTypeName());
        res.setDescription(interviewType.getDescription());
        res.setStatus(interviewType.getStatus());

        // ✅ FIX: read interviewModeId from the related entity
        if (interviewType.getInterviewMode() != null) {
            res.setInterviewModeId(interviewType.getInterviewMode().getId());
        }

        // ✅ Your entity only has createdAt / createdBy (no updated fields)
        res.setLastChangeAt(interviewType.getCreatedAt());
        res.setLastChangeBy(interviewType.getCreatedBy());

        return res;
    }
}