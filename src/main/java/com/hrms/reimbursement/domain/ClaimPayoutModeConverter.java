package com.hrms.reimbursement.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class ClaimPayoutModeConverter implements AttributeConverter<ClaimPayoutMode, String> {

    @Override
    public String convertToDatabaseColumn(ClaimPayoutMode attribute) {
        return attribute == null ? null : attribute.getLabel();
    }

    @Override
    public ClaimPayoutMode convertToEntityAttribute(String dbData) {
        return dbData == null ? null : ClaimPayoutMode.fromLabel(dbData);
    }
}
