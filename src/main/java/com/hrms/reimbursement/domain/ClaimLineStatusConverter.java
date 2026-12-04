package com.hrms.reimbursement.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class ClaimLineStatusConverter implements AttributeConverter<ClaimLineStatus, String> {

    @Override
    public String convertToDatabaseColumn(ClaimLineStatus attribute) {
        return attribute == null ? null : attribute.getLabel();
    }

    @Override
    public ClaimLineStatus convertToEntityAttribute(String dbData) {
        return dbData == null ? null : ClaimLineStatus.fromLabel(dbData);
    }
}