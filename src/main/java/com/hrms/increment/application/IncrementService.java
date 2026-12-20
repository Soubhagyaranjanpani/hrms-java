package com.hrms.increment.application;

import com.hrms.common.utils.CurrentUser;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.increment.domain.IncrementCycle;
import com.hrms.increment.domain.IncrementCycleStatus;
import com.hrms.increment.domain.IncrementProposal;
import com.hrms.increment.domain.IncrementProposalStatus;
import com.hrms.increment.dto.*;
import com.hrms.increment.infrastructure.IncrementCycleRepository;
import com.hrms.increment.infrastructure.IncrementProposalRepository;
import com.hrms.master.domain.RevisionReason;
import com.hrms.master.infrastructure.RevisionReasonRepository;
import com.hrms.payrevision.application.CreatePayRevisionUseCase;
import com.hrms.payrevision.domain.PayRevisionRecord;
import com.hrms.payrevision.dto.CreatePayRevisionRequest;
import com.hrms.payrevision.infrastructure.PayRevisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class IncrementService {

    private final IncrementCycleRepository cycleRepository;
    private final IncrementProposalRepository proposalRepository;
    private final EmployeeRepository employeeRepository;
    private final RevisionReasonRepository reasonRepository;
    private final PayRevisionRepository payRevisionRepository;
    private final CreatePayRevisionUseCase createPayRevisionUseCase;
    private final IncrementMapper mapper;
    private final CurrentUser currentUser;

    @Transactional
    public IncrementCycleResponse createCycle(CreateIncrementCycleRequest req) {
        RevisionReason reason = reasonRepository.findById(req.getReasonId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Pay revision reason not found: " + req.getReasonId()));

        IncrementCycle cycle = new IncrementCycle();
        cycle.setCycleName(req.getCycleName());
        cycle.setEffectiveDate(req.getEffectiveDate());
        cycle.setReason(reason);
        cycle.setDefaultIncrementPercent(req.getDefaultIncrementPercent());
        cycle.setCreatedBy(currentUser.getEmployee().getEmployeeCode());

        return mapper.toResponse(cycleRepository.save(cycle));
    }

    @Transactional
    public List<IncrementProposalResponse> generateProposals(Long cycleId, GenerateProposalsRequest req) {
        IncrementCycle cycle = requireCycle(cycleId);

        if (req.getEmployeeIds() == null || req.getEmployeeIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeIds must not be empty");
        }

        return req.getEmployeeIds().stream()
                .map(empId -> generateOne(cycle, empId))
                .map(mapper::toResponse)
                .toList();
    }

    private IncrementProposal generateOne(IncrementCycle cycle, Long employeeId) {
        IncrementProposal existing = proposalRepository.findByCycle_IdAndEmployee_Id(cycle.getId(), employeeId)
                .orElse(null);
        if (existing != null) return existing; // don't duplicate/overwrite an existing proposal

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found: " + employeeId));

        // Same baseline resolution CreatePayRevisionUseCase already uses: latest
        // PayRevisionRecord's revised scale, or 0.0 if this employee has none yet.
        List<PayRevisionRecord> history = payRevisionRepository
                .findByEmployee_IdAndIsDeletedFalseOrderByEffectiveDateDesc(employeeId);
        double currentMin = 0.0, currentMax = 0.0;
        if (!history.isEmpty()) {
            PayRevisionRecord last = history.get(0);
            currentMin = last.getRevisedPayScaleMin() != null ? last.getRevisedPayScaleMin() : 0.0;
            currentMax = last.getRevisedPayScaleMax() != null ? last.getRevisedPayScaleMax() : 0.0;
        }

        double percent = cycle.getDefaultIncrementPercent();
        double factor = 1 + (percent / 100.0);
        double newMin = currentMin * factor;
        double newMax = currentMax * factor;

        IncrementProposal proposal = new IncrementProposal();
        proposal.setCycle(cycle);
        proposal.setEmployee(employee);
        proposal.setCurrentPayScaleMin(currentMin);
        proposal.setCurrentPayScaleMax(currentMax);
        proposal.setIncrementPercent(percent);
        proposal.setNewPayScaleMin(newMin);
        proposal.setNewPayScaleMax(newMax);
        proposal.setIncrementAmount(newMax - currentMax);

        return proposalRepository.save(proposal);
    }

    @Transactional
    public IncrementProposalResponse updateProposal(Long proposalId, UpdateProposalRequest req) {
        IncrementProposal proposal = requireProposalStatus(proposalId, IncrementProposalStatus.PROPOSED, "update");

        double percent = req.getIncrementPercent() != null ? req.getIncrementPercent() : proposal.getIncrementPercent();
        double factor = 1 + (percent / 100.0);
        double newMin = proposal.getCurrentPayScaleMin() * factor;
        double newMax = proposal.getCurrentPayScaleMax() * factor;

        proposal.setIncrementPercent(percent);
        proposal.setNewPayScaleMin(newMin);
        proposal.setNewPayScaleMax(newMax);
        proposal.setIncrementAmount(newMax - proposal.getCurrentPayScaleMax());

        return mapper.toResponse(proposalRepository.save(proposal));
    }

    @Transactional
    public IncrementProposalResponse approveProposal(Long proposalId, String remarks) {
        IncrementProposal proposal = requireProposalStatus(proposalId, IncrementProposalStatus.PROPOSED, "approve");
        proposal.setStatus(IncrementProposalStatus.APPROVED);
        proposal.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        proposal.setApprovedOn(LocalDateTime.now());
        if (remarks != null) proposal.setRemarks(remarks);
        return mapper.toResponse(proposalRepository.save(proposal));
    }

    @Transactional
    public IncrementProposalResponse rejectProposal(Long proposalId, String remarks) {
        IncrementProposal proposal = requireProposalStatus(proposalId, IncrementProposalStatus.PROPOSED, "reject");
        proposal.setStatus(IncrementProposalStatus.REJECTED);
        proposal.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        proposal.setApprovedOn(LocalDateTime.now());
        proposal.setRemarks(remarks);
        return mapper.toResponse(proposalRepository.save(proposal));
    }

    /** Turns one APPROVED proposal into a real PayRevisionRecord via the existing use case. */
    @Transactional
    public IncrementProposalResponse applyProposal(Long proposalId) {
        IncrementProposal proposal = requireProposalStatus(proposalId, IncrementProposalStatus.APPROVED, "apply");

        CreatePayRevisionRequest revisionReq = new CreatePayRevisionRequest();
        revisionReq.setEmployeeId(proposal.getEmployee().getId());
        revisionReq.setPayRevisionOrderNumber("INC-" + proposal.getCycle().getId() + "-" + proposal.getEmployee().getEmployeeCode());
        revisionReq.setEffectiveDate(proposal.getCycle().getEffectiveDate());
        revisionReq.setPreviousPayScaleMin(proposal.getCurrentPayScaleMin());
        revisionReq.setPreviousPayScaleMax(proposal.getCurrentPayScaleMax());
        revisionReq.setRevisedPayScaleMin(proposal.getNewPayScaleMin());
        revisionReq.setRevisedPayScaleMax(proposal.getNewPayScaleMax());
        revisionReq.setReasonId(proposal.getCycle().getReason().getId());
        revisionReq.setRemarks("Applied from increment cycle: " + proposal.getCycle().getCycleName());

        var revisionResponse = createPayRevisionUseCase.execute(revisionReq);

        proposal.setStatus(IncrementProposalStatus.APPLIED);
        proposal.setPayRevisionId(revisionResponse.getId());
        return mapper.toResponse(proposalRepository.save(proposal));
    }

    @Transactional
    public List<IncrementProposalResponse> applyAllApproved(Long cycleId) {
        requireCycle(cycleId);
        List<IncrementProposal> approved = proposalRepository
                .findByCycle_IdAndStatus(cycleId, IncrementProposalStatus.APPROVED);
        return approved.stream()
                .map(p -> applyProposal(p.getId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<IncrementProposalResponse> getMyIncrements() {
        Long employeeId = currentUser.getEmployee().getId();
        return proposalRepository.findByEmployee_IdOrderByIdDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<IncrementProposalResponse> getByEmployee(Long employeeId) {
        return proposalRepository.findByEmployee_IdOrderByIdDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<IncrementProposalResponse> listByCycle(Long cycleId, IncrementProposalStatus status) {
        List<IncrementProposal> proposals = status != null
                ? proposalRepository.findByCycle_IdAndStatus(cycleId, status)
                : proposalRepository.findByCycle_Id(cycleId);
        return proposals.stream().map(mapper::toResponse).toList();
    }

    private IncrementCycle requireCycle(Long cycleId) {
        return cycleRepository.findById(cycleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Increment cycle not found: " + cycleId));
    }

    private IncrementProposal requireProposalStatus(Long id, IncrementProposalStatus required, String action) {
        IncrementProposal proposal = proposalRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Increment proposal not found: " + id));
        if (proposal.getStatus() != required) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot " + action + " an increment proposal in status " + proposal.getStatus());
        }
        return proposal;
    }
}
