package com.running.studio.activity.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class ActivityDtos {
    private ActivityDtos() {}
    public record Write(
        @NotBlank @Size(max=100) String activityName,
        @NotBlank @Pattern(regexp="OUTDOOR_RUN|INDOOR_RUN|TRAIL_RUN") String sportType,
        @NotNull @PastOrPresent Instant startTime,
        @NotNull @DecimalMin("0.001") @DecimalMax("10000000") BigDecimal distanceM,
        @NotNull @Min(1) @Max(604800) Integer durationS,
        @Min(1) @Max(604800) Integer movingDurationS,
        @Min(1) @Max(300) Integer averageHeartRate,
        @Min(1) @Max(300) Integer maxHeartRate,
        @Min(1) @Max(300) Integer averageCadence,
        @DecimalMin("0") @DecimalMax("100000") BigDecimal totalAscent,
        @DecimalMin("0") @DecimalMax("100000") BigDecimal calories,
        @Size(max=500) String notes,
        @Min(0) Integer version) {}
    public record View(String id,String activityName,String sportType,String providerCode,String sourceLabel,Instant startTime,
        BigDecimal distanceM,Integer durationS,Integer movingDurationS,BigDecimal averagePaceSeconds,String paceBasis,
        Integer averageHeartRate,Integer maxHeartRate,Integer averageCadence,BigDecimal totalAscent,BigDecimal calories,
        BigDecimal vo2max,BigDecimal trainingLoadValue,String notes,int version,boolean editable,boolean gpsAvailable,boolean samplesAvailable,
        Instant createdAt,Instant updatedAt,String trainingCode,String trainingKind,String trainingLabel,String trainingLabelEn,String routeStatus,
        Long raceEventId,String raceName,String raceShortName,String raceCategory,String raceMatchType) {}
    public record Summary(long runCount,BigDecimal distanceM,Long durationS,long distanceSamples,long durationSamples) {}
    public record Page(List<View> records,long total,int page,int pageSize,Summary summary) {}
}
