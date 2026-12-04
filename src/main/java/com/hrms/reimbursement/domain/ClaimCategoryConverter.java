package com.hrms.reimbursement.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class ClaimCategoryConverter implements AttributeConverter<ClaimCategory, String> {

    @Override
    public String convertToDatabaseColumn(ClaimCategory attribute) {
        return attribute == null ? null : attribute.getLabel();
    }

    @Override
    public ClaimCategory convertToEntityAttribute(String dbData) {
        return dbData == null ? null : ClaimCategory.fromLabel(dbData);
    }
}
