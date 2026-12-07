package com.hrms.employee.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.hrms.employee.dto.ExperienceDto;
import com.hrms.employee.dto.NomineeDto;
import com.hrms.employee.dto.QualificationDto;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.List;

public class JsonListConverters {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public abstract static class Base<T> implements AttributeConverter<List<T>, String> {

        private final TypeReference<List<T>> type;

        protected Base(TypeReference<List<T>> type) {
            this.type = type;
        }

        @Override
        public String convertToDatabaseColumn(List<T> attribute) {
            try {
                return MAPPER.writeValueAsString(attribute == null ? new ArrayList<T>() : attribute);
            } catch (Exception e) {
                throw new IllegalStateException("JSON write failed", e);
            }
        }

        @Override
        public List<T> convertToEntityAttribute(String dbData) {
            try {
                if (dbData == null || dbData.isBlank()) return new ArrayList<>();
                return MAPPER.readValue(dbData, type);
            } catch (Exception e) {
                throw new IllegalStateException("JSON read failed", e);
            }
        }
    }

    @Converter
    public static class StringList extends Base<String> {
        public StringList() { super(new TypeReference<>() {}); }
    }

    @Converter
    public static class QualificationList extends Base<QualificationDto> {
        public QualificationList() { super(new TypeReference<>() {}); }
    }

    @Converter
    public static class ExperienceList extends Base<ExperienceDto> {
        public ExperienceList() { super(new TypeReference<>() {}); }
    }

    @Converter
    public static class NomineeList extends Base<NomineeDto> {
        public NomineeList() { super(new TypeReference<>() {}); }
    }
}