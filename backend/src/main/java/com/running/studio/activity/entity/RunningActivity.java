package com.running.studio.activity.entity;

import com.baomidou.mybatisplus.annotation.*;
import java.time.LocalDateTime;
import java.math.BigDecimal;

@TableName("running_activity")
public class RunningActivity {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long userId;
    private String providerCode;
    private String externalActivityId;
    private Long deviceConfigId;
    private Integer externalSportType;
    private String sportType;
    private String activityName;
    private LocalDateTime startTime;
    private BigDecimal distanceM;
    private Integer durationS;
    private Integer movingDurationS;
    private Integer averageHeartRate;
    private Integer maxHeartRate;
    private Integer averageCadence;
    private BigDecimal totalAscent;
    private BigDecimal calories;
    private BigDecimal vo2max;
    private BigDecimal trainingLoadValue;
    private String trainingCode;
    private String trainingKind;
    private String trainingLabel;
    private String trainingLabelEn;
    private String routeStatus;
    private Long raceEventId;
    private String raceCategory;
    private String raceMatchType;
    private Boolean raceMatchDismissed;
    private String notes;
    private Integer version;
    private Boolean deleted;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime deletedAt;
    public String getTrainingCode() { return trainingCode; }
    public void setTrainingCode(String value) { this.trainingCode = value; }
    public String getTrainingKind() { return trainingKind; }
    public void setTrainingKind(String value) { this.trainingKind = value; }
    public String getTrainingLabel() { return trainingLabel; }
    public void setTrainingLabel(String value) { this.trainingLabel = value; }
    public String getTrainingLabelEn() { return trainingLabelEn; }
    public void setTrainingLabelEn(String value) { this.trainingLabelEn = value; }
    public Long getRaceEventId() { return raceEventId; }
    public void setRaceEventId(Long value) { this.raceEventId = value; }
    public String getRaceCategory() { return raceCategory; }
    public void setRaceCategory(String value) { this.raceCategory = value; }
    public String getRaceMatchType() { return raceMatchType; }
    public void setRaceMatchType(String value) { this.raceMatchType = value; }
    public Boolean getRaceMatchDismissed() { return raceMatchDismissed; }
    public void setRaceMatchDismissed(Boolean value) { this.raceMatchDismissed = value; }
    public String getRouteStatus() { return routeStatus; }
    public void setRouteStatus(String value) { this.routeStatus = value; }
    public Long getId() { return id; }
    public void setId(Long value) { this.id = value; }
    public Long getUserId() { return userId; }
    public void setUserId(Long value) { this.userId = value; }
    public String getProviderCode() { return providerCode; }
    public void setProviderCode(String value) { this.providerCode = value; }
    public String getExternalActivityId() { return externalActivityId; }
    public void setExternalActivityId(String value) { this.externalActivityId = value; }
    public Long getDeviceConfigId(){return deviceConfigId;}
    public void setDeviceConfigId(Long value){deviceConfigId=value;}
    public Integer getExternalSportType(){return externalSportType;}
    public void setExternalSportType(Integer value){externalSportType=value;}
    public String getSportType() { return sportType; }
    public void setSportType(String value) { this.sportType = value; }
    public String getActivityName() { return activityName; }
    public void setActivityName(String value) { this.activityName = value; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime value) { this.startTime = value; }
    public BigDecimal getDistanceM() { return distanceM; }
    public void setDistanceM(BigDecimal value) { this.distanceM = value; }
    public Integer getDurationS() { return durationS; }
    public void setDurationS(Integer value) { this.durationS = value; }
    public Integer getMovingDurationS() { return movingDurationS; }
    public void setMovingDurationS(Integer value) { this.movingDurationS = value; }
    public Integer getAverageHeartRate() { return averageHeartRate; }
    public void setAverageHeartRate(Integer value) { this.averageHeartRate = value; }
    public Integer getMaxHeartRate() { return maxHeartRate; }
    public void setMaxHeartRate(Integer value) { this.maxHeartRate = value; }
    public Integer getAverageCadence() { return averageCadence; }
    public void setAverageCadence(Integer value) { this.averageCadence = value; }
    public BigDecimal getTotalAscent() { return totalAscent; }
    public void setTotalAscent(BigDecimal value) { this.totalAscent = value; }
    public BigDecimal getCalories() { return calories; }
    public void setCalories(BigDecimal value) { this.calories = value; }
    public BigDecimal getVo2max() { return vo2max; }
    public void setVo2max(BigDecimal value) { this.vo2max = value; }
    public BigDecimal getTrainingLoadValue() { return trainingLoadValue; }
    public void setTrainingLoadValue(BigDecimal value) { this.trainingLoadValue = value; }
    public String getNotes() { return notes; }
    public void setNotes(String value) { this.notes = value; }
    public Integer getVersion() { return version; }
    public void setVersion(Integer value) { this.version = value; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean value) { this.deleted = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime value) { this.createdAt = value; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime value) { this.updatedAt = value; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public void setDeletedAt(LocalDateTime value) { this.deletedAt = value; }
}
