package dev.ichnion.common.model;

import dev.ichnion.common.engine.ChangeCategory;
import dev.ichnion.common.engine.DetectionSettings;
import dev.ichnion.common.engine.Sensitivity;
import dev.ichnion.common.model.Enums.MonitorKind;
import dev.ichnion.common.model.Enums.MonitorStatus;
import dev.ichnion.common.model.Enums.RuleType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** DynamicUpdate keeps an edit by the owner from overwriting check results written by a worker, and vice versa. */
@Entity
@Table(name = "monitors")
@DynamicUpdate
@Getter
@Setter
public class Monitor {

    @Embeddable
    public record Rule(@Enumerated(EnumType.STRING) @Column(name = "rule_type") RuleType ruleType,
                       @Column(name = "value") String value) {
    }

    @Id
    private UUID id = UUID.randomUUID();
    private UUID userId;
    private String name;
    private String url;
    @Enumerated(EnumType.STRING)
    private MonitorKind kind = MonitorKind.GENERAL;
    private int intervalMinutes;
    private String cssSelector;
    private boolean renderJs;
    @Enumerated(EnumType.STRING)
    private Sensitivity sensitivity = Sensitivity.MEDIUM;
    private boolean notifyInApp = true;
    private boolean notifyEmail = true;
    @Enumerated(EnumType.STRING)
    private MonitorStatus status = MonitorStatus.ACTIVE;
    private Instant nextCheckAt;
    private Instant lastCheckedAt;
    private Instant lastSuccessAt;
    private String lastErrorCode;
    private String lastErrorMessage;
    private int consecutiveFailures;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "monitoring_rules", joinColumns = @JoinColumn(name = "monitor_id"))
    private Set<Rule> rules = new HashSet<>();

    public List<String> keywords() {
        return values(RuleType.KEYWORD);
    }

    public Set<ChangeCategory> preferredCategories() {
        return values(RuleType.CATEGORY).stream().map(ChangeCategory::valueOf).collect(Collectors.toSet());
    }

    public void setRules(Collection<String> keywords, Collection<ChangeCategory> categories) {
        Set<Rule> wanted = new HashSet<>();
        keywords.forEach(k -> wanted.add(new Rule(RuleType.KEYWORD, k)));
        categories.forEach(c -> wanted.add(new Rule(RuleType.CATEGORY, c.name())));
        rules.retainAll(wanted);
        rules.addAll(wanted);
    }

    public DetectionSettings detectionSettings() {
        return new DetectionSettings(keywords(), preferredCategories(), sensitivity, kind == MonitorKind.JOB);
    }

    /** Two snapshots can only be compared if they were read the same way. */
    public String extractionConfig() {
        return (renderJs ? "browser" : "http") + "|" + (cssSelector == null ? "" : cssSelector) + "|" + url;
    }

    private List<String> values(RuleType type) {
        return rules.stream().filter(r -> r.ruleType() == type).map(Rule::value).sorted().toList();
    }
}
