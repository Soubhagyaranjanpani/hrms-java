package com.hrms.Recuirment.api;

import com.hrms.Recuirment.application.InterviewTypeUseCase;
import com.hrms.Recuirment.dto.InterviewTypeReq;
import com.hrms.Recuirment.dto.InterviewTypeResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("api/recuirment")
@RequiredArgsConstructor
public class InterviewTypeController {

    private final InterviewTypeUseCase interviewTypeUseCase;

    // CREATE — now returns the created entity
    @PostMapping("saveInterviewType")
    public InterviewTypeResponse createInterviewType(@RequestBody InterviewTypeReq createReq) {
        return interviewTypeUseCase.saveInterviewType(createReq);
    }

    // READ — all
    @GetMapping("getAllInterviewType")
    public List<InterviewTypeResponse> getAllInterviewType() {
        return interviewTypeUseCase.getAllInterviewType();
    }

    // READ — by mode
    @GetMapping("getInterviewTypeByInterviewModeId/{id}")
    public List<InterviewTypeResponse> interviewTypeByInterviewMode(@PathVariable Long id) {
        return interviewTypeUseCase.getInterviewTypeByInterviewMode(id);
    }

    // UPDATE — full record
    @PutMapping("updateInterviewTypeById/{id}")
    public InterviewTypeResponse updateById(
            @PathVariable Long id,
            @RequestBody InterviewTypeReq updatedData) {
        return interviewTypeUseCase.updateInterviewTypeById(id, updatedData);
    }

    // UPDATE — status only
    // Frontend sends full InterviewTypeReq; we read status from it.
    @PutMapping("updateInterviewTypeStatus/{id}")
    public String updateInterviewTypeStatus(
            @PathVariable Long id,
            @RequestBody(required = false) InterviewTypeReq body) {
        String status = (body != null) ? body.getStatus() : null;
        return interviewTypeUseCase.updateInterviewTypeStatus(id, status);
    }
}