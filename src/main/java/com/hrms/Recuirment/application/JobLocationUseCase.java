package com.hrms.Recuirment.application;

import com.hrms.Recuirment.domain.*;
import com.hrms.Recuirment.dto.JobLocationReq;
import com.hrms.Recuirment.dto.JobLocationResponse;
import com.hrms.Recuirment.infrastructure.*;
import com.hrms.common.utils.CurrentUser;
import com.hrms.master.domain.Branch;
import com.hrms.master.infrastructure.BranchRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class JobLocationUseCase {

    @Autowired
    private final JobLocationRepository jobLocationRepository;
    @Autowired
    private final BranchRepository branchRepository;
    @Autowired
    private final CountryRepository countryRepository;
    @Autowired
    private final StateRepository stateRepository;
    @Autowired
    private final CityRepository cityRepository;
    @Autowired
    private final WorkModeRepository workModeRepository;
    @Autowired
    private final CurrentUser currentUser;

    private String currentUserName() {
        try {
            if (currentUser != null && currentUser.getEmployee() != null
                    && currentUser.getEmployee().getFirstName() != null) {
                return currentUser.getEmployee().getFirstName();
            }
        } catch (Exception ignored) {}
        return "system";
    }

    public String saveLocation(JobLocationReq locationReq) {
        Branch branch = branchRepository.findById(locationReq.getBranchId())
                .orElseThrow(() -> new RuntimeException("Branch not found"));
        Country country = countryRepository.findById(locationReq.getCountryId())
                .orElseThrow(() -> new RuntimeException("Country not found"));
        State state = stateRepository.findById(locationReq.getStateId())
                .orElseThrow(() -> new RuntimeException("State not found"));
        City city = cityRepository.findById(locationReq.getCityId())
                .orElseThrow(() -> new RuntimeException("City not found"));
        WorkMode workMode = workModeRepository.findById(locationReq.getWorkModeId())
                .orElseThrow(() -> new RuntimeException("WorkMode not found"));

        JobLocation createObj = new JobLocation();
        createObj.setLocationCode(locationReq.getLocationCode());
        createObj.setLocationName(locationReq.getLocationName());
        createObj.setPinCode(locationReq.getPinCode());
        createObj.setDescription(locationReq.getDescription());
        createObj.setStatus("y");                          // lowercase to match toggle check
        createObj.setBranch(branch);
        createObj.setCountry(country);
        createObj.setState(state);
        createObj.setCity(city);
        createObj.setWorkMode(workMode);
        createObj.setCreatedAt(LocalDateTime.now());
        createObj.setCreatedBy(currentUserName());

        jobLocationRepository.save(createObj);
        return "Save location successfully";
    }

    @Transactional(readOnly = true)
    public List<JobLocationResponse> getJobLocation() {
        return jobLocationRepository.findAll()
                .stream()
                .map(this::todto)
                .toList();
    }

    public JobLocationResponse updateById(Long id, JobLocationReq updatedData) {
        JobLocation existingData = jobLocationRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("JobLocation not found with id " + id));

        existingData.setLocationCode(updatedData.getLocationCode());
        existingData.setLocationName(updatedData.getLocationName());
        existingData.setPinCode(updatedData.getPinCode());
        existingData.setDescription(updatedData.getDescription());

        Branch branch = branchRepository.findById(updatedData.getBranchId())
                .orElseThrow(() -> new RuntimeException("Branch not found with id " + updatedData.getBranchId()));
        existingData.setBranch(branch);

        Country country = countryRepository.findById(updatedData.getCountryId())
                .orElseThrow(() -> new RuntimeException("Country not found with id " + updatedData.getCountryId()));
        existingData.setCountry(country);

        State state = stateRepository.findById(updatedData.getStateId())
                .orElseThrow(() -> new RuntimeException("State not found with id " + updatedData.getStateId()));
        existingData.setState(state);

        City city = cityRepository.findById(updatedData.getCityId())
                .orElseThrow(() -> new RuntimeException("City not found with id " + updatedData.getCityId()));
        existingData.setCity(city);

        WorkMode workMode = workModeRepository.findById(updatedData.getWorkModeId())
                .orElseThrow(() -> new RuntimeException("workmode not found with id " + updatedData.getWorkModeId()));
        existingData.setWorkMode(workMode);              // fixed: was setting city again

        JobLocation savedData = jobLocationRepository.save(existingData);
        return todto(savedData);
    }

    public String updateStatusById(Long id) {
        Optional<JobLocation> optionalData = jobLocationRepository.findById(id);
        if (optionalData.isPresent()) {
            JobLocation existingData = optionalData.get();
            if ("y".equalsIgnoreCase(existingData.getStatus())) {
                existingData.setStatus("n");
            } else {
                existingData.setStatus("y");
            }
            jobLocationRepository.save(existingData);
            return "updated jobLocation successfully";
        }
        return "JobLocation not found";
    }

    private JobLocationResponse todto(JobLocation jobLocation) {
        JobLocationResponse res = new JobLocationResponse();
        res.setId(jobLocation.getId());
        res.setLocationCode(jobLocation.getLocationCode());
        res.setLocationName(jobLocation.getLocationName());   // fixed: was missing
        res.setPinCode(jobLocation.getPinCode());
        res.setDescription(jobLocation.getDescription());
        res.setStatus(jobLocation.getStatus());
        res.setLastChangeAt(jobLocation.getCreatedAt() != null ? jobLocation.getCreatedAt() : LocalDateTime.now());
        res.setLastChangeBy(jobLocation.getCreatedBy() != null ? jobLocation.getCreatedBy() : currentUserName());

        if (jobLocation.getBranch() != null) {
            res.setBranchId(jobLocation.getBranch().getId());
            res.setBranchName(jobLocation.getBranch().getName());
        }
        if (jobLocation.getCountry() != null) {
            res.setCountryId(jobLocation.getCountry().getId());
            res.setCountryName(jobLocation.getCountry().getCountryName());
        }
        if (jobLocation.getState() != null) {
            res.setStateId(jobLocation.getState().getId());
            res.setStateName(jobLocation.getState().getStateName());
        }
        if (jobLocation.getCity() != null) {
            res.setCityId(jobLocation.getCity().getId());
            res.setCityName(jobLocation.getCity().getCityName());
        }
        if (jobLocation.getWorkMode() != null) {
            res.setWorkModeId(jobLocation.getWorkMode().getId());
            res.setWorkModeName(jobLocation.getWorkMode().getWorkModeName());
        }
        return res;
    }

    private JobLocation toentity(JobLocationResponse dto) {
        JobLocation res = new JobLocation();
        res.setId(dto.getId());
        res.setLocationCode(dto.getLocationCode());
        res.setLocationName(dto.getLocationName());
        res.setPinCode(dto.getPinCode());
        res.setDescription(dto.getDescription());
        res.setStatus(dto.getStatus());

        Branch branch = new Branch();
        branch.setId(dto.getBranchId());
        res.setBranch(branch);

        Country country = new Country();
        country.setId(dto.getCountryId());
        res.setCountry(country);

        State state = new State();
        state.setId(dto.getStateId());
        res.setState(state);

        City city = new City();
        city.setId(dto.getCityId());
        res.setCity(city);

        WorkMode workMode = new WorkMode();
        workMode.setId(dto.getWorkModeId());   // fixed: was dto.getCityId()
        res.setWorkMode(workMode);
        return res;
    }
}