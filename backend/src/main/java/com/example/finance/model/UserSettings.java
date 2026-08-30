package com.example.finance.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

@Entity
@Table(name = "app_settings")
public class UserSettings {
    @Id private Integer id = 1;
    @NotBlank @Pattern(regexp = "[A-Za-z]{3}", message = "Currency must be a three-letter ISO code")
    @Column(nullable = false, length = 3) private String currency = "EUR";
    @NotBlank @Size(max = 30) @Column(nullable = false, length = 30) private String locale = "en-GB";
    @Min(value = 1, message = "First day of week must be between 1 and 7")
    @Max(value = 7, message = "First day of week must be between 1 and 7")
    @Column(name = "first_day_of_week", nullable = false) private Integer firstDayOfWeek = 1;
    @NotBlank @Pattern(regexp = "LIGHT|DARK|SYSTEM", message = "Theme must be LIGHT, DARK, or SYSTEM")
    @Column(nullable = false, length = 20) private String theme = "SYSTEM";
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;
    @Version private Long version;
    @PrePersist @PreUpdate void touch() { updatedAt = LocalDateTime.now(); }
    public Integer getId() { return id; } public void setId(Integer id) { this.id = id; }
    public String getCurrency() { return currency; } public void setCurrency(String currency) { this.currency = currency; }
    public String getLocale() { return locale; } public void setLocale(String locale) { this.locale = locale; }
    public Integer getFirstDayOfWeek() { return firstDayOfWeek; } public void setFirstDayOfWeek(Integer firstDayOfWeek) { this.firstDayOfWeek = firstDayOfWeek; }
    public String getTheme() { return theme; } public void setTheme(String theme) { this.theme = theme; }
    public LocalDateTime getUpdatedAt() { return updatedAt; } public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public Long getVersion() { return version; } public void setVersion(Long version) { this.version = version; }
}
