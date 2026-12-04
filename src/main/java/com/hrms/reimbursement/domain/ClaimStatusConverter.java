package com.hrms.reimbursement.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class ClaimStatusConverter implements AttributeConverter<ClaimStatus, String> {

    @Override
    public String convertToDatabaseColumn(ClaimStatus attribute) {
        return attribute == null ? null : attribute.getLabel();
    }

    @Override
    public ClaimStatus convertToEntityAttribute(String dbData) {
        return dbData == null ? null : ClaimStatus.fromLabel(dbData);
    }
}
