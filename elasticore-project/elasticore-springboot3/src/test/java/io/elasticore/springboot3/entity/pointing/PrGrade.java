package io.elasticore.springboot3.entity.pointing;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Kept by its code. */
public enum PrGrade {
    GOOD("G"),
    BAD("B");

    private final String code;

    PrGrade(String code) {
        this.code = code;
    }

    @Converter(autoApply = true)
    public static class Codes implements AttributeConverter<PrGrade, String> {
        @Override
        public String convertToDatabaseColumn(PrGrade grade) {
            return grade == null ? null : grade.code;
        }

        @Override
        public PrGrade convertToEntityAttribute(String code) {
            for (PrGrade grade : values()) if (grade.code.equals(code)) return grade;
            return null;
        }
    }
}
