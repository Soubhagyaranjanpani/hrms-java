
package com.hrms.master.application;


import com.hrms.Recuirment.domain.City;
import com.hrms.Recuirment.domain.Country;
import com.hrms.Recuirment.domain.State;
import com.hrms.Recuirment.infrastructure.CityRepository;
import com.hrms.Recuirment.infrastructure.CountryRepository;
import com.hrms.Recuirment.infrastructure.StateRepository;
import com.hrms.audit.application.AuditService;
import com.hrms.audit.domain.AuditAction;
import com.hrms.audit.domain.AuditModule;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.security.DefaultResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.master.domain.Branch;
import com.hrms.master.dto.BranchCreateReq;
import com.hrms.master.infrastructure.BranchRepository;


import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CreateBranchUseCase {

    private final BranchRepository branchRepository;
    private final CityRepository cityRepository;
    private final StateRepository stateRepository;
    private final CountryRepository countryRepository;
    private final AuditService auditService;

    public ApiResponse<DefaultResponse> execute(BranchCreateReq request) {

        if (branchRepository.existsByCode(request.getCode())) {
            throw new RuntimeException("Branch code already exists");
        }

        if (branchRepository.existsByName(request.getName())) {
            throw new RuntimeException("Branch name already exists");
        }

        // Fetch City
        City city = cityRepository.findById(request.getCityId())
                .orElseThrow(() ->
                        new RuntimeException("City not found"));

        // Fetch State
        State state = stateRepository.findById(request.getStateId())
                .orElseThrow(() ->
                        new RuntimeException("State not found"));

        // Fetch Country
        Country country = countryRepository.findById(request.getCountryId())
                .orElseThrow(() ->
                        new RuntimeException("Country not found"));

        // Create Branch
        Branch branch = new Branch();

        branch.setCode(request.getCode());
        branch.setName(request.getName());
        branch.setAddress(request.getAddress());

        // Set Many-to-One relationships
        branch.setCity(city);
        branch.setState(state);
        branch.setCountry(country);

        branch.setPincode(request.getPincode());

        Branch savedBranch = branchRepository.save(branch);

        // Audit Log
        auditService.log(
                AuditModule.EMPLOYEE,
                AuditAction.CREATE,
                "Branch created: " + savedBranch.getName() +
                        " (" + savedBranch.getCode() + ")",
                null,
                "Branch",
                null,
                savedBranch.getName(),
                "New branch created with code: " +
                        savedBranch.getCode() +
                        ", City ID: " + request.getCityId(),
                savedBranch.getId()
        );

        DefaultResponse res = new DefaultResponse();
        res.setMsg("Branch Created Successfully");

        return ResponseUtils.createSuccessResponse(res, null);
    }
}
