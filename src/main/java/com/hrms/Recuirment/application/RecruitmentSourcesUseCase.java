package com.hrms.Recuirment.application;

import com.hrms.Recuirment.domain.RecruitmentSources;
import com.hrms.Recuirment.dto.RecruitmentSourcesReq;
import com.hrms.Recuirment.dto.RecruitmentSourcesResponse;
import com.hrms.Recuirment.infrastructure.RecruitmentSourceRepository;
import com.hrms.master.domain.SourceCategory;
import com.hrms.master.infrastructure.SourceCategoryRepository;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;

import java.util.List;
import java.util.Optional;

@Service
public class RecruitmentSourcesUseCase {

    private RecruitmentSourceRepository recruitmentSourceRepository;
    private SourceCategoryRepository sourceCategoryRepository;


    public RecruitmentSourcesUseCase(
            RecruitmentSourceRepository repository,
            SourceCategoryRepository sourceCategoryRepository) {

        this.recruitmentSourceRepository = repository;
        this.sourceCategoryRepository = sourceCategoryRepository;
    }

    // CREATE
    public RecruitmentSourcesResponse createRecruitmentSource(
            RecruitmentSourcesReq recruitmentSources) {

        RecruitmentSources obj = new RecruitmentSources();

        obj.setSourceCode(recruitmentSources.getSourceCode());
        obj.setSourceName(recruitmentSources.getSourceName());
        obj.setDisplaySequence(recruitmentSources.getDisplaySequence());
        obj.setDescription(recruitmentSources.getDescription());
        obj.setStatus(true);

        SourceCategory category = sourceCategoryRepository
                .findById(recruitmentSources.getCategory())
                .orElseThrow(() ->
                        new RuntimeException(
                                "Source Category not found with id: "
                                        + recruitmentSources.getCategory()
                        ));


        obj.setCategory(category);

        obj.setCreatedAt(LocalDateTime.now());
        obj.setCreatedBy("SYSTEM");

        //return recruitmentSourceRepository.save(obj);
        RecruitmentSources saved =
                recruitmentSourceRepository.save(obj);

        return todto(saved);
    }

    // GET ALL
    public List<RecruitmentSourcesResponse> getAllRecruitmentSource() {

        return recruitmentSourceRepository.findAll().stream().map(this::todto).toList();
    }

    public RecruitmentSourcesResponse todto(RecruitmentSources recruitmentSources) {
        RecruitmentSourcesResponse res=new RecruitmentSourcesResponse();
        res.setId(recruitmentSources.getId());
        res.setSourceCode(recruitmentSources.getSourceCode());
        res.setSourceName(recruitmentSources.getSourceName());
        res.setDescription(recruitmentSources.getDescription());
        res.setDisplaySequence(recruitmentSources.getDisplaySequence());
        res.setCategoryId(recruitmentSources.getCategory().getId());
        res.setCategoryName(recruitmentSources.getCategory().getName());
        //res.setCategoryId(recruitmentSources.getCategory().getId());
        res.setStatus(recruitmentSources.getStatus());
        return res;
    }



    public RecruitmentSources toentity(RecruitmentSources dto){
        RecruitmentSources res = new RecruitmentSources();
        res.setId(dto.getId());
        res.setSourceCode(dto.getSourceCode());
        res.setSourceName(dto.getSourceName());
        res.setDescription(dto.getDescription());
        res.setDisplaySequence(dto.getDisplaySequence());
        res.setStatus(dto.getStatus());
        return res;
    }


    // UPDATE
    public RecruitmentSourcesResponse updateRecruitmentSource(
            Long id,
            RecruitmentSourcesReq recruitmentSources) {

        RecruitmentSources existing =
                recruitmentSourceRepository.findById(id)
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "Recruitment Source not found"));

        existing.setSourceName(recruitmentSources.getSourceName());

//        Optional<SourceCategory> sc = sourceCategoryRepository.findById(recruitmentSources.getCategory());
//        existing.setCategory(sc.get());
        SourceCategory sourceCategory =
                sourceCategoryRepository.findById(recruitmentSources.getCategory())
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "Source Category not found with id: "
                                                + recruitmentSources.getCategory()));

        existing.setCategory(sourceCategory);
        existing.setDescription(recruitmentSources.getDescription());
        existing.setDisplaySequence(
                recruitmentSources.getDisplaySequence());

        //return recruitmentSourceRepository.save(existing);
        RecruitmentSources saved =
                recruitmentSourceRepository.save(existing);

        return todto(saved);
    }

    // STATUS CHANGE
    public RecruitmentSources changeStatus(
            Long id,
            Boolean status) {

        RecruitmentSources existing =
                recruitmentSourceRepository.findById(id)
                        .orElseThrow(() ->
                                new RuntimeException(
                                        "Recruitment Source not found"));

        existing.setStatus(status);

        return recruitmentSourceRepository.save(existing);
    }




}