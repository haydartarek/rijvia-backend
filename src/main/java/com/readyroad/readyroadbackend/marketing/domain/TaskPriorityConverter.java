package com.readyroad.readyroadbackend.marketing.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class TaskPriorityConverter implements AttributeConverter<TaskPriority, Short> {

    @Override
    public Short convertToDatabaseColumn(TaskPriority attribute) {
        return (short) (attribute == null ? TaskPriority.NORMAL.value() : attribute.value());
    }

    @Override
    public TaskPriority convertToEntityAttribute(Short storedPriority) {
        Integer dbData = storedPriority == null ? null : storedPriority.intValue();
        return dbData == null ? TaskPriority.NORMAL : TaskPriority.fromValue(dbData);
    }
}
