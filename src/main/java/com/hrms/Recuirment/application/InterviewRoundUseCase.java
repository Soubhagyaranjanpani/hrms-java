package com.hrms.Recuirment.application;

import com.hrms.Recuirment.domain.InterviewRound;
import com.hrms.Recuirment.dto.InterviewRoundReq;
import com.hrms.Recuirment.dto.InterviewRoundResponse;
import com.hrms.Recuirment.infrastructure.InterviewRoundRepository;
import com.hrms.common.utils.CurrentUser;
import com.hrms.master.domain.Department;
import com.hrms.master.infrastructure.DepartmentRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class InterviewRoundUseCase {
    @Autowired
    private final InterviewRoundRepository interviewRoundRepository;
    @Autowired
    private final DepartmentRepository departmentRepository;
    @Autowired
    private CurrentUser currentUser;


    public String saveInterviewRound(InterviewRoundReq createReq) {

        // Check whether the round code already exists
        if (interviewRoundRepository.existsByRoundCode(
                createReq.getRoundCode())) {

            throw new RuntimeException(
                    "Interview round code already exists: "
                            + createReq.getRoundCode()
            );
        }

        Department department = departmentRepository
                .findById(createReq.getDepartmentId())
                .orElseThrow(() ->
                        new RuntimeException("Department not found")
                );

        InterviewRound createObj = new InterviewRound();

        createObj.setRoundCode(createReq.getRoundCode());
        createObj.setRoundName(createReq.getRoundName());

        if (interviewRoundRepository.existsByRoundSequence(
                createReq.getRoundSequence())) {
            throw new RuntimeException("Round sequence already exists");
        }

        createObj.setRoundSequence(createReq.getRoundSequence());
        createObj.setMandatory(createReq.getMandatory());
        createObj.setMaximumScore(createReq.getMaximumScore());
        createObj.setPassingScore(createReq.getPassingScore());
        createObj.setStatus("y");
        createObj.setDepartment(department);
        createObj.setCreatedAt(LocalDateTime.now());
        createObj.setCreatedBy(
                currentUser.getEmployee().getFirstName()
        );

        interviewRoundRepository.save(createObj);

        return "Interview Round saved successfully";
    }

    public List<InterviewRoundResponse> getAllInterviewRound() {
        List<InterviewRoundResponse>interviewRoundList=interviewRoundRepository.findAll().stream().map(this::todto).toList();
        return interviewRoundList;
    }
    public List<InterviewRoundResponse> getInterviewRoundByDepartmentId(Long id) {
        List<InterviewRoundResponse>interviewRound=interviewRoundRepository.findByDepartmentId(id).stream().map(this::todto).toList();
        return interviewRound;
    }

    @Transactional
    public InterviewRoundResponse updateInterviewRoundById(Long id, InterviewRoundReq updatedData) {
        InterviewRound existingData = interviewRoundRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("interviewRound not found: " + id));

        // ✅ Pre-check unique constraints for friendly error
        if (!existingData.getRoundSequence().equals(updatedData.getRoundSequence())
                && interviewRoundRepository.existsByRoundSequenceAndIdNot(
                updatedData.getRoundSequence(), id)) {
            throw new RuntimeException(
                    "Round Sequence '" + updatedData.getRoundSequence() + "' is already used");
        }
        if (!existingData.getRoundCode().equals(updatedData.getRoundCode())
                && interviewRoundRepository.existsByRoundCodeAndIdNot(
                updatedData.getRoundCode(), id)) {
            throw new RuntimeException(
                    "Round Code '" + updatedData.getRoundCode() + "' already exists");
        }

        // ... rest of the update:
        existingData.setRoundCode(updatedData.getRoundCode());
        existingData.setRoundName(updatedData.getRoundName());
        existingData.setRoundSequence(updatedData.getRoundSequence());
        existingData.setMandatory(updatedData.getMandatory());
        existingData.setMaximumScore(updatedData.getMaximumScore());
        existingData.setPassingScore(updatedData.getPassingScore());
        existingData.setStatus(updatedData.getStatus());

        if (updatedData.getDepartmentId() != null) {
            Department department = departmentRepository.findById(updatedData.getDepartmentId())
                    .orElseThrow(() -> new RuntimeException(
                            "Department not found: " + updatedData.getDepartmentId()));
            existingData.setDepartment(department);
        }

        InterviewRound saved = interviewRoundRepository.save(existingData);
        return todto(saved);
    }
    public String updateInterviewRoundStatus(Long id) {
        Optional<InterviewRound>optionalData=interviewRoundRepository.findById(id);
        if(optionalData.isPresent()){
            InterviewRound existingData=optionalData.get();
            if("y".equals(existingData.getStatus())){
                existingData.setStatus("n");
            }else {
                existingData.setStatus("y");
            }
            interviewRoundRepository.save(existingData);
            return "update interviewRound successfully";
        }else{
            return "InterviewRound not found";
        }

    }

    private InterviewRoundResponse todto(InterviewRound interviewRound) {
        InterviewRoundResponse res=new InterviewRoundResponse();
        res.setId(interviewRound.getId());
        res.setRoundCode(interviewRound.getRoundCode());
        res.setRoundName(interviewRound.getRoundName());
        res.setRoundSequence(interviewRound.getRoundSequence());
        res.setMandatory(interviewRound.getMandatory());
        res.setMaximumScore(interviewRound.getMaximumScore());
        res.setPassingScore(interviewRound.getPassingScore());
        res.setDepartmentId(interviewRound.getDepartment().getId());
        res.setDepartmentName(interviewRound.getDepartment().getName());
        res.setStatus(interviewRound.getStatus());
        res.setLastChangeAt(LocalDateTime.now());
        res.setLastChangeBy(currentUser.getEmployee().getFirstName());
        return res;
    }
    private InterviewRound toentity(InterviewRoundResponse dto){
        InterviewRound response=new InterviewRound();
        response.setId(dto.getId());
        response.setRoundCode(dto.getRoundCode());
        response.setRoundName(dto.getRoundName());
        response.setRoundSequence(dto.getRoundSequence());
        response.setMandatory(dto.getMandatory());
        response.setMaximumScore(dto.getMaximumScore());
        response.setPassingScore(dto.getPassingScore());
        response.setStatus(dto.getStatus());

        Department department=new Department();
        department.setId(dto.getDepartmentId());
        department.setName(dto.getDepartmentName());
        response.setDepartment(department);
        return response;
    }

}
